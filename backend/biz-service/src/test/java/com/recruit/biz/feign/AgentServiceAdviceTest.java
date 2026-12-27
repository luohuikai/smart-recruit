package com.recruit.biz.feign;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.biz.config.FeignConfig;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.exception.GlobalExceptionHandler;
import feign.Request;
import feign.RetryableException;
import feign.Response;
import feign.codec.ErrorDecoder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Date;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * agent-service 连不上时，页面上看到的是“哪个服务停了、该做什么”，而不是“系统异常”后面跟一串连接信息。
 * 两条路都走到同一句话：注册中心里已经没有实例时走 Feign 的响应解码，实例还在但连不上时走异常处理器
 */
class AgentServiceAdviceTest {

    private static final Request REQUEST = Request.create(Request.HttpMethod.POST, "http://agent-service/agent/ai/recommend",
            Map.of(), null, StandardCharsets.UTF_8, null);

    /** 控制器里直接抛出指定的异常，相当于调用 agent-service 时在 Feign 那一层出的问题 */
    @RestController
    static class AgentCallController {
        static RuntimeException toThrow;

        @GetMapping("/call")
        void call() {
            throw toThrow;
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AgentCallController())
                .setControllerAdvice(new GlobalExceptionHandler(), new AgentServiceAdvice()).build();
    }

    @Test
    void connectionRefusedSaysTheServiceIsNotRunning() throws Exception {
        AgentCallController.toThrow = new RetryableException(-1,
                "[POST] to [http://agent-service/agent/ai/recommend] connection refused", REQUEST.httpMethod(),
                new ConnectException("Connection refused"), (Date) null, REQUEST);
        mvc.perform(get("/call"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.message").value(AgentServiceAdvice.NOT_RUNNING));
    }

    @Test
    void readTimeoutAsksToWaitAndRetry() throws Exception {
        AgentCallController.toThrow = new RetryableException(-1, "Read timed out", REQUEST.httpMethod(),
                new SocketTimeoutException("Read timed out"), (Date) null, REQUEST);
        mvc.perform(get("/call"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.message").value(AgentServiceAdvice.TIMEOUT));
    }

    @Test
    void otherExceptionsStillGoToTheGlobalHandler() throws Exception {
        AgentCallController.toThrow = new IllegalStateException("boom");
        mvc.perform(get("/call"))
                .andExpect(status().is5xxServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("系统异常")));
    }

    /** agent-service 现在用真实的 HTTP 状态码报错：解码器把 code / message 还原成业务异常，再按同一个状态码回给前端 */
    @Test
    void decoderRestoresForbiddenAndNotFoundAndTheyKeepTheirHttpStatus() throws Exception {
        ErrorDecoder decoder = new FeignConfig().resultErrorDecoder(new ObjectMapper());
        Object[][] cases = {{403, "内部接口，仅允许服务间调用"}, {404, "记录不存在"}, {500, "系统异常"}};
        for (Object[] item : cases) {
            int code = (int) item[0];
            Response response = Response.builder()
                    .status(code)
                    .request(REQUEST)
                    .body("{\"code\":" + code + ",\"message\":\"" + item[1] + "\",\"data\":null}", StandardCharsets.UTF_8)
                    .build();
            BusinessException ex = (BusinessException) decoder.decode("AgentFeignClient#recommend(Map)", response);
            assertEquals(code, ex.getCode());
            assertEquals(item[1], ex.getMessage());

            AgentCallController.toThrow = ex;
            mvc.perform(get("/call"))
                    .andExpect(status().is(code))
                    .andExpect(jsonPath("$.code").value(code))
                    .andExpect(jsonPath("$.message").value((String) item[1]));
        }
    }

    @Test
    void decoderSaysTheSameWhenNoInstanceIsLeft() {
        ErrorDecoder decoder = new FeignConfig().resultErrorDecoder(new ObjectMapper());
        Response response = Response.builder()
                .status(503)
                .reason("Service Unavailable")
                .request(REQUEST)
                .body("Load balancer does not contain an instance for the service agent-service", StandardCharsets.UTF_8)
                .build();
        // 解码器把异常“返回”给 Feign，由 Feign 往外抛，所以这里接的是返回值
        Exception ex = decoder.decode("AgentFeignClient#recommend(Map)", response);
        assertEquals(503, ((BusinessException) ex).getCode());
        assertEquals(AgentServiceAdvice.NOT_RUNNING, ex.getMessage());
        assertTrue(AgentServiceAdvice.NOT_RUNNING.contains("agent-service"));
    }

    @Test
    void decoderStillPassesThroughResultErrors() {
        ErrorDecoder decoder = new FeignConfig().resultErrorDecoder(new ObjectMapper());
        Response response = Response.builder()
                .status(429)
                .reason("Too Many Requests")
                .request(REQUEST)
                .body("{\"code\":429,\"message\":\"操作过于频繁\"}", StandardCharsets.UTF_8)
                .build();
        BusinessException ex = (BusinessException) decoder.decode("AgentFeignClient#recommend(Map)", response);
        assertEquals(429, ex.getCode());
        assertEquals("操作过于频繁", ex.getMessage());
    }
}
