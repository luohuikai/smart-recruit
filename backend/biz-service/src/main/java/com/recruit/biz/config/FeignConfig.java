package com.recruit.biz.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.biz.feign.AgentServiceAdvice;
import com.recruit.common.exception.BusinessException;
import feign.RequestInterceptor;
import feign.Response;
import feign.codec.ErrorDecoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StreamUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Feign 配置
 * 1. 将当前请求的 Authorization 透传给下游服务，使 agent-service 的鉴权拦截器可以通过
 * 2. 写入服务间凭证 X-Service-Token：agent-service 的内部接口只接受携带该凭证的调用
 * 3. 下游返回非 2xx 时，把响应体里的 code / message 还原成业务异常，而不是笼统的"系统异常"
 */
@Configuration
public class FeignConfig {

    /** 与 agent-service 的 InternalApiInterceptor.SERVICE_TOKEN_HEADER 一致 */
    private static final String SERVICE_TOKEN_HEADER = "X-Service-Token";

    @Bean
    public RequestInterceptor downstreamAuthInterceptor(@Value("${service.token}") String serviceToken) {
        return template -> {
            RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
            if (attributes instanceof ServletRequestAttributes servletAttributes) {
                String auth = servletAttributes.getRequest().getHeader("Authorization");
                if (auth != null) {
                    template.header("Authorization", auth);
                }
            }
            template.header(SERVICE_TOKEN_HEADER, serviceToken);
        };
    }

    /**
     * 例如 agent-service 限流时返回 HTTP 429 + {code:429, message:"..."}，
     * 这里还原成 BusinessException(429)，前端才能直接提示"操作过于频繁"而不是"系统异常"。
     */
    @Bean
    public ErrorDecoder resultErrorDecoder(ObjectMapper objectMapper) {
        return (methodKey, response) -> {
            String body = "";
            try {
                Response.Body responseBody = response.body();
                if (responseBody != null) {
                    try (InputStream in = responseBody.asInputStream()) {
                        body = StreamUtils.copyToString(in, StandardCharsets.UTF_8);
                    }
                }
                JsonNode node = objectMapper.readTree(body);
                if (node.hasNonNull("code") && node.hasNonNull("message")) {
                    return new BusinessException(node.get("code").asInt(), node.get("message").asText());
                }
            } catch (Exception ignored) {
                // 响应体不是统一的 Result JSON（负载均衡里已经没有这个服务的实例时会走到这里），按服务停了处理
            }
            return new BusinessException(503, AgentServiceAdvice.NOT_RUNNING);
        };
    }
}
