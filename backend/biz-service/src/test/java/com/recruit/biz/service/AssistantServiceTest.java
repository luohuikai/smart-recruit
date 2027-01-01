package com.recruit.biz.service;

import com.recruit.biz.entity.AssistantConversation;
import com.recruit.biz.entity.AssistantMessage;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.AssistantConversationMapper;
import com.recruit.biz.mapper.AssistantMessageMapper;
import com.recruit.common.ai.AiSource;
import com.recruit.common.auth.UserContext;
import com.recruit.common.cache.CacheKeys;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 智能助手的编排。四件事：
 * 1. 一问一答都存进对话，第一句问话当标题；不给对话编号时开一个新的（有现成的空对话就用它）；
 * 2. 模型选的查询再核对一遍角色，用不了的当作没查；
 * 3. 同一个对话一次只回答一句（Redis 锁挡住连点），对话只属于本人；
 * 4. 智能服务没在运行时，问的话留着，回一句能照着做的话
 */
class AssistantServiceTest {

    private static final long ME = 5L;

    private final AssistantConversationMapper conversationMapper = mock(AssistantConversationMapper.class);
    private final AssistantMessageMapper messageMapper = mock(AssistantMessageMapper.class);
    private final AssistantTools tools = mock(AssistantTools.class);
    private final AgentFeignClient agent = mock(AgentFeignClient.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final AssistantService service = new AssistantService(conversationMapper, messageMapper, tools, agent, redis);

    private long nextMessageId = 1;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void login() {
        UserContext.set(new UserContext.LoginUser(ME, "seeker", "SEEKER"));
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        when(conversationMapper.insert(any(AssistantConversation.class))).thenAnswer(call -> {
            call.<AssistantConversation>getArgument(0).setId(100L);
            return 1;
        });
        when(messageMapper.insert(any(AssistantMessage.class))).thenAnswer(call -> {
            AssistantMessage message = call.getArgument(0);
            message.setId(nextMessageId++);
            return 1;
        });
        when(messageMapper.selectList(any())).thenReturn(List.of());
    }

    @AfterEach
    void logout() {
        UserContext.clear();
    }

    private static Map<String, Object> tool(String name) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("name", name);
        return spec;
    }

    private static Map<String, Object> turn(String role, String content) {
        Map<String, Object> turn = new LinkedHashMap<>();
        turn.put("role", role);
        turn.put("content", content);
        return turn;
    }

    @Test
    @SuppressWarnings("unchecked")
    void aQuestionIsStoredAnsweredAndStoredAgainInANewConversation() {
        List<Map<String, Object>> specs = List.of(tool("my_applications"), tool("search_jobs"));
        when(tools.specsFor("SEEKER")).thenReturn(specs);
        when(tools.supports("SEEKER", "my_applications")).thenReturn(true);
        when(tools.labelOf("my_applications")).thenReturn("我的投递");
        when(tools.run("SEEKER", ME, "my_applications", Map.of("status", "VIEWED"))).thenReturn("我一共投递了 2 个岗位");
        when(agent.assistantRoute(any())).thenReturn(Result.ok(Map.of(
                "tool", "my_applications", "args", Map.of("status", "VIEWED"), "reason", "问的是投递进度")));
        when(agent.assistantAnswer(any())).thenReturn(Result.ok(Map.of("message", "你投了两个岗位。", "source", "MODEL",
                "aiMeta", Map.of("source", "MODEL", "model", "glm-5.2", "latencyMs", 900))));

        Map<String, Object> result = service.send(null, "  我已查看的投递有哪些  ");

        Map<String, Object> conversation = (Map<String, Object>) result.get("conversation");
        assertEquals(100L, conversation.get("id"));
        assertEquals("我已查看的投递有哪些", conversation.get("title"), "第一句问话当标题，去掉首尾空白");
        assertEquals(2, conversation.get("messageCount"));
        Map<String, Object> message = (Map<String, Object>) result.get("message");
        assertEquals(AssistantMessage.ROLE_ASSISTANT, message.get("role"));
        assertEquals("你投了两个岗位。", message.get("content"));
        assertEquals("my_applications", message.get("tool"));
        assertEquals("我的投递", message.get("toolLabel"));
        assertEquals(AiSource.MODEL, message.get("source"));
        // 这句话是哪个模型说的也记下来，页面照实标出来；大模型答出来的不带“退回规则的原因”
        Map<String, Object> meta = (Map<String, Object>) message.get("aiMeta");
        assertEquals("glm-5.2", meta.get("model"));
        assertNull(meta.get("fallbackReason"));

        // 先存用户的话，再存助手的话
        ArgumentCaptor<AssistantMessage> stored = ArgumentCaptor.forClass(AssistantMessage.class);
        verify(messageMapper, times(2)).insert(stored.capture());
        assertEquals(List.of("USER", "ASSISTANT"), stored.getAllValues().stream().map(AssistantMessage::getRole).toList());
        assertEquals(100L, stored.getAllValues().get(0).getConversationId());
        assertNull(stored.getAllValues().get(0).getTool(), "用户的消息不带查询");
        assertNull(stored.getAllValues().get(0).getSource(), "用户的消息没有来源标记");
        assertEquals("glm-5.2", stored.getAllValues().get(1).getModel());

        // 选查询时带上：问话、角色、之前的对话、能用哪些查询、对话 ID
        ArgumentCaptor<Map<String, Object>> route = ArgumentCaptor.forClass(Map.class);
        verify(agent).assistantRoute(route.capture());
        assertEquals("我已查看的投递有哪些", route.getValue().get("question"));
        assertEquals("SEEKER", route.getValue().get("role"));
        assertEquals(List.of(), route.getValue().get("history"));
        assertEquals(specs, route.getValue().get("tools"));
        assertEquals(100L, route.getValue().get("refId"));
        // 查到的数据原样交给回答这一步
        ArgumentCaptor<Map<String, Object>> answer = ArgumentCaptor.forClass(Map.class);
        verify(agent).assistantAnswer(answer.capture());
        assertEquals("我一共投递了 2 个岗位", answer.getValue().get("data"));
        assertEquals("我的投递", answer.getValue().get("toolLabel"));
        assertEquals(100L, answer.getValue().get("refId"));
        // 回答完锁就释放
        verify(redis).delete(CacheKeys.assistantLock(100L));
    }

    @Test
    void aQueryTheRoleMayNotUseIsAnsweredWithoutData() {
        AssistantConversation conversation = new AssistantConversation();
        conversation.setId(100L);
        conversation.setUserId(ME);
        conversation.setTitle("旧对话");
        conversation.setMessageCount(4);
        when(conversationMapper.selectById(100L)).thenReturn(conversation);
        when(tools.specsFor("SEEKER")).thenReturn(List.of());
        when(tools.supports("SEEKER", "platform_stats")).thenReturn(false);
        when(agent.assistantRoute(any())).thenReturn(Result.ok(Map.of("tool", "platform_stats", "args", Map.of())));
        when(agent.assistantAnswer(any())).thenReturn(Result.ok(Map.of("message", "我查不到平台统计。", "source", AiSource.RULE,
                "aiMeta", Map.of("source", AiSource.RULE, "fallbackReason", "RATE_LIMITED"))));

        Map<String, Object> result = service.send(100L, "平台有多少用户");

        verify(tools, never()).run(any(), any(), any(), any());
        ArgumentCaptor<Map<String, Object>> answer = ArgumentCaptor.forClass(Map.class);
        verify(agent).assistantAnswer(answer.capture());
        assertNull(answer.getValue().get("data"));
        assertEquals(6, ((Map<String, Object>) result.get("conversation")).get("messageCount"));
        assertEquals("旧对话", ((Map<String, Object>) result.get("conversation")).get("title"), "标题只在第一句时定");
        assertNull(((Map<String, Object>) result.get("message")).get("tool"));
        // 本地规则回答的：记下为什么退回了规则，页面上说明；不带模型名
        Map<String, Object> meta = (Map<String, Object>) ((Map<String, Object>) result.get("message")).get("aiMeta");
        assertEquals("RATE_LIMITED", meta.get("fallbackReason"));
        assertNull(meta.get("model"));
    }

    @Test
    void theSameConversationAnswersOneQuestionAtATime() {
        AssistantConversation conversation = new AssistantConversation();
        conversation.setId(100L);
        conversation.setUserId(ME);
        when(conversationMapper.selectById(100L)).thenReturn(conversation);
        when(values.setIfAbsent(anyString(), anyString(), any())).thenReturn(false);

        BusinessException error = assertThrows(BusinessException.class, () -> service.send(100L, "再问一句"));

        assertEquals(429, error.getCode());
        verify(messageMapper, never()).insert(any(AssistantMessage.class));
        verify(agent, never()).assistantRoute(any());
        verify(values).setIfAbsent(eq(CacheKeys.assistantLock(100L)), eq("1"), eq(CacheKeys.ASSISTANT_LOCK_TTL));
    }

    @Test
    void aBrokenRedisDoesNotBlockTheUser() {
        when(values.setIfAbsent(anyString(), anyString(), any())).thenThrow(new IllegalStateException("Redis 没启动"));
        when(tools.specsFor("SEEKER")).thenReturn(List.of());
        when(agent.assistantRoute(any())).thenReturn(Result.ok(Map.of("tool", "none")));
        when(agent.assistantAnswer(any())).thenReturn(Result.ok(Map.of("message", "你好。", "source", AiSource.MODEL)));

        assertEquals("你好。", ((Map<String, Object>) service.send(null, "你好").get("message")).get("content"));
    }

    @Test
    void conversationsArePrivateToTheirOwner() {
        AssistantConversation mine = new AssistantConversation();
        mine.setId(100L);
        mine.setUserId(ME);
        when(conversationMapper.selectById(100L)).thenReturn(mine);
        when(conversationMapper.selectById(101L)).thenReturn(null);
        AssistantConversation theirs = new AssistantConversation();
        theirs.setId(102L);
        theirs.setUserId(9L);
        when(conversationMapper.selectById(102L)).thenReturn(theirs);
        when(messageMapper.selectList(any())).thenReturn(List.of(
                message(1L, "USER", "我投了哪些岗位"), message(2L, "ASSISTANT", "你投了两个岗位。")));
        when(agent.assistantStreamPartial(100L)).thenReturn(Result.ok(Map.of("phase", "speaking", "partial", "你投了")));

        Map<String, Object> messages = service.messages(100L);
        assertEquals(2, ((List<?>) messages.get("messages")).size());
        assertEquals(List.of("我投了哪些岗位？", "我接下来有几场面试？", "我的简历里有哪些技能？", "给我推荐一些岗位"),
                messages.get("suggestions"));
        assertEquals(Map.of("phase", "speaking", "partial", "你投了"), service.streaming(100L));

        assertEquals(403, assertThrows(BusinessException.class, () -> service.messages(102L)).getCode(), "别人的对话读不到");
        assertEquals(403, assertThrows(BusinessException.class, () -> service.streaming(102L)).getCode());
        assertEquals(404, assertThrows(BusinessException.class, () -> service.messages(101L)).getCode());
        assertEquals(404, assertThrows(BusinessException.class, () -> service.send(101L, "你好")).getCode());
    }

    @Test
    void whenTheAssistantServiceIsDownTheQuestionIsKeptAndAReplyIsStillStored() {
        when(tools.specsFor("SEEKER")).thenReturn(List.of());
        when(agent.assistantRoute(any())).thenThrow(new IllegalStateException("连接被拒绝"));
        when(agent.assistantAnswer(any())).thenThrow(new IllegalStateException("连接被拒绝"));

        Map<String, Object> result = service.send(null, "我投了哪些岗位");

        Map<String, Object> message = (Map<String, Object>) result.get("message");
        assertEquals(AssistantService.NO_ANSWER, message.get("content"));
        assertEquals(AiSource.RULE, message.get("source"));
        ArgumentCaptor<AssistantMessage> stored = ArgumentCaptor.forClass(AssistantMessage.class);
        verify(messageMapper, times(2)).insert(stored.capture());
        assertEquals("我投了哪些岗位", stored.getAllValues().get(0).getContent());
        assertEquals(2, ((Map<String, Object>) result.get("conversation")).get("messageCount"));
        verify(redis).delete(CacheKeys.assistantLock(100L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theModelSeesTheLastFewTurnsBeforeTheCurrentQuestion() {
        when(messageMapper.selectList(any())).thenReturn(List.of(
                message(4L, "ASSISTANT", "答三"), message(3L, "USER", "问三"),
                message(2L, "ASSISTANT", "答二"), message(1L, "USER", "很".repeat(500))));
        when(tools.specsFor("SEEKER")).thenReturn(List.of());
        when(agent.assistantRoute(any())).thenReturn(Result.ok(Map.of("tool", "none")));
        when(agent.assistantAnswer(any())).thenReturn(Result.ok(Map.of("message", "好的。", "source", AiSource.MODEL)));

        service.send(null, "问四");

        ArgumentCaptor<Map<String, Object>> route = ArgumentCaptor.forClass(Map.class);
        verify(agent).assistantRoute(route.capture());
        List<Map<String, Object>> history = (List<Map<String, Object>>) route.getValue().get("history");
        // 按时间顺序、只到当前这句问话为止；每条最长 400 字
        assertEquals(List.of(turn("USER", "很".repeat(400)), turn("ASSISTANT", "答二"), turn("USER", "问三"), turn("ASSISTANT", "答三")), history);
    }

    @Test
    void inputIsCheckedBeforeAnythingIsStored() {
        assertEquals(400, assertThrows(BusinessException.class, () -> service.send(null, "   ")).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> service.send(null, "长".repeat(1001))).getCode());
        verify(messageMapper, never()).insert(any(AssistantMessage.class));
        verify(conversationMapper, never()).insert(any(AssistantConversation.class));
    }

    @Test
    void openingWithoutAnyConversationGivesAnEmptyOneAndANewOneIsCreatedOnlyOnce() {
        when(conversationMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> open = service.open();

        assertNull(open.get("conversation"));
        assertEquals(List.of(), open.get("messages"));
        assertEquals(List.of("我投了哪些岗位？", "我接下来有几场面试？", "我的简历里有哪些技能？", "给我推荐一些岗位"),
                open.get("suggestions"));
        // “新对话”立刻落库：页面发第一句话之前就要知道对话编号（边生成边显示按编号取）
        AssistantConversation empty = new AssistantConversation();
        empty.setId(100L);
        empty.setUserId(ME);
        empty.setMessageCount(0);
        when(conversationMapper.selectById(100L)).thenReturn(empty);
        assertEquals(100L, ((Map<String, Object>) service.create().get("conversation")).get("id"));
        // 之前点过“新对话”却一句话没说的，沿用它，不重复建
        when(conversationMapper.selectOne(any())).thenReturn(empty);
        assertEquals(100L, ((Map<String, Object>) service.create().get("conversation")).get("id"));
        verify(conversationMapper, times(1)).insert(any(AssistantConversation.class));

        // 会话列表里每项带着标题、条数和时间
        AssistantConversation used = new AssistantConversation();
        used.setId(101L);
        used.setUserId(ME);
        used.setTitle("我投了哪些岗位");
        used.setMessageCount(6);
        when(conversationMapper.selectList(any())).thenReturn(List.of(used));
        Map<String, Object> item = (Map<String, Object>) service.conversations().get(0);
        assertEquals(101L, item.get("id"));
        assertEquals("我投了哪些岗位", item.get("title"));
        assertEquals(6, item.get("messageCount"));
    }

    private static AssistantMessage message(long id, String role, String content) {
        AssistantMessage message = new AssistantMessage();
        message.setId(id);
        message.setRole(role);
        message.setContent(content);
        return message;
    }
}
