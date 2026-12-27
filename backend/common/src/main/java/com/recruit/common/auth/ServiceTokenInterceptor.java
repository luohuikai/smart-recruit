package com.recruit.common.auth;

import com.recruit.common.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 服务间调用的凭证校验：请求头 X-Service-Token 必须与配置的 service.token 一致。
 *
 * 用于各服务的 /internal/** 路径。这类路径不走用户登录态（WebConfig 把它们排除在 AuthInterceptor 之外，
 * 网关也不路由它们），只允许服务之间调用——异步线程里没有用户的 Authorization 可透传，
 * 服务之间的任务下发与结果回传只能靠这个凭证。没有配置 service.token 时一律拒绝。
 */
public class ServiceTokenInterceptor implements HandlerInterceptor {

    /** 服务间凭证所在的请求头；Feign 拦截器写入同名请求头 */
    public static final String SERVICE_TOKEN_HEADER = "X-Service-Token";

    private final String serviceToken;

    public ServiceTokenInterceptor(String serviceToken) {
        this.serviceToken = serviceToken == null ? "" : serviceToken;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || !(handler instanceof HandlerMethod)) {
            return true;
        }
        if (!matches(request.getHeader(SERVICE_TOKEN_HEADER))) {
            throw new BusinessException(403, "内部接口，仅允许服务间调用");
        }
        return true;
    }

    /** 常量时间比较，避免按字节逐个比较泄露凭证内容 */
    public boolean matches(String token) {
        return StringUtils.hasText(token) && StringUtils.hasText(serviceToken) && MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8), serviceToken.getBytes(StandardCharsets.UTF_8));
    }
}
