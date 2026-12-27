package com.recruit.agent.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用 JDK 自带的 HttpServer 模拟 /embeddings 接口，验证请求格式、分批、排序和错误处理，
 * 不访问真实的向量化服务。模拟服务默认把每条文本当成一个数字，返回只含这个数字的一维向量，
 * 并把 index 倒序返回，用来检验客户端是否按 index 还原顺序。
 */
class EmbeddingClientTest {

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
    private volatile Responder responder = request -> new Reply(200, echoResponse(request));

    /** 按输入倒序返回每个数字的一维向量，index 指向它对应的输入文本 */
    private static String echoResponse(JsonNode request) {
        StringBuilder json = new StringBuilder("{\"data\":[");
        for (int t = 0, n = request.get("input").size(); t < n; t++) {
            int i = n - 1 - t;
            String text = request.get("input").get(i).asText();
            json.append(t > 0 ? "," : "").append("{\"index\":").append(i).append(",\"embedding\":[")
                    .append(text).append("]}");
        }
        return json.append("]}").toString();
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", exchange -> {
            JsonNode request = new ObjectMapper().readTree(exchange.getRequestBody());
            requests.add(request);
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            Reply reply = responder.reply(request);
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private EmbeddingClient client(String apiKey, int dimensions, int batchSize) {
        return new EmbeddingClient(baseUrl, apiKey, "test-model", dimensions, batchSize);
    }

    /** 断言返回了 n 个向量，第 i 个向量的值是 i */
    private static void assertEchoed(List<float[]> vectors, int n) {
        assertEquals(n, vectors.size());
        for (int i = 0; i < n; i++) {
            assertArrayEquals(new float[]{i}, vectors.get(i), 1e-6f, "第 " + i + " 个向量");
        }
    }

    @Test
    void restoresInputOrderFromIndexField() {
        assertEchoed(client(KEY, 0, 10).embed(List.of("0", "1", "2")), 3);
    }

    @Test
    void sendsBearerTokenModelAndInput() {
        client(KEY, 0, 10).embed(List.of("0", "1"));

        assertEquals(1, requests.size());
        assertEquals("Bearer " + KEY, authorizations.get(0));
        assertEquals("test-model", requests.get(0).get("model").asText());
        assertEquals(2, requests.get(0).get("input").size());
        assertFalse(requests.get(0).has("dimensions"), "未配置维度时不应传 dimensions");
    }

    @Test
    void sendsDimensionsOnlyWhenConfigured() {
        client(KEY, 256, 10).embed(List.of("0"));

        assertEquals(256, requests.get(0).get("dimensions").asInt());
        assertEquals(256, client(KEY, 256, 10).dimensions());
        assertNull(client(KEY, 0, 10).dimensions());
    }

    @Test
    void splitsInputIntoBatchesAndKeepsGlobalOrder() {
        List<float[]> vectors = client(KEY, 0, 2).embed(List.of("0", "1", "2", "3", "4"));

        // 5 条文本、每批 2 条：3 次请求，最后一批 1 条
        assertEquals(3, requests.size());
        assertEquals(2, requests.get(0).get("input").size());
        assertEquals(2, requests.get(1).get("input").size());
        assertEquals(1, requests.get(2).get("input").size());
        assertEchoed(vectors, 5);
    }

    @Test
    void httpErrorCarriesStatusButNotTheResponse() {
        responder = request -> new Reply(401, "{\"error\":\"invalid api key " + KEY + "\"}");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> client(KEY, 0, 10).embed(List.of("0")));

        assertTrue(error.getMessage().contains("HTTP 401"), error.getMessage());
        assertFalse(error.getMessage().contains(KEY), "异常信息不应包含密钥");
        assertEquals(1, requests.size(), "鉴权失败不应拆批重试");
    }

    @Test
    void splitsBatchAndRetriesWhenTheRequestIsRejectedAsTooLong() {
        // 模拟服务一次最多接受 2 条
        responder = request -> request.get("input").size() > 2
                ? new Reply(400, "{\"error\":{\"message\":\"input too long\"}}")
                : new Reply(200, echoResponse(request));

        List<float[]> vectors = client(KEY, 0, 8).embed(List.of("0", "1", "2", "3", "4"));

        // 5 条被拒 → 2 + 3；其中的 3 条仍被拒 → 1 + 2
        assertEquals(List.of(5, 2, 3, 1, 2), requests.stream().map(r -> r.get("input").size()).toList());
        assertEchoed(vectors, 5);
    }

    @Test
    void givesUpWhenASingleTextIsRejected() {
        responder = request -> new Reply(400, "{\"error\":{\"message\":\"bad request\"}}");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> client(KEY, 0, 8).embed(List.of("0", "1")));

        assertTrue(error.getMessage().contains("HTTP 400"), error.getMessage());
        assertEquals(2, requests.size(), "2 条 → 拆成 1 + 1，第一条单条被拒后直接抛出");
    }

    @Test
    void rejectsIncompleteResponses() {
        responder = request -> new Reply(200, "{\"data\":[{\"index\":0,\"embedding\":[1.0]}]}");
        assertThrows(IllegalStateException.class, () -> client(KEY, 0, 10).embed(List.of("0", "1")));

        responder = request -> new Reply(200, "{\"data\":[{\"index\":0,\"embedding\":[]}]}");
        assertThrows(IllegalStateException.class, () -> client(KEY, 0, 10).embed(List.of("0")));

        responder = request -> new Reply(200, "{}");
        assertThrows(IllegalStateException.class, () -> client(KEY, 0, 10).embed(List.of("0")));
    }

    @Test
    void disabledWhenAnyRequiredSettingIsBlank() {
        assertFalse(client("", 0, 10).enabled());
        assertFalse(new EmbeddingClient("", KEY, "test-model", 0, 10).enabled());
        assertFalse(new EmbeddingClient(baseUrl, KEY, "", 0, 10).enabled());
        assertTrue(client(KEY, 0, 10).enabled());
        assertThrows(IllegalStateException.class, () -> client("", 0, 10).embed(List.of("0")));
    }
}
