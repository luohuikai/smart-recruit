package com.recruit.agent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.agent.client.AiPurpose;
import com.recruit.agent.client.ChatClient;
import com.recruit.agent.entity.AiCallLog;
import com.recruit.agent.mapper.AiCallLogMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 智能助手和大模型打交道的两步。三件事：
 * 1. 模型只能在给它的查询清单里选，选了清单以外的当作不查；
 * 2. 回答只能按给出的数据说，数据原样交给模型，回答边生成边能读到；
 * 3. 没有模型、模型答非所问时退回本地规则：按关键词选查询、把数据列出来
 */
class AssistantServiceTest {

    private static final long CONVERSATION = 7L;
    private static final List<Map<String, Object>> SEEKER_TOOLS = List.of(
            spec("my_applications", "我的投递记录"), spec("recommend_jobs", "为我推荐的岗位"), spec("search_jobs", "按条件找岗位"));
    private static final List<Map<String, Object>> ADMIN_TOOLS = List.of(
            spec("search_jobs", "按条件找岗位"), spec("platform_stats", "平台整体数据"));

    private final ChatClient chatClient = mock(ChatClient.class);
    private final AiCallLogMapper callLogMapper = mock(AiCallLogMapper.class);
    private final TurnStreams streams = new TurnStreams();
    private final AssistantService service = new AssistantService(chatClient,
            new AiCallRecorder(chatClient, callLogMapper), streams, new ObjectMapper());

    private static Map<String, Object> spec(String name, String description) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("name", name);
        spec.put("description", description);
        spec.put("args", "无参数");
        return spec;
    }

    private void modelOn() {
        when(chatClient.enabled()).thenReturn(true);
        when(chatClient.model()).thenReturn("test-model");
    }

    private void modelRoutesWith(String reply) {
        modelOn();
        when(chatClient.chat(eq(AiPurpose.ASSISTANT_ROUTE), anyList(), eq(true)))
                .thenReturn(new ChatClient.Reply(reply, "test-model", new ChatClient.Usage(30, 12)));
    }

    private AiMeta meta(Map<String, Object> result) {
        return (AiMeta) result.get(AiCallRecorder.META_KEY);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theModelPicksAQueryFromTheListItWasGiven() {
        modelRoutesWith("{\"tool\":\"my_applications\",\"args\":{\"status\":\"VIEWED\"},\"reason\":\"问的是投递进度\"}");
        List<Map<String, Object>> history = List.of(Map.of("role", "USER", "content", "你好"), Map.of("role", "ASSISTANT", "content", "你好，有什么可以帮你"));

        Map<String, Object> route = service.route("我已查看的投递有哪些", "SEEKER", history, SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION));

        assertEquals("my_applications", route.get("tool"));
        assertEquals(Map.of("status", "VIEWED"), route.get("args"));
        assertEquals("问的是投递进度", route.get("reason"));
        assertEquals(AiCallLog.SOURCE_MODEL, meta(route).source());
        assertEquals(30, meta(route).promptTokens());
        // 选查询这一步开始时先登记“在想”，回答结束时才收尾
        assertEquals(TurnStreams.THINKING, streams.turn(TurnStreams.ASSISTANT, CONVERSATION).phase());

        ArgumentCaptor<List<ChatClient.Message>> messages = ArgumentCaptor.forClass(List.class);
        verify(chatClient).chat(eq(AiPurpose.ASSISTANT_ROUTE), messages.capture(), eq(true));
        List<ChatClient.Message> sent = messages.getValue();
        assertEquals(AssistantService.ROUTER_SYSTEM, sent.get(0).content());
        // 历史对话一问一答各占一条，当前的问话单独放在最后
        assertEquals(List.of("system", "user", "assistant", "user"), sent.stream().map(ChatClient.Message::role).toList());
        String prompt = sent.get(3).content();
        assertTrue(prompt.contains("求职者"), prompt);
        assertTrue(prompt.contains("my_applications") && prompt.contains("recommend_jobs") && prompt.contains("search_jobs"), prompt);
        assertFalse(prompt.contains("platform_stats"), "别的角色的查询不告诉模型");
        assertTrue(prompt.contains("我已查看的投递有哪些"), prompt);
    }

    @Test
    void aQueryOutsideTheListMeansNoData() {
        modelRoutesWith("{\"tool\":\"platform_stats\",\"args\":{},\"reason\":\"越权\"}");

        Map<String, Object> route = service.route("平台有多少用户", "SEEKER", List.of(), SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION));

        assertEquals(AssistantService.NO_TOOL, route.get("tool"));
        assertEquals(Map.of(), route.get("args"));
    }

    @Test
    void withoutAModelTheQueryIsChosenByKeywords() {
        Map<String, Object> seeker = service.route("我投了哪些岗位", "SEEKER", List.of(), SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION));
        assertEquals("my_applications", seeker.get("tool"));
        assertEquals(AiCallLog.SOURCE_RULE, meta(seeker).source());
        assertEquals(AiCallLog.REASON_NOT_CONFIGURED, meta(seeker).fallbackReason());

        assertEquals("recommend_jobs", service.route("给我推荐几个岗位", "SEEKER", List.of(), SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION)).get("tool"));
        assertEquals("search_jobs", service.route("有哪些前端岗位", "SEEKER", List.of(), SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION)).get("tool"));
        assertEquals("platform_stats", service.route("平台现在有多少用户", "ADMIN", List.of(), ADMIN_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION)).get("tool"));
        // 求职者的工具清单里没有平台统计，问了也选不到
        assertEquals(AssistantService.NO_TOOL, service.route("平台现在有多少用户", "SEEKER", List.of(), SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION)).get("tool"));
        // 常识问题不查数据
        assertEquals(AssistantService.NO_TOOL, service.route("简历里要不要写自我介绍", "SEEKER", List.of(), SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION)).get("tool"));
    }

    @Test
    void aReplyThatIsNotJsonFallsBackToKeywordsAndSaysWhy() {
        modelRoutesWith("好的，我来帮你看看");

        Map<String, Object> route = service.route("我接下来有几场面试", "SEEKER", List.of(), SEEKER_TOOLS, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", CONVERSATION));

        assertEquals(AssistantService.NO_TOOL, route.get("tool"));
        assertEquals(AiCallLog.SOURCE_RULE, meta(route).source());
        assertEquals(AiCallLog.REASON_BAD_RESPONSE, meta(route).fallbackReason());
    }

    @Test
    @SuppressWarnings("unchecked")
    void theAnswerIsBuiltFromTheDataAndCanBeReadWhileItIsBeingGenerated() {
        modelOn();
        // 生产里“选查询”那一步先登记了在想，这里直接登记
        streams.thinking(TurnStreams.ASSISTANT, CONVERSATION);
        List<String> seenWhileGenerating = new ArrayList<>();
        when(chatClient.chatStream(eq(AiPurpose.ASSISTANT_ANSWER), anyList(), eq(true), any()))
                .thenAnswer(call -> {
                    java.util.function.Consumer<String> onDelta = call.getArgument(3);
                    onDelta.accept("{\"message\": \"你一共投了 2 个");
                    seenWhileGenerating.add(streams.turn(TurnStreams.ASSISTANT, CONVERSATION).partial());
                    onDelta.accept("岗位，最近的是 Java 后端开发。\"}");
                    return new ChatClient.Usage(120, 18);
                });

        Map<String, Object> answer = service.answer("我投了哪些岗位", "SEEKER", List.of(), "我的投递",
                "我一共投递了 2 个岗位：\n1. Java 后端开发", CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ANSWER, "CONVERSATION", CONVERSATION));

        assertEquals("你一共投了 2 个岗位，最近的是 Java 后端开发。", answer.get("message"));
        assertEquals(AiCallLog.SOURCE_MODEL, answer.get("source"));
        assertEquals(AiCallLog.SOURCE_MODEL, meta(answer).source());
        assertEquals(18, meta(answer).completionTokens());
        // 生成过程中页面读到的是“到目前为止的全文”，结束后收尾
        assertEquals(List.of("你一共投了 2 个"), seenWhileGenerating);
        assertEquals(TurnStreams.DONE, streams.turn(TurnStreams.ASSISTANT, CONVERSATION).phase());

        ArgumentCaptor<List<ChatClient.Message>> messages = ArgumentCaptor.forClass(List.class);
        verify(chatClient).chatStream(eq(AiPurpose.ASSISTANT_ANSWER), messages.capture(), eq(true), any());
        List<ChatClient.Message> sent = messages.getValue();
        assertEquals(AssistantService.DATA_SYSTEM, sent.get(0).content());
        String prompt = sent.get(1).content();
        assertTrue(prompt.contains("<data>\n我一共投递了 2 个岗位：\n1. Java 后端开发\n</data>"), prompt);
        assertTrue(prompt.contains("我的投递") && prompt.contains("求职者") && prompt.contains("我投了哪些岗位"), prompt);
    }

    @Test
    @SuppressWarnings("unchecked")
    void withoutDataTheAnswerIsAGeneralOne() {
        modelOn();
        streams.thinking(TurnStreams.ASSISTANT, CONVERSATION);
        when(chatClient.chatStream(any(), anyList(), anyBoolean(), any())).thenReturn(new ChatClient.Usage(50, 20));
        when(chatClient.chat(eq(AiPurpose.ASSISTANT_ANSWER), anyList(), eq(true)))
                .thenReturn(new ChatClient.Reply("{\"message\":\"先写项目里你做了什么。\"}", "test-model", null));

        Map<String, Object> answer = service.answer("简历的项目经历怎么写", "SEEKER", List.of(), null, null, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ANSWER, "CONVERSATION", CONVERSATION));

        assertEquals("先写项目里你做了什么。", answer.get("message"));
        assertEquals(TurnStreams.DONE, streams.turn(TurnStreams.ASSISTANT, CONVERSATION).phase());
        ArgumentCaptor<List<ChatClient.Message>> messages = ArgumentCaptor.forClass(List.class);
        verify(chatClient).chatStream(eq(AiPurpose.ASSISTANT_ANSWER), messages.capture(), eq(true), any());
        assertEquals(AssistantService.GENERAL_SYSTEM, messages.getValue().get(0).content());
        assertFalse(messages.getValue().get(1).content().contains("<data>"));
    }

    @Test
    void anEmptyAnswerFallsBackToListingTheData() {
        modelOn();
        streams.thinking(TurnStreams.ASSISTANT, CONVERSATION);
        when(chatClient.chat(eq(AiPurpose.ASSISTANT_ANSWER), anyList(), eq(true)))
                .thenReturn(new ChatClient.Reply("{\"message\":\"  \"}", "test-model", null));

        Map<String, Object> answer = service.answer("我投了哪些岗位", "SEEKER", List.of(), "我的投递", "我一共投递了 2 个岗位", CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ANSWER, "CONVERSATION", CONVERSATION));

        assertEquals(AiCallLog.SOURCE_RULE, answer.get("source"));
        assertTrue(answer.get("message").toString().contains("我一共投递了 2 个岗位"), answer.get("message").toString());
        assertEquals(AiCallLog.REASON_BAD_RESPONSE, meta(answer).fallbackReason());
        assertEquals(TurnStreams.DONE, streams.turn(TurnStreams.ASSISTANT, CONVERSATION).phase());
    }

    @Test
    void withoutAModelTheAnswerListsTheDataOrExplainsWhatItCanDo() {
        Map<String, Object> withData = service.answer("我投了哪些岗位", "SEEKER", List.of(), "我的投递", "我一共投递了 2 个岗位", CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ANSWER, "CONVERSATION", CONVERSATION));
        assertEquals(AiCallLog.SOURCE_RULE, withData.get("source"));
        assertTrue(withData.get("message").toString().contains("我一共投递了 2 个岗位"));

        String general = service.answer("简历怎么写", "SEEKER", List.of(), null, null, CONVERSATION,
                AiCall.of(AiPurpose.ASSISTANT_ANSWER, "CONVERSATION", CONVERSATION)).get("message").toString();
        assertTrue(general.contains("只能帮你查平台里的数据") && general.contains("我投了哪些岗位"), general);

        String hr = service.answer("怎么面试", "HR", List.of(), null, null, null,
                AiCall.of(AiPurpose.ASSISTANT_ANSWER, "CONVERSATION", null)).get("message").toString();
        assertTrue(hr.contains("招聘看板"), hr);
        // 没有对话 ID 时不登记流式进度，也不会出错
        assertNull(streams.turn(TurnStreams.ASSISTANT, null));
    }
}
