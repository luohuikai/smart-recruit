package com.recruit.agent.controller;

import com.recruit.agent.dto.MatchApplicationRequest;
import com.recruit.agent.entity.AiTask;
import com.recruit.agent.task.AiTaskService;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 服务间的任务接口（/internal/**）：不走用户登录态，由 common 的 ServiceTokenInterceptor 校验 X-Service-Token，
 * 网关不路由这个前缀。biz-service 在投递落库后调用这里登记算分任务，调用立即返回。
 */
@RestController
@RequestMapping("/internal/tasks")
@RequiredArgsConstructor
public class InternalTaskController {

    private final AiTaskService taskService;

    @PostMapping("/match-application")
    public Result<Map<String, Object>> matchApplication(@RequestBody MatchApplicationRequest request) {
        if (request == null || request.applicationId() == null) {
            throw new BusinessException(400, "applicationId 不能为空");
        }
        if (request.profile() == null || request.profile().isEmpty()) {
            throw new BusinessException(400, "候选人档案（profile）不能为空");
        }
        if (request.job() == null) {
            throw new BusinessException(400, "job 不能为空");
        }
        Long taskId = taskService.enqueue(AiTask.TYPE_MATCH_APPLICATION, request);
        return Result.ok(Map.of("taskId", taskId));
    }
}
