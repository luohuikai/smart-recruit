package com.recruit.agent.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.auth.ServiceTokenInterceptor;
import com.recruit.common.exception.BusinessException;
import feign.RequestInterceptor;
import feign.Response;
import feign.codec.ErrorDecoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * agent-service 的 Feign 配置：每个出站请求都带上服务间凭证 X-Service-Token，
 * biz-service 的 /internal/** 接口只认这个凭证。
 */
@Configuration
public class FeignConfig {

    /** biz-service 连不上时留在任务错误信息里的话 */
    public static final String NOT_RUNNING = "biz-service 没有在运行：后端的 biz-service 可能已停止，请重新启动后再试";

    @Bean
    public RequestInterceptor serviceTokenInterceptor(@Value("${service.token}") String serviceToken) {
        return template -> template.header(ServiceTokenInterceptor.SERVICE_TOKEN_HEADER, serviceToken);
    }

    /**
     * 下游用统一的 Result 报错（HTTP 状态码和 code 一致），这里把 code / message 还原成业务异常，
     * 调用处拿到的还是下游那句原因，不是 Feign 带着整段请求信息的一长串原文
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
            } catch (IOException | RuntimeException ignored) {
                // 响应体不是统一的 Result JSON，按服务停了处理
            }
            return new BusinessException(503, NOT_RUNNING);
        };
    }
}
