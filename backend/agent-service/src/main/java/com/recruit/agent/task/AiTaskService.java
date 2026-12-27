package com.recruit.agent.task;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.agent.entity.AiTask;
import com.recruit.agent.mapper.AiTaskMapper;
import com.recruit.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 异步任务。
 *
 * 为什么要异步：投递时同步等大模型算匹配分，最坏要等到 Feign 的 150 秒读超时，求职者点了“投递”却一直在转圈。
 * 匹配分是增强项，晚几秒出现没有影响，所以投递请求只登记任务就返回，分数由这里的工作线程算好后回写。
 *
 * 为什么要落表而不是只放进内存：服务重启时内存里的任务会丢，落表之后可以由轮询重新领起；
 * 每个任务执行了几次、为什么失败，也都有据可查。
 */
@Slf4j
@Service
public class AiTaskService {

    /** 一类任务的执行逻辑 */
    public interface TaskHandler {

        /** 任务类型，与 {@link AiTask#getTaskType()} 对应 */
        String type();

        /**
         * 执行任务。抛出的异常按是否可重试区分：业务参数错误（4xx）重试也不会成功，直接判失败；
         * 其余（网络、下游超时）按次数退避重试。
         */
        Object handle(Long taskId, JsonNode payload) throws Exception;
    }

    private static final int BACKLOG_PER_POLL = 10;
    private static final int MAX_ERROR_LENGTH = 500;

    private final AiTaskMapper taskMapper;
    private final ObjectMapper objectMapper;
    private final ThreadPoolTaskExecutor executor;
    /** 任务类型 → 处理器。只在构造时写入，之后只读，所以多线程访问是安全的 */
    private final Map<String, TaskHandler> handlers = new HashMap<>();
    private final int maxAttempts;
    private final Duration staleAfter;

    public AiTaskService(AiTaskMapper taskMapper, ObjectMapper objectMapper,
                         @Qualifier("aiTaskExecutor") ThreadPoolTaskExecutor executor,
                         List<TaskHandler> handlerList,
                         @Value("${agent.task.max-attempts:3}") int maxAttempts,
                         @Value("${agent.task.stale-minutes:10}") int staleMinutes) {
        this.taskMapper = taskMapper;
        this.objectMapper = objectMapper;
        this.executor = executor;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.staleAfter = Duration.ofMinutes(Math.max(1, staleMinutes));
        for (TaskHandler handler : handlerList) {
            handlers.put(handler.type(), handler);
        }
    }

    /** 登记一个任务并尽量立刻交给工作线程；线程都忙时任务留在表里，由轮询领起 */
    public Long enqueue(String type, Object payload) {
        AiTask task = new AiTask();
        task.setTaskType(type);
        task.setStatus(AiTask.PENDING);
        task.setAttempts(0);
        task.setNextRunAt(LocalDateTime.now());
        task.setPayloadJson(json(payload));
        taskMapper.insert(task);
        submit(task.getId());
        return task.getId();
    }

    private void submit(Long taskId) {
        try {
            executor.execute(() -> run(taskId));
        } catch (TaskRejectedException e) {
            // 队列已满：任务还是 PENDING，下一次轮询会再来领
            log.info("AI 任务队列已满，任务 {} 留待轮询", taskId);
        }
    }

    /** 领取并执行一个任务；没领到（已被别的线程领走或已结束）时直接返回 */
    public void run(Long taskId) {
        AiTask task = taskMapper.selectById(taskId);
        if (task == null || taskMapper.claim(taskId) != 1) {
            return;
        }
        int attempt = task.getAttempts() + 1;
        taskMapper.update(null, new LambdaUpdateWrapper<AiTask>()
                .eq(AiTask::getId, taskId).set(AiTask::getAttempts, attempt));
        TaskHandler handler = handlers.get(task.getTaskType());
        try {
            if (handler == null) {
                throw new BusinessException(400, "未知的任务类型: " + task.getTaskType());
            }
            Object result = handler.handle(taskId, objectMapper.readTree(task.getPayloadJson()));
            finish(taskId, AiTask.SUCCEEDED, json(result == null ? Map.of() : result), null);
        } catch (Exception e) {
            String error = brief(e);
            log.warn("AI 任务 {} 第 {} 次执行失败: {}", taskId, attempt, error);
            if (attempt >= maxAttempts || !retryable(e)) {
                finish(taskId, AiTask.FAILED, null, error);
            } else {
                taskMapper.update(null, new LambdaUpdateWrapper<AiTask>()
                        .eq(AiTask::getId, taskId)
                        .set(AiTask::getStatus, AiTask.PENDING)
                        .set(AiTask::getNextRunAt, LocalDateTime.now().plusSeconds(backoffSeconds(attempt)))
                        .set(AiTask::getError, error));
            }
        }
    }

    /** 领起到期的任务。服务启动时和定时轮询都走这里，所以重启前没做完的任务会被接着做完 */
    public int poll() {
        taskMapper.requeueStale(LocalDateTime.now().minus(staleAfter));
        List<Long> due = taskMapper.dueIds(BACKLOG_PER_POLL);
        for (Long taskId : due) {
            submit(taskId);
        }
        return due.size();
    }

    @Scheduled(fixedDelayString = "${agent.task.poll-interval-ms:15000}")
    public void scheduledPoll() {
        poll();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        poll();
    }

    /** 任务结束：清空输入（里面有简历原文），只留结果 */
    private void finish(Long taskId, String status, String resultJson, String error) {
        taskMapper.update(null, new LambdaUpdateWrapper<AiTask>()
                .eq(AiTask::getId, taskId)
                .set(AiTask::getStatus, status)
                .set(AiTask::getResultJson, resultJson)
                .set(AiTask::getError, error)
                .set(AiTask::getPayloadJson, null)
                .set(AiTask::getFinishedAt, LocalDateTime.now()));
    }

    private static boolean retryable(Exception e) {
        return !(e instanceof BusinessException business) || business.getCode() >= 500;
    }

    /** 失败后的等待秒数：10、20、30 …最多 60 */
    static int backoffSeconds(int attempt) {
        return Math.min(60, 10 * Math.max(1, attempt));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("任务序列化失败", e);
        }
    }

    private static String brief(Exception e) {
        String message = StringUtils.hasText(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
        // error 列长 500。不能用 Spring 的 truncate：它会在末尾追加 " (truncated)..."，结果比上限还长，写库会失败
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
