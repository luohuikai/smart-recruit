package com.recruit.agent.config;

import com.recruit.common.auth.ServiceTokenInterceptor;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.ratelimit.RedisWindowCounter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;

/**
 * 内部接口保护（/agent/ai/**）
 *
 * 这些接口会直接消耗大模型额度，只允许 biz-service 通过 Feign 调用，不对前端开放：
 * 1. 请求头必须携带正确的服务间凭证 X-Service-Token（网关已不再路由 /api/agent/**，
 *    但服务端口仍可能被直连，所以服务自身也要校验）；
 * 2. 按发起业务的最终用户限流，防止个别账号高频触发 AI 调用。
 *
 * 该拦截器排在 common 的 AuthInterceptor 之后，执行时 UserContext 里已有当前用户。
 * 不走用户登录态的 /internal/** 由 common 的 ServiceTokenInterceptor 保护，不在这里。
 */
@Component
@RequiredArgsConstructor
public class InternalApiInterceptor implements HandlerInterceptor {

    /** 服务间凭证所在的请求头，biz-service 的 Feign 拦截器会写入同名请求头 */
    public static final String SERVICE_TOKEN_HEADER = ServiceTokenInterceptor.SERVICE_TOKEN_HEADER;

    /** 单个用户每分钟最多触发的 AI 调用次数 */
    static final int AI_CALLS_PER_MINUTE = 30;

    private final RedisWindowCounter counter;

    @Value("${service.token}")
    private String serviceToken;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || !(handler instanceof HandlerMethod)) {
            return true;
        }
        if (!new ServiceTokenInterceptor(serviceToken).matches(request.getHeader(SERVICE_TOKEN_HEADER))) {
            throw new BusinessException(403, "内部接口，仅允许服务间调用");
        }
        // 查调用日志、看模型配置状态都只读、不消耗大模型额度：凭证对了就放行，不占限流的次数
        String uri = request.getRequestURI();
        if (uri.endsWith("/calls") || uri.endsWith("/status")) {
            return true;
        }
        long calls = counter.increment("ai:rate:" + UserContext.userId(), Duration.ofMinutes(1));
        if (calls > AI_CALLS_PER_MINUTE) {
            throw new BusinessException(429, "AI 功能调用过于频繁，请稍后再试");
        }
        return true;
    }
}
