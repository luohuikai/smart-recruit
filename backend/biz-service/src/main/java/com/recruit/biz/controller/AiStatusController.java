package com.recruit.biz.controller;

import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 大模型接入状态：三个首页顶部的状态胶囊（连的是哪个模型 / 是不是本地规则 / 智能服务在不在运行）从这里取数。
 *
 * 每个首页打开都会调一次 status，所以智能服务连不上时它不能报错，而是如实返回“没在运行”，页面照常打开；
 * 连通性测试会真的调用大模型，只有管理员能点，失败就让错误原样抛出去（503）
 */
@Slf4j
@RestController
@RequestMapping("/biz/ai")
@RequiredArgsConstructor
public class AiStatusController {

    private final AgentFeignClient agentFeignClient;

    @GetMapping("/status")
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    public Result<Map<String, Object>> status() {
        try {
            Result<Map<String, Object>> result = agentFeignClient.status();
            if (result != null && result.getCode() == 200 && result.getData() != null) {
                return Result.ok(result.getData());
            }
            log.warn("agent-service 的状态接口没有返回数据：code={}", result == null ? null : result.getCode());
        } catch (FeignException | BusinessException e) {
            log.warn("查不到大模型状态，agent-service 可能没有在运行：{}", e.getMessage());
        }
        Map<String, Object> down = new LinkedHashMap<>();
        down.put("agentService", "DOWN");
        return Result.ok(down);
    }

    @PostMapping("/test")
    @RequireRole("ADMIN")
    public Result<Map<String, Object>> test() {
        Result<Map<String, Object>> result = agentFeignClient.test();
        if (result == null || result.getCode() != 200 || result.getData() == null) {
            throw new BusinessException(503, "智能服务没有返回测试结果");
        }
        return Result.ok(result.getData());
    }
}
