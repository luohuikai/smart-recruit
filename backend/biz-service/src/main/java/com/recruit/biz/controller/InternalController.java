package com.recruit.biz.controller;

import com.recruit.biz.service.ApplicationService;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 服务间的内部接口（/internal/**）：网关不路由这个前缀，也不走用户登录态，
 * 由 common 的 ServiceTokenInterceptor 校验 X-Service-Token。
 *
 * agent-service 的异步任务在工作线程里执行，没有用户的 Authorization 可以透传，
 * 算分结果只能通过这里回写。
 */
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class InternalController {

    private final ApplicationService applicationService;

    /** 投递后的匹配算分结果回写；返回 false 表示这条投递已撤回、被拒或已重新投递，结果不再需要 */
    @PutMapping("/applications/{id}/match")
    public Result<Boolean> applicationMatch(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(applicationService.applyMatchResult(id, body));
    }
}
