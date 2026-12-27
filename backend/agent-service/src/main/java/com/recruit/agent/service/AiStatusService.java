package com.recruit.agent.service;

import com.recruit.agent.client.ChatClient;
import com.recruit.agent.client.EmbeddingClient;
import com.recruit.agent.client.KeyRedactor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 大模型接入的状态：页面上“现在连的是哪个模型 / 是不是本地规则 / 智能服务在不在运行”都从这里来。
 *
 * status() 只看配置，不调用大模型，首页每次打开都可以调；
 * test() 是管理员点“测试连接”时才调的：真的各请求一次对话模型和向量化模型，很短，几乎不花 token。
 * 两个方法都不会把 Key 返回出去。
 */
@Service
public class AiStatusService {

    private final ChatClient chatClient;
    private final EmbeddingClient embeddingClient;
    /** 配置从哪来：file（secrets.env）/ env（环境变量）/ none */
    private final String configSource;

    public AiStatusService(ChatClient chatClient, EmbeddingClient embeddingClient,
                           @Value("${secrets.source:none}") String configSource) {
        this.chatClient = chatClient;
        this.embeddingClient = embeddingClient;
        this.configSource = configSource;
    }

    public Map<String, Object> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("agentService", "UP");
        status.put("chat", chatStatus());
        status.put("embedding", embeddingStatus());
        status.put("configSource", configSource);
        return status;
    }

    public Map<String, Object> test() {
        Map<String, Object> chat = chatStatus();
        Map<String, Object> embedding = embeddingStatus();
        if (Boolean.TRUE.equals(chat.get("configured"))) {
            chat.putAll(probeChat());
        }
        if (Boolean.TRUE.equals(embedding.get("configured"))) {
            embedding.putAll(probeEmbedding());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("agentService", "UP");
        result.put("chat", chat);
        result.put("embedding", embedding);
        result.put("configSource", configSource);
        return result;
    }

    private Map<String, Object> chatStatus() {
        Map<String, Object> chat = new LinkedHashMap<>();
        boolean configured = chatClient.enabled();
        chat.put("configured", configured);
        chat.put("model", configured ? chatClient.model() : null);
        chat.put("provider", configured ? chatClient.provider() : null);
        return chat;
    }

    private Map<String, Object> embeddingStatus() {
        Map<String, Object> embedding = new LinkedHashMap<>();
        boolean configured = embeddingClient.enabled();
        embedding.put("configured", configured);
        embedding.put("model", configured ? embeddingClient.model() : null);
        embedding.put("provider", configured ? embeddingClient.provider() : null);
        return embedding;
    }

    /** 对话模型：问一句只需要两个字回答的话，记下耗时、模型实际报的名字和回复 */
    private Map<String, Object> probeChat() {
        long start = System.nanoTime();
        Map<String, Object> probe = new LinkedHashMap<>();
        try {
            ChatClient.Reply reply = chatClient.chat(List.of(ChatClient.Message.user("连通性测试，请只回复两个字：正常")), 0, false);
            probe.put("ok", true);
            probe.put("replyModel", reply.model());
            probe.put("reply", brief(reply.content()));
        } catch (RuntimeException e) {
            probe.put("ok", false);
            probe.put("error", brief(e.getMessage()));
        }
        probe.put("latencyMs", elapsedMs(start));
        return probe;
    }

    /** 向量化模型：把一句话变成向量，记下耗时和维度 */
    private Map<String, Object> probeEmbedding() {
        long start = System.nanoTime();
        Map<String, Object> probe = new LinkedHashMap<>();
        try {
            List<float[]> vectors = embeddingClient.embed(List.of("连通性测试"));
            probe.put("ok", !vectors.isEmpty() && vectors.get(0).length > 0);
            probe.put("dimensions", vectors.isEmpty() ? 0 : vectors.get(0).length);
        } catch (RuntimeException e) {
            probe.put("ok", false);
            probe.put("error", brief(e.getMessage()));
        }
        probe.put("latencyMs", elapsedMs(start));
        return probe;
    }

    /** 压成一行并截短；先擦掉里面可能带出来的 Key（服务商的报错有时会原样带回 Key） */
    private String brief(String text) {
        String line = KeyRedactor.redact(text, chatClient.apiKey(), embeddingClient.apiKey());
        if (line == null) {
            return null;
        }
        line = line.replaceAll("\\s+", " ").trim();
        return line.length() <= 120 ? line : line.substring(0, 120) + "…";
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
    }
}
