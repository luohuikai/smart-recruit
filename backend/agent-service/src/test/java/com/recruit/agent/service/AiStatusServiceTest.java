package com.recruit.agent.service;

import com.recruit.agent.client.ChatClient;
import com.recruit.agent.client.EmbeddingClient;
import com.recruit.agent.client.LlmException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 页面顶部的状态胶囊靠它回答三个问题：智能服务在不在、连的是哪个模型、配置从哪来。
 * 看状态不能调用大模型（首页每次打开都调）；只有连通性测试才真的各请求一次
 */
class AiStatusServiceTest {

    private final ChatClient chatClient = mock(ChatClient.class);
    private final EmbeddingClient embeddingClient = mock(EmbeddingClient.class);
    private final AiStatusService service = new AiStatusService(chatClient, embeddingClient, "file");

    private void configured() {
        when(chatClient.enabled()).thenReturn(true);
        when(chatClient.model()).thenReturn("glm-5.2");
        when(chatClient.provider()).thenReturn("open.bigmodel.cn");
        when(embeddingClient.enabled()).thenReturn(true);
        when(embeddingClient.model()).thenReturn("embedding-3");
        when(embeddingClient.provider()).thenReturn("open.bigmodel.cn");
    }

    @Test
    @SuppressWarnings("unchecked")
    void statusReportsBothModelsWithoutCallingThem() {
        configured();

        Map<String, Object> status = service.status();

        assertEquals("UP", status.get("agentService"));
        assertEquals("file", status.get("configSource"));
        assertEquals(Map.of("configured", true, "model", "glm-5.2", "provider", "open.bigmodel.cn"), status.get("chat"));
        assertEquals(Map.of("configured", true, "model", "embedding-3", "provider", "open.bigmodel.cn"),
                status.get("embedding"));
        verify(chatClient, never()).chat(anyList(), anyDouble(), anyBoolean());
        verify(embeddingClient, never()).embed(anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void unconfiguredModelsAreReportedAsNotConfiguredWithoutNames() {
        when(chatClient.enabled()).thenReturn(false);
        when(embeddingClient.enabled()).thenReturn(false);

        Map<String, Object> status = service.status();

        for (String part : List.of("chat", "embedding")) {
            Map<String, Object> model = (Map<String, Object>) status.get(part);
            assertEquals(false, model.get("configured"));
            assertNull(model.get("model"), "没配置就不报模型名，免得页面上显示一个其实没在用的模型");
            assertNull(model.get("provider"));
        }
        verify(chatClient, never()).model();
        verify(embeddingClient, never()).model();
    }

    @Test
    @SuppressWarnings("unchecked")
    void testAsksEachConfiguredModelOnceAndMeasuresIt() {
        configured();
        when(chatClient.chat(anyList(), eq(0.0), eq(false)))
                .thenReturn(new ChatClient.Reply("正常", "glm-5.2-实际返回", null));
        when(embeddingClient.embed(anyList())).thenReturn(List.of(new float[2048]));

        Map<String, Object> result = service.test();
        Map<String, Object> chat = (Map<String, Object>) result.get("chat");
        Map<String, Object> embedding = (Map<String, Object>) result.get("embedding");

        assertEquals(true, chat.get("ok"));
        assertEquals("正常", chat.get("reply"));
        assertEquals("glm-5.2-实际返回", chat.get("replyModel"));
        assertEquals("glm-5.2", chat.get("model"), "配的是哪个模型仍然报出来，和实际返回的分开看");
        assertEquals(true, embedding.get("ok"));
        assertEquals(2048, embedding.get("dimensions"));
        assertTrue((Long) chat.get("latencyMs") >= 0);
        assertTrue((Long) embedding.get("latencyMs") >= 0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailingModelIsReportedNotThrown() {
        configured();
        when(chatClient.chat(anyList(), anyDouble(), anyBoolean()))
                .thenThrow(LlmException.http(429, "大模型服务调用失败：HTTP 429，Rate limit reached"));

        Map<String, Object> chat = (Map<String, Object>) service.test().get("chat");

        assertEquals(false, chat.get("ok"));
        assertTrue(((String) chat.get("error")).contains("HTTP 429"), (String) chat.get("error"));
        assertNull(chat.get("reply"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void unconfiguredModelsAreSkippedByTheTest() {
        when(chatClient.enabled()).thenReturn(false);
        when(embeddingClient.enabled()).thenReturn(true);
        when(embeddingClient.model()).thenReturn("embedding-3");
        when(embeddingClient.embed(anyList())).thenReturn(List.of(new float[8]));

        Map<String, Object> result = service.test();

        assertFalse(((Map<String, Object>) result.get("chat")).containsKey("ok"));
        assertEquals(true, ((Map<String, Object>) result.get("embedding")).get("ok"));
        verify(chatClient, never()).chat(anyList(), anyDouble(), anyBoolean());
    }

    /** 服务商的错误说明可能很长、还带换行：压成一行并截短，页面上才放得下 */
    @Test
    @SuppressWarnings("unchecked")
    void longMultiLineErrorsAreShortenedToOneLine() {
        configured();
        when(chatClient.chat(anyList(), anyDouble(), anyBoolean()))
                .thenThrow(new IllegalStateException("第一行\n\n第二行 " + "很长的说明".repeat(40)));

        String error = (String) ((Map<String, Object>) service.test().get("chat")).get("error");

        assertFalse(error.contains("\n"));
        assertTrue(error.length() <= 121, "最多 120 个字加一个省略号");
        assertTrue(error.startsWith("第一行 第二行"));
    }

    /** 服务商在 Key 填错时的报错里会原样带回 Key，这段文字要显示到管理页面上，不能把 Key 带出去 */
    @Test
    @SuppressWarnings("unchecked")
    void aProviderErrorThatEchoesTheKeyIsShownWithoutIt() {
        configured();
        when(chatClient.apiKey()).thenReturn("sk-1234567890abcdefghijklmnop");
        when(chatClient.chat(anyList(), anyDouble(), anyBoolean()))
                .thenThrow(LlmException.http(401, "Incorrect API key provided: sk-1234567890abcdefghijklmnop"));

        String error = (String) ((Map<String, Object>) service.test().get("chat")).get("error");

        assertTrue(error.startsWith("Incorrect API key provided: ***"), error);
        assertFalse(error.contains("1234567890abcdefghijklmnop"), error);
    }
}
