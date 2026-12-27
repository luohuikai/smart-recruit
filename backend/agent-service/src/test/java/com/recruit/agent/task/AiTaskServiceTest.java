package com.recruit.agent.task;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.agent.client.AiPurpose;
import com.recruit.agent.dto.MatchApplicationRequest;
import com.recruit.agent.entity.AiTask;
import com.recruit.agent.feign.BizFeignClient;
import com.recruit.agent.mapper.AiTaskMapper;
import com.recruit.agent.service.AiCall;
import com.recruit.agent.service.AiMeta;
import com.recruit.agent.service.AiService;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 异步任务的生命周期：登记后不等处理器、成功后清空输入、失败退避重试、业务错误不重试、
 * 队列满了留在表里等轮询、卡住的任务被重新领起。
 *
 * Mapper 用 Mockito 模拟成一张内存表：update(null, wrapper) 里的 set 内容按列名还原后写回内存里的任务。
 */
class AiTaskServiceTest {

    private static final String PARAM_MARK = "ew.paramNameValuePairs.";

    /** 处理器：(任务 ID, 输入) → 输出，可以抛异常 */
    private interface Body {
        Object run(Long taskId, JsonNode payload) throws Exception;
    }

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final Map<Long, AiTask> store = new ConcurrentHashMap<>();
    private final AtomicInteger ids = new AtomicInteger();
    private AiTaskMapper mapper;
    private ThreadPoolTaskExecutor executor;

    private static AiTaskService.TaskHandler handler(String type, Body body) {
        return new AiTaskService.TaskHandler() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public Object handle(Long taskId, JsonNode payload) throws Exception {
                return body.run(taskId, payload);
            }
        };
    }

    @BeforeAll
    static void initTableInfo() {
        // LambdaUpdateWrapper 要靠实体的表信息把方法引用翻译成列名，平时由 MyBatis-Plus 在启动时初始化
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AiTask.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(AiTaskMapper.class);
        when(mapper.insert(any(AiTask.class))).thenAnswer(invocation -> {
            AiTask task = invocation.getArgument(0);
            task.setId((long) ids.incrementAndGet());
            store.put(task.getId(), task);
            return 1;
        });
        when(mapper.selectById(anyLong())).thenAnswer(invocation -> store.get(invocation.getArgument(0)));
        when(mapper.claim(anyLong())).thenAnswer(invocation -> {
            AiTask task = store.get(invocation.getArgument(0));
            if (task == null || !AiTask.PENDING.equals(task.getStatus())) {
                return 0;
            }
            task.setStatus(AiTask.RUNNING);
            task.setStartedAt(LocalDateTime.now());
            return 1;
        });
        when(mapper.dueIds(anyInt())).thenAnswer(invocation -> {
            int limit = invocation.getArgument(0);
            return store.values().stream()
                    .filter(task -> AiTask.PENDING.equals(task.getStatus()) && !task.getNextRunAt().isAfter(LocalDateTime.now()))
                    .map(AiTask::getId).sorted().limit(limit).toList();
        });
        when(mapper.requeueStale(any())).thenAnswer(invocation -> {
            LocalDateTime staleBefore = invocation.getArgument(0);
            int count = 0;
            for (AiTask task : store.values()) {
                if (AiTask.RUNNING.equals(task.getStatus()) && task.getStartedAt().isBefore(staleBefore)) {
                    task.setStatus(AiTask.PENDING);
                    task.setNextRunAt(LocalDateTime.now());
                    task.setAttempts(task.getAttempts() + 1);
                    count++;
                }
            }
            return count;
        });
        when(mapper.update(isNull(), any(Wrapper.class))).thenAnswer(invocation -> {
            LambdaUpdateWrapper<?> wrapper = invocation.getArgument(1);
            AiTask task = store.get(whereId(wrapper));
            sets(wrapper).forEach((column, value) -> apply(task, column, value));
            return 1;
        });
    }

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    private AiTaskService service(int workers, int queueCapacity, int maxAttempts, AiTaskService.TaskHandler... handlers) {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(workers);
        executor.setMaxPoolSize(workers);
        executor.setQueueCapacity(queueCapacity);
        executor.initialize();
        return new AiTaskService(mapper, objectMapper, executor, List.of(handlers), maxAttempts, 10);
    }

    private static void apply(AiTask task, String column, Object value) {
        switch (column) {
            case "status" -> task.setStatus((String) value);
            case "attempts" -> task.setAttempts((Integer) value);
            case "result_json" -> task.setResultJson((String) value);
            case "error" -> task.setError((String) value);
            case "next_run_at" -> task.setNextRunAt((LocalDateTime) value);
            case "payload_json" -> task.setPayloadJson((String) value);
            case "started_at" -> task.setStartedAt((LocalDateTime) value);
            case "finished_at" -> task.setFinishedAt((LocalDateTime) value);
            default -> throw new IllegalArgumentException("测试没有覆盖列: " + column);
        }
    }

    /** 取出 update wrapper 的 where 条件里的 id */
    private static Long whereId(LambdaUpdateWrapper<?> wrapper) {
        String key = wrapper.getSqlSegment()
                .replaceAll(".*\\bid\\s*=\\s*#\\{ew\\.paramNameValuePairs\\.(\\w+)\\}.*", "$1");
        return (Long) wrapper.getParamNameValuePairs().get(key);
    }

    /** 把 update wrapper 的 set 内容还原成“列名 → 值”，不连数据库就能断言更新了什么 */
    static Map<String, Object> sets(LambdaUpdateWrapper<?> wrapper) {
        Map<String, Object> params = wrapper.getParamNameValuePairs();
        Map<String, Object> values = new LinkedHashMap<>();
        for (String part : wrapper.getSqlSet().split(",")) {
            // 每一项形如 status=#{ew.paramNameValuePairs.MPGENVAL1}：列名在等号前，参数名在标记串之后
            String column = part.substring(0, part.indexOf('=')).trim();
            String key = part.substring(part.indexOf(PARAM_MARK) + PARAM_MARK.length(), part.lastIndexOf('}'));
            values.put(column, params.get(key));
        }
        return values;
    }

    private void awaitStatus(Long id, String status) throws InterruptedException {
        await(() -> store.get(id) != null && status.equals(store.get(id).getStatus()),
                "任务没有在 5 秒内进入 " + status + "，现在是 " + store.get(id).getStatus());
    }

    private static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        fail(message);
    }

    /** 把还没到时间的重试提前到现在，免得测试真的等退避 */
    private void makeDue(Long id) {
        store.get(id).setNextRunAt(LocalDateTime.now().minusSeconds(1));
    }

    @Test
    void enqueueReturnsBeforeTheSlowHandlerFinishes() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AiTaskService service = service(1, 10, 3, handler("SLOW", (taskId, payload) -> {
            release.await(5, TimeUnit.SECONDS);
            return Map.of("ok", true);
        }));

        long start = System.nanoTime();
        Long id = service.enqueue("SLOW", Map.of("applicationId", 7));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue(elapsedMs < 300, "登记任务用了 " + elapsedMs + " ms，不应该等处理器");

        release.countDown();
        awaitStatus(id, AiTask.SUCCEEDED);
        AiTask task = store.get(id);
        assertNull(task.getPayloadJson(), "任务结束后不应留下任务输入");
        assertNotNull(task.getResultJson());
        assertEquals(1, task.getAttempts());
    }

    @Test
    void transientFailureIsRetriedAfterBackoff() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        AiTaskService service = service(1, 10, 3, handler("FLAKY", (taskId, payload) -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("回写匹配分失败: 下游超时");
            }
            return "done";
        }));

        Long id = service.enqueue("FLAKY", Map.of("k", "v"));
        // 等第一次失败落定：回到待执行，并且记了一次执行
        await(() -> AiTask.PENDING.equals(store.get(id).getStatus()) && store.get(id).getAttempts() == 1,
                "第一次失败后应回到待执行并记一次执行");
        AiTask task = store.get(id);
        assertTrue(task.getNextRunAt().isAfter(LocalDateTime.now()), "失败后应推迟再试");
        assertEquals("回写匹配分失败: 下游超时", task.getError());
        assertEquals("{\"k\":\"v\"}", task.getPayloadJson(), "还要重试，输入不能清");
        assertEquals(0, service.poll(), "还没到时间，不会被领走");

        makeDue(id);
        service.poll();
        awaitStatus(id, AiTask.SUCCEEDED);
        assertEquals(2, store.get(id).getAttempts());
        assertEquals(2, calls.get());
    }

    @Test
    void businessErrorsAreNotRetried() throws Exception {
        AiTaskService service = service(1, 10, 3, handler("BAD", (taskId, payload) -> {
            throw new BusinessException(400, "简历文本为空");
        }));

        Long id = service.enqueue("BAD", Map.of());
        awaitStatus(id, AiTask.FAILED);
        assertEquals(1, store.get(id).getAttempts());
        assertEquals("简历文本为空", store.get(id).getError());
        assertNull(store.get(id).getPayloadJson(), "最终失败后同样清空输入");
    }

    @Test
    void givesUpAfterMaxAttempts() throws Exception {
        AiTaskService service = service(1, 10, 2, handler("ALWAYS", (taskId, payload) -> {
            throw new IllegalStateException("一直失败");
        }));

        Long id = service.enqueue("ALWAYS", Map.of());
        await(() -> AiTask.PENDING.equals(store.get(id).getStatus()) && store.get(id).getAttempts() == 1,
                "第一次失败后应回到待执行");
        makeDue(id);
        service.poll();

        awaitStatus(id, AiTask.FAILED);
        assertEquals(2, store.get(id).getAttempts());
        assertEquals("一直失败", store.get(id).getError());
    }

    @Test
    void taskThatCannotGetAThreadStaysPendingUntilTheNextPoll() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        List<String> handled = new ArrayList<>();
        // 1 个工作线程、队列为空：第一个任务占住线程时，第二个任务提交不上去
        AiTaskService service = service(1, 0, 3, handler("BLOCK", (taskId, payload) -> {
            release.await(5, TimeUnit.SECONDS);
            handled.add("first");
            return "ok";
        }), handler("NEXT", (taskId, payload) -> {
            handled.add("second");
            return "ok";
        }));

        Long first = service.enqueue("BLOCK", Map.of());
        Long second = service.enqueue("NEXT", Map.of());
        assertEquals(AiTask.PENDING, store.get(second).getStatus());
        assertEquals(0, store.get(second).getAttempts());

        release.countDown();
        awaitStatus(first, AiTask.SUCCEEDED);
        service.poll();
        awaitStatus(second, AiTask.SUCCEEDED);
        assertEquals(List.of("first", "second"), handled);
    }

    @Test
    void pollRequeuesTasksStuckInRunning() throws Exception {
        // 执行进程在任务进行到一半时退出了：状态停在 RUNNING，启动时间是很久以前
        AiTask stale = new AiTask();
        stale.setId(777L);
        stale.setTaskType("LATE");
        stale.setStatus(AiTask.RUNNING);
        stale.setAttempts(1);
        stale.setPayloadJson("{}");
        stale.setStartedAt(LocalDateTime.now().minusMinutes(20));
        store.put(777L, stale);
        AiTaskService service = service(1, 10, 3, handler("LATE", (taskId, payload) -> "recovered"));

        service.poll();

        awaitStatus(777L, AiTask.SUCCEEDED);
        assertEquals(3, store.get(777L).getAttempts(), "卡住的那一次和重新排队的那一次都计入");
    }

    @Test
    void unknownTypeFailsImmediately() throws Exception {
        AiTaskService service = service(1, 10, 3, handler("KNOWN", (taskId, payload) -> "ok"));

        Long id = service.enqueue("UNKNOWN", Map.of());
        awaitStatus(id, AiTask.FAILED);
        assertEquals("未知的任务类型: UNKNOWN", store.get(id).getError());
    }

    @Test
    void payloadSurvivesTheRoundTripIncludingTheAppliedAt() throws Exception {
        LocalDateTime appliedAt = LocalDateTime.of(2026, 12, 25, 15, 30, 0);
        List<LocalDateTime> seen = new ArrayList<>();
        AiTaskService service = service(1, 10, 3, handler("TIME", (taskId, payload) -> {
            seen.add(objectMapper.treeToValue(payload, MatchApplicationRequest.class).appliedAt());
            return "ok";
        }));

        Long id = service.enqueue("TIME",
                new MatchApplicationRequest(7L, 3L, appliedAt, Map.of("skills", List.of("Java")), Map.of("title", "岗位")));
        awaitStatus(id, AiTask.SUCCEEDED);
        assertEquals(List.of(appliedAt), seen);
    }

    @Test
    void backoffGrowsButIsCapped() {
        assertEquals(10, AiTaskService.backoffSeconds(1));
        assertEquals(20, AiTaskService.backoffSeconds(2));
        assertEquals(60, AiTaskService.backoffSeconds(6));
        assertEquals(60, AiTaskService.backoffSeconds(99));
    }

    @Test
    void errorMessageIsCutToFitTheColumn() throws Exception {
        AiTaskService service = service(1, 10, 1, handler("LONG", (taskId, payload) -> {
            throw new IllegalStateException("x".repeat(2000));
        }));

        Long id = service.enqueue("LONG", Map.of());
        awaitStatus(id, AiTask.FAILED);
        // error 列长 500：必须正好截到 500，不能像 Spring 的 truncate 那样在末尾再追加后缀
        assertEquals("x".repeat(500), store.get(id).getError());
    }

    @Test
    @SuppressWarnings("unchecked")
    void matchHandlerWritesTheResultBackToTheApplication() throws Exception {
        AiService aiService = mock(AiService.class);
        BizFeignClient bizFeignClient = mock(BizFeignClient.class);
        MatchApplicationTaskHandler handler = new MatchApplicationTaskHandler(aiService, bizFeignClient, objectMapper);
        LocalDateTime appliedAt = LocalDateTime.of(2026, 12, 25, 15, 30, 0);
        Map<String, Object> job = Map.of("title", "Java 后端");
        // 任务里带的是候选人档案，不是简历原文
        Map<String, Object> profile = Map.of("skills", List.of("Java", "MySQL"), "workYears", 2);
        Map<String, Object> match = new LinkedHashMap<>();
        match.put("score", 86);
        match.put("summary", "技能匹配 3/4");
        match.put("highlights", List.of("Java"));
        match.put("gaps", List.of("Redis"));
        match.put("aiMeta", new AiMeta("MODEL", "deepseek-chat", 1800, 900, 120, null, 5L));
        when(aiService.match(eq(profile), eq(job), any())).thenReturn(match);
        when(bizFeignClient.updateApplicationMatch(eq(7L), any())).thenReturn(Result.ok(true));

        Object summary = handler.handle(55L,
                objectMapper.valueToTree(new MatchApplicationRequest(7L, 3L, appliedAt, profile, job)));

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(bizFeignClient).updateApplicationMatch(eq(7L), captor.capture());
        Map<String, Object> body = captor.getValue();
        assertEquals(55L, body.get("taskId"));
        assertEquals(appliedAt, body.get("appliedAt"));
        assertEquals(86, body.get("score"));
        assertEquals("技能匹配 3/4", body.get("summary"));
        assertEquals(List.of("Java"), body.get("highlights"));
        assertEquals("MODEL", ((AiMeta) body.get("aiMeta")).source());
        // 摘要里带投递 ID：任务输入清空之后，靠它知道这条任务对应哪条投递
        assertEquals(Map.of("applicationId", 7L, "accepted", true, "source", "MODEL", "score", 86), summary);
        // 调用归到这条投递和这位求职者名下，而不是“当前登录用户”：工作线程里没有登录态
        verify(aiService).match(eq(profile), eq(job), eq(new AiCall(AiPurpose.MATCH, 3L, "APPLICATION", 7L)));
    }

    @Test
    void failedWriteBackPropagatesSoTheTaskCanBeRetried() {
        AiService aiService = mock(AiService.class);
        BizFeignClient bizFeignClient = mock(BizFeignClient.class);
        MatchApplicationTaskHandler handler = new MatchApplicationTaskHandler(aiService, bizFeignClient, objectMapper);
        Map<String, Object> match = new LinkedHashMap<>();
        match.put("aiMeta", new AiMeta("RULE", "", 1, null, null, "NOT_CONFIGURED", null));
        when(aiService.match(any(), any(), any())).thenReturn(match);
        when(bizFeignClient.updateApplicationMatch(anyLong(), any())).thenReturn(Result.fail("服务不可用"));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> handler.handle(1L,
                objectMapper.valueToTree(new MatchApplicationRequest(7L, 3L, LocalDateTime.now(), Map.of("skills", List.of("Java")), Map.of("a", "b")))));
        assertTrue(ex.getMessage().contains("回写匹配分失败"));
    }

    /** biz-service 现在用真实的 HTTP 状态码报错：解码器还原成业务异常后，这里要包装成普通异常，任务框架才会照旧重试 */
    @Test
    void writeBackRejectedByBizServiceKeepsTheReasonAndStaysRetryable() {
        AiService aiService = mock(AiService.class);
        BizFeignClient bizFeignClient = mock(BizFeignClient.class);
        MatchApplicationTaskHandler handler = new MatchApplicationTaskHandler(aiService, bizFeignClient, objectMapper);
        Map<String, Object> match = new LinkedHashMap<>();
        match.put("aiMeta", new AiMeta("RULE", "", 1, null, null, "NOT_CONFIGURED", null));
        when(aiService.match(any(), any(), any())).thenReturn(match);
        when(bizFeignClient.updateApplicationMatch(anyLong(), any()))
                .thenThrow(new BusinessException(404, "投递不存在或已删除"));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> handler.handle(1L,
                objectMapper.valueToTree(new MatchApplicationRequest(7L, 3L, LocalDateTime.now(), Map.of("skills", List.of("Java")), Map.of("a", "b")))));
        assertEquals("回写匹配分失败: 投递不存在或已删除", ex.getMessage());
        assertEquals(404, ((BusinessException) ex.getCause()).getCode());
    }
}
