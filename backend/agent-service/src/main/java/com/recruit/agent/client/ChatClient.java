package com.recruit.agent.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * OpenAI 兼容的 Chat Completions 客户端，默认接 DeepSeek，换服务商时改 base-url 与 model 即可。
 *
 * 职责只有四件事：按用途带上采样温度、带上服务商特有的额外请求字段、返回 token 用量、支持流式输出。
 * 提示词怎么写、失败了怎么降级，都不在这里。
 */
@Component
public class ChatClient {

    /** 一条对话消息，role 为 system / user / assistant */
    public record Message(String role, String content) {

        public static Message system(String content) {
            return new Message("system", content);
        }

        public static Message user(String content) {
            return new Message("user", content);
        }
    }

    /** 模型返回的 token 用量；服务商没有返回时为 null */
    public record Usage(Integer promptTokens, Integer completionTokens) {
    }

    /** 一次非流式调用的结果 */
    public record Reply(String content, String model, Usage usage) {
    }

    private final RestClient restClient;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    /** 每次请求都并进去的服务商特有字段，没有配置时是空对象 */
    private final ObjectNode extraBody;
    private final Duration readTimeout;

    public ChatClient(@Value("${llm.base-url:https://api.deepseek.com}") String baseUrl,
                      @Value("${llm.api-key:}") String apiKey,
                      @Value("${llm.model:deepseek-chat}") String model,
                      @Value("${llm.extra-body:}") String extraBody,
                      @Value("${llm.connect-timeout-seconds:10}") int connectTimeoutSeconds,
                      @Value("${llm.read-timeout-seconds:90}") int readTimeoutSeconds,
                      ObjectMapper objectMapper) {
        this.baseUrl = StringUtils.trimTrailingCharacter(baseUrl, '/');
        this.apiKey = apiKey;
        this.model = model;
        this.objectMapper = objectMapper;
        this.extraBody = parseExtraBody(extraBody);
        this.readTimeout = Duration.ofSeconds(readTimeoutSeconds);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(connectTimeoutSeconds));
        factory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder()
                .baseUrl(this.baseUrl)
                .requestFactory(factory)
                .build();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeoutSeconds))
                .build();
    }

    /** 是否已配置 API Key；未配置时由上层改用本地规则 */
    public boolean enabled() {
        return StringUtils.hasText(apiKey);
    }

    /** 配置的 Key。只用来把服务商报错里带出来的 Key 擦掉（见 KeyRedactor），不要写进日志或返回给前端 */
    public String apiKey() {
        return apiKey;
    }

    public String model() {
        return model;
    }

    /** 同步调用：temperature 取该用途的固定值；jsonMode 为 true 时要求模型只输出 JSON 对象 */
    public Reply chat(AiPurpose purpose, List<Message> messages, boolean jsonMode) {
        requireEnabled();
        return send(requestBody(purpose, messages, jsonMode));
    }

    /** 同步调用，温度直接给：给不对应任何智能体的调用用（例如连通性测试） */
    public Reply chat(List<Message> messages, double temperature, boolean jsonMode) {
        requireEnabled();
        return send(requestBody(messages, temperature, jsonMode));
    }

    private Reply send(ObjectNode body) {
        body.put("stream", false);
        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body.toString())
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw failure(e.getStatusCode().value(), e.getResponseBodyAsString());
        } catch (ResourceAccessException e) {
            throw LlmException.transport("大模型服务连接失败: " + e.getMessage(), e);
        }
        if (response == null) {
            throw LlmException.badResponse("大模型返回为空");
        }
        JsonNode content = response.path("choices").path(0).path("message").path("content");
        if (content.isMissingNode() || content.isNull()) {
            throw LlmException.badResponse("大模型未返回 choices");
        }
        return new Reply(content.asText(), response.path("model").asText(model), usageOf(response));
    }

    /** 兼容旧调用的简写：一条系统消息加一条用户消息 */
    public Reply chat(AiPurpose purpose, String systemPrompt, String userPrompt, boolean jsonMode) {
        return chat(purpose, List.of(Message.system(systemPrompt), Message.user(userPrompt)), jsonMode);
    }

    /**
     * 流式调用：模型每产出一段文本就回调一次 onDelta，方法本身阻塞到输出结束，返回这一次的 token 用量。
     * 多轮对话这种用户要盯着看结果的场景用流式，否则要等整段生成完才显示。
     * jsonMode 为 true 时同样要求模型只输出 JSON 对象。
     * 用量只有服务商在流里带了才有（OpenAI 兼容接口并不保证），所以请求里会请服务商在最后一片带上用量。
     */
    public Usage chatStream(AiPurpose purpose, List<Message> messages, boolean jsonMode, Consumer<String> onDelta) {
        requireEnabled();
        ObjectNode body = requestBody(purpose, messages, jsonMode);
        body.put("stream", true);
        body.putObject("stream_options").put("include_usage", true);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                // 这个超时只管等到响应头的时间；正文的时长由数据到达的间隔决定
                .timeout(readTimeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException(LlmException.Kind.CONNECTION, "等待大模型流式输出时被中断", null, e);
        } catch (Exception e) {
            throw LlmException.transport("大模型服务连接失败: " + e.getMessage(), e);
        }
        if (response.statusCode() / 100 != 2) {
            throw failure(response.statusCode(), readLimited(response.body()));
        }
        Usage usage = null;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode chunk = objectMapper.readTree(data);
                JsonNode delta = chunk.path("choices").path(0).path("delta").path("content");
                if (delta.isTextual() && !delta.asText().isEmpty()) {
                    onDelta.accept(delta.asText());
                }
                if (chunk.hasNonNull("usage")) {
                    usage = usageOf(chunk);
                }
            }
        } catch (java.io.IOException e) {
            throw new LlmException(LlmException.Kind.CONNECTION, "读取大模型流式输出失败: " + e.getMessage(), null, e);
        }
        return usage;
    }

    /** 服务商的主机名，例如 open.bigmodel.cn；页面上显示“连的是哪一家”用 */
    public String provider() {
        return URI.create(baseUrl).getHost();
    }

    private void requireEnabled() {
        if (!enabled()) {
            throw new IllegalStateException("大模型 API Key 未配置");
        }
    }

    /**
     * 额外请求字段是一个 JSON 对象，原样并入每次请求，用来带 OpenAI 格式里没有、服务商自己定义的参数。
     * 例如智谱 GLM-5.x 默认带思考过程，配 {"thinking":{"type":"disabled"}} 关掉。
     * 写错了就在启动时失败：配置错了还照常运行，等于悄悄换了一种行为
     */
    private ObjectNode parseExtraBody(String extraBody) {
        if (!StringUtils.hasText(extraBody)) {
            return objectMapper.createObjectNode();
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(extraBody);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("llm.extra-body 不是合法的 JSON: " + e.getOriginalMessage(), e);
        }
        if (!(node instanceof ObjectNode object)) {
            throw new IllegalStateException("llm.extra-body 必须是 JSON 对象，例如 {\"thinking\":{\"type\":\"disabled\"}}");
        }
        return object;
    }

    private ObjectNode requestBody(AiPurpose purpose, List<Message> messages, boolean jsonMode) {
        return requestBody(messages, purpose.temperature(), jsonMode);
    }

    private ObjectNode requestBody(List<Message> messages, double temperature, boolean jsonMode) {
        // 额外字段先放进去，下面客户端自己负责的字段会盖住同名项：模型、消息、温度、输出格式不能被配置改掉
        ObjectNode body = extraBody.deepCopy();
        body.put("model", model);
        ArrayNode array = body.putArray("messages");
        for (Message message : messages) {
            ObjectNode node = array.addObject();
            node.put("role", message.role());
            node.put("content", message.content());
        }
        body.put("temperature", temperature);
        if (jsonMode) {
            body.putObject("response_format").put("type", "json_object");
        }
        return body;
    }

    private Usage usageOf(JsonNode response) {
        JsonNode usage = response.path("usage");
        if (usage.isMissingNode() || usage.isNull()) {
            return null;
        }
        return new Usage(intOrNull(usage.get("prompt_tokens")), intOrNull(usage.get("completion_tokens")));
    }

    private Integer intOrNull(JsonNode node) {
        return node == null || !node.isNumber() ? null : node.intValue();
    }

    /** 出错时只保留状态码和服务商的简短说明，不带上响应体原文；限流和超时按状态码单独归类 */
    private LlmException failure(int status, String responseBody) {
        StringBuilder message = new StringBuilder("大模型服务调用失败：HTTP ").append(status);
        try {
            JsonNode error = objectMapper.readTree(responseBody).path("error").path("message");
            if (error.isTextual() && StringUtils.hasText(error.asText())) {
                String text = error.asText();
                message.append("，").append(text.length() <= 200 ? text : text.substring(0, 200));
            }
        } catch (Exception ignored) {
            // 响应体不是 JSON，只报状态码
        }
        return LlmException.http(status, message.toString());
    }

    private String readLimited(InputStream in) {
        try (in) {
            byte[] bytes = in.readNBytes(4096);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return "";
        }
    }
}
