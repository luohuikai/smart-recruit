package com.recruit.agent.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.exception.BusinessException;
import feign.Request;
import feign.Response;
import feign.codec.ErrorDecoder;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * biz-service 的回写接口用真实的 HTTP 状态码报错：解码器把 code / message 还原成业务异常；
 * 响应体不是统一的 Result（服务停了）时按“服务没有在运行”处理
 */
class FeignConfigTest {

    private static final Request REQUEST = Request.create(Request.HttpMethod.PUT, "http://biz-service/internal/applications/7/match",
            Map.of(), null, StandardCharsets.UTF_8, null);

    private final ErrorDecoder decoder = new FeignConfig().resultErrorDecoder(new ObjectMapper());

    @Test
    void restoresTheCodeAndMessageFromAResultBody() {
        Response response = Response.builder()
                .status(404)
                .reason("Not Found")
                .request(REQUEST)
                .body("{\"code\":404,\"message\":\"投递不存在或已删除\",\"data\":null}", StandardCharsets.UTF_8)
                .build();

        // 解码器把异常“返回”给 Feign，由 Feign 往外抛，所以这里接的是返回值
        BusinessException ex = (BusinessException) decoder.decode("BizFeignClient#updateApplicationMatch(Long,Map)", response);

        assertEquals(404, ex.getCode());
        assertEquals("投递不存在或已删除", ex.getMessage());
    }

    @Test
    void saysTheServiceIsNotRunningWhenTheBodyIsNotAResult() {
        Response response = Response.builder()
                .status(503)
                .reason("Service Unavailable")
                .request(REQUEST)
                .body("<html>Service Unavailable</html>", StandardCharsets.UTF_8)
                .build();

        BusinessException ex = (BusinessException) decoder.decode("BizFeignClient#updateApplicationMatch(Long,Map)", response);

        assertEquals(503, ex.getCode());
        assertEquals(FeignConfig.NOT_RUNNING, ex.getMessage());
    }
}
