package com.recruit.agent.feign;

import com.recruit.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

/**
 * 回写 biz-service 的客户端。异步任务在工作线程里执行，没有用户的登录态，
 * 所以只能调 biz-service 的 /internal/** 接口，靠服务间凭证鉴权（见 FeignConfig）。
 */
@FeignClient(name = "biz-service")
public interface BizFeignClient {

    /** 把投递后的匹配算分结果写回投递记录；返回 false 表示这条投递已撤回或被拒，结果不再需要 */
    @PutMapping("/internal/applications/{id}/match")
    Result<Boolean> updateApplicationMatch(@PathVariable("id") Long id, @RequestBody Map<String, Object> body);
}
