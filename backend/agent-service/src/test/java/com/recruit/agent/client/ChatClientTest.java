package com.recruit.agent.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用 JDK 自带的 HttpServer 模拟 /chat/completions 接口，验证请求格式、用量采集、流式输出和错误处理，
 * 不访问真实的大模型服务。
 */
class ChatClientTest {

    private static final String KEY = "unit-test-key";

    private record Reply(int status, String body) {
    }

    private interface Responder {
        Reply reply(JsonNode request);
    }

    private HttpServer server;
    private String baseUrl;
    private final List<JsonNode> requests = new ArrayList<>();
    private final List<String> authorizations = new ArrayList<>();
    private volatile Responder responder = request -> new Reply(200,
            "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"score\\\": 88}\"}}],"
                    + "\"model\":\"deepseek-chat-实际返回\",\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":30}}");

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            JsonNode request = new ObjectMapper().readTree(exchange.getRequestBody());
            requests.add(request);
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            if (request.get("stream").asBoolean(false)) {
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                writeStream(exchange.getResponseBody());
                return;
            }
            Reply reply = responder.reply(request);
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    /**
     * 分块写出一段流式响应，每块之间 flush，模拟数据陆续到达。
     * 其中“你”字的 UTF-8 编码是 E4 BD A0 三个字节，被拆在两次 write 之间，
     * 检验客户端是按字符而不是按字节解码的
     */
    private static void writeStream(OutputStream out) throws IOException {
        byte[] first = "data: {\"choices\":[{\"delta\":{\"content\":\"你".getBytes(StandardCharsets.UTF_8);
        byte[] rest = ("好\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"，世界\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],"
                + "\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":5}}\n\n"
                + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
        out.write(first, 0, first.length - 1);
        out.flush();
        out.write(first, first.length - 1, 1);
        out.write(rest);
        out.flush();
        out.close();
    }

    private ChatClient client(String apiKey) {
        return new ChatClient(baseUrl, apiKey, "test-model", "", 5, 30, new ObjectMapper());
    }

    private ChatClient client(String apiKey, String extraBody) {
        return new ChatClient(baseUrl, apiKey, "test-model", extraBody, 5, 30, new ObjectMapper());
    }

    @Test
    void chatSendsModelTemperatureMessagesAndParsesUsage() {
        ChatClient.Reply reply = client(KEY).chat(AiPurpose.MATCH,
                List.of(ChatClient.Message.system("系统"), ChatClient.Message.user("用户")), true);

        JsonNode request = requests.get(0);
        assertEquals("test-model", request.get("model").asText());
        assertEquals(AiPurpose.MATCH.temperature(), request.get("temperature").asDouble(), 1e-9);
        assertEquals("json_object", request.get("response_format").get("type").asText());
        assertFalse(request.get("stream").asBoolean(true));
        assertEquals("系统", request.get("messages").get(0).get("content").asText());
        assertEquals("system", request.get("messages").get(0).get("role").asText());
        assertEquals("用户", request.get("messages").get(1).get("content").asText());
        assertEquals("Bearer " + KEY, authorizations.get(0));

        assertEquals("{\"score\": 88}", reply.content());
        assertEquals("deepseek-chat-实际返回", reply.model());
        assertNotNull(reply.usage());
        assertEquals(120, reply.usage().promptTokens());
        assertEquals(30, reply.usage().completionTokens());
    }

    @Test
    void jsonModeOffLeavesOutResponseFormat() {
        client(KEY).chat(AiPurpose.QUESTIONS, List.of(ChatClient.Message.user("出题")), false);
        assertTrue(requests.get(0).path("response_format").isMissingNode());
    }

    @Test
    void usageIsNullWhenProviderOmitsIt() {
        responder = request -> new Reply(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
        assertNull(client(KEY).chat(AiPurpose.MATCH, "s", "u", true).usage());
    }

    @Test
    void httpErrorReportsStatusAndProviderMessage() {
        responder = request -> new Reply(429, "{\"error\":{\"message\":\"Rate limit reached, please retry\"}}");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client(KEY).chat(AiPurpose.MATCH, "s", "u", true));
        assertTrue(ex.getMessage().contains("HTTP 429"), ex.getMessage());
        assertTrue(ex.getMessage().contains("Rate limit reached"), ex.getMessage());
    }

    @Test
    void httpErrorWithoutJsonBodyReportsStatusOnly() {
        responder = request -> new Reply(502, "<html>bad gateway</html>");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client(KEY).chat(AiPurpose.MATCH, "s", "u", true));
        assertEquals("大模型服务调用失败：HTTP 502", ex.getMessage());
    }

    @Test
    void emptyChoicesAreAnError() {
        responder = request -> new Reply(200, "{\"choices\":[]}");
        LlmException ex = assertThrows(LlmException.class, () -> client(KEY).chat(AiPurpose.MATCH, "s", "u", true));
        assertEquals(LlmException.Kind.BAD_RESPONSE, ex.kind());
    }

    /** 限流、网关超时、其它 HTTP 错误各归各的类，降级时日志里能记下具体是哪一种 */
    @Test
    void httpErrorsAreClassifiedByStatus() {
        responder = request -> new Reply(429, "{\"error\":{\"message\":\"too many requests\"}}");
        LlmException limited = assertThrows(LlmException.class, () -> client(KEY).chat(AiPurpose.MATCH, "s", "u", true));
        assertEquals(LlmException.Kind.RATE_LIMITED, limited.kind());
        assertEquals(429, limited.httpStatus());

        responder = request -> new Reply(504, "");
        assertEquals(LlmException.Kind.TIMEOUT, assertThrows(LlmException.class,
                () -> client(KEY).chat(AiPurpose.MATCH, "s", "u", true)).kind());

        responder = request -> new Reply(401, "{\"error\":{\"message\":\"bad key\"}}");
        LlmException unauthorized = assertThrows(LlmException.class,
                () -> client(KEY).chat(AiPurpose.MATCH, "s", "u", true));
        assertEquals(LlmException.Kind.HTTP_ERROR, unauthorized.kind());
        assertEquals(401, unauthorized.httpStatus());
    }

    /** 服务商连不上：超时算 TIMEOUT，其余（例如连接被拒）算 CONNECTION */
    @Test
    void transportFailuresAreToldApart() {
        ChatClient unreachable = new ChatClient("http://127.0.0.1:1", KEY, "test-model", "", 1, 1, new ObjectMapper());
        LlmException refused = assertThrows(LlmException.class,
                () -> unreachable.chat(AiPurpose.MATCH, "s", "u", true));
        assertEquals(LlmException.Kind.CONNECTION, refused.kind());
        assertNull(refused.httpStatus());
    }

    @Test
    void providerIsTheHostOfTheBaseUrl() {
        assertEquals("127.0.0.1", client(KEY).provider());
    }

    /** 不对应任何智能体的调用：温度直接给，不带用途 */
    @Test
    void chatWithAnExplicitTemperatureSendsItAsIs() {
        ChatClient.Reply reply = client(KEY).chat(List.of(ChatClient.Message.user("只回复两个字：正常")), 0, false);

        assertEquals(0, requests.get(0).get("temperature").asDouble(), 1e-9);
        assertTrue(requests.get(0).path("response_format").isMissingNode());
        assertEquals("{\"score\": 88}", reply.content());
    }

    @Test
    void streamEmitsDeltasInOrderAndReturnsUsage() {
        List<String> deltas = new ArrayList<>();
        ChatClient.Usage usage = client(KEY).chatStream(AiPurpose.QUESTIONS,
                List.of(ChatClient.Message.user("自我介绍")), false, deltas::add);

        JsonNode request = requests.get(0);
        assertTrue(request.get("stream").asBoolean());
        // 用量在最后一片里，要请服务商带上
        assertTrue(request.path("stream_options").path("include_usage").asBoolean());
        assertFalse(request.has("response_format"), "没要求 JSON 模式就不带 response_format");
        assertEquals(List.of("你好", "，世界"), deltas);
        assertNotNull(usage);
        assertEquals(12, usage.promptTokens());
        assertEquals(5, usage.completionTokens());
    }

    @Test
    void streamingInJsonModeStillAsksForAJsonObject() {
        client(KEY).chatStream(AiPurpose.QUESTIONS, List.of(ChatClient.Message.user("出题")), true, piece -> { });

        assertEquals("json_object", requests.get(0).path("response_format").path("type").asText());
    }

    @Test
    void extraBodyIsSentWithEveryRequest() {
        // 智谱 GLM-5.x 默认带思考过程：这个字段是 OpenAI 格式里没有的，要靠额外请求字段带过去
        ChatClient client = client(KEY, "{\"thinking\":{\"type\":\"disabled\"}}");
        client.chat(AiPurpose.MATCH, "s", "u", true);
        client.chatStream(AiPurpose.QUESTIONS, List.of(ChatClient.Message.user("u")), false, piece -> { });

        assertEquals(2, requests.size());
        for (JsonNode request : requests) {
            assertEquals("disabled", request.path("thinking").path("type").asText());
        }
    }

    @Test
    void extraBodyCannotOverrideWhatTheClientOwns() {
        ChatClient client = client(KEY,
                "{\"model\":\"别的模型\",\"temperature\":9,\"messages\":[],\"response_format\":{\"type\":\"text\"},\"top_p\":0.8}");
        client.chat(AiPurpose.MATCH, "s", "u", true);

        JsonNode request = requests.get(0);
        assertEquals("test-model", request.get("model").asText());
        assertEquals(AiPurpose.MATCH.temperature(), request.get("temperature").asDouble(), 1e-9);
        assertEquals("json_object", request.get("response_format").get("type").asText());
        assertEquals(2, request.get("messages").size());
        assertEquals(0.8, request.get("top_p").asDouble(), 1e-9);
    }

    @Test
    void malformedExtraBodyFailsAtStartup() {
        assertThrows(IllegalStateException.class, () -> client(KEY, "thinking=disabled"));
        assertThrows(IllegalStateException.class, () -> client(KEY, "[1,2]"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void missingKeyDisablesTheClient() {
        ChatClient client = client("");
        assertFalse(client.enabled());
        assertThrows(IllegalStateException.class, () -> client.chat(AiPurpose.MATCH, "s", "u", true));
        assertThrows(IllegalStateException.class, () -> client.chatStream(AiPurpose.MATCH,
                List.of(ChatClient.Message.user("u")), false, piece -> { }));
        assertTrue(requests.isEmpty());
    }

    @Test
    void scoringPurposesRunColderThanGeneration() {
        for (AiPurpose purpose : AiPurpose.values()) {
            assertTrue(purpose.temperature() >= 0 && purpose.temperature() <= 1, purpose.name());
            if (purpose != AiPurpose.QUESTIONS) {
                assertTrue(purpose.temperature() < AiPurpose.QUESTIONS.temperature(),
                        purpose.name() + " 是抽取或打分类用途，温度应低于出题");
            }
        }
    }
}
