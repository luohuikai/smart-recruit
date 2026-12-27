package com.recruit.biz.controller;

import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import feign.Request;
import feign.RetryableException;
import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 首页顶部的状态胶囊：智能服务在运行就原样给出模型信息；连不上时不能让首页报错，要如实说“没在运行”
 */
class AiStatusControllerTest {

    private static final Request REQUEST = Request.create(Request.HttpMethod.GET, "http://agent-service/agent/ai/status",
            Map.of(), null, StandardCharsets.UTF_8, null);

    private final AgentFeignClient agentFeignClient = mock(AgentFeignClient.class);
    private final AiStatusController controller = new AiStatusController(agentFeignClient);

    @Test
    void statusIsPassedThroughAsItIs() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("agentService", "UP");
        status.put("chat", Map.of("configured", true, "model", "glm-5.2", "provider", "open.bigmodel.cn"));
        when(agentFeignClient.status()).thenReturn(Result.ok(status));

        assertEquals(status, controller.status().getData());
    }

    /** 实例还在注册中心里、连接却被拒绝 */
    @Test
    void unreachableAgentServiceIsReportedAsDownInsteadOfAnError() {
        when(agentFeignClient.status()).thenThrow(new RetryableException(-1,
                "[GET] to [http://agent-service/agent/ai/status] connection refused", REQUEST.httpMethod(),
                new ConnectException("Connection refused"), (Date) null, REQUEST));

        Result<Map<String, Object>> result = controller.status();

        assertEquals(200, result.getCode());
        assertEquals(Map.of("agentService", "DOWN"), result.getData());
    }

    /** 注册中心里已经没有这个服务的实例时，Feign 拿到的是 503，解码器把它还原成业务异常 */
    @Test
    void anUnregisteredAgentServiceIsReportedAsDownToo() {
        when(agentFeignClient.status()).thenThrow(new BusinessException(503, "智能服务没有在运行"));

        assertEquals(Map.of("agentService", "DOWN"), controller.status().getData());
    }

    @Test
    void testResultIsPassedThrough() {
        Map<String, Object> report = Map.of("agentService", "UP", "chat", Map.of("ok", true, "latencyMs", 812L));
        when(agentFeignClient.test()).thenReturn(Result.ok(report));

        assertEquals(report, controller.test().getData());
    }

    /** 测试连接是管理员主动点的：失败就明确报错，不吞掉 */
    @Test
    void anEmptyTestResultIsAnErrorNotSuccess() {
        when(agentFeignClient.test()).thenReturn(Result.fail(503, "智能服务没有在运行"));

        BusinessException error = assertThrows(BusinessException.class, controller::test);

        assertEquals(503, error.getCode());
    }
}
