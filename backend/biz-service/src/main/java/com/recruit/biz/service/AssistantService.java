package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.biz.entity.AssistantConversation;
import com.recruit.biz.entity.AssistantMessage;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.AssistantConversationMapper;
import com.recruit.biz.mapper.AssistantMessageMapper;
import com.recruit.biz.util.AiResults;
import com.recruit.common.ai.AiSource;
import com.recruit.common.auth.UserContext;
import com.recruit.common.cache.CacheKeys;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 智能助手的编排：一个对话里的一问一答存进 MySQL，回答由 agent-service 分两步生成——
 * 先让模型从当前用户能用的数据工具里选一个（见 {@link AssistantTools}），服务端把关后执行查询，
 * 再让模型按查到的数据组织回答（没查数据就按常识回答）。
 *
 * <p>几条约束：
 * <ul>
 *   <li>对话只属于创建它的用户，别的用户（包括管理员）读不到；</li>
 *   <li>同一个对话一次只回答一句：Redis 里的一把锁挡住连点，免得重复调用大模型。Redis 不可用时不挡，功能照常可用；</li>
 *   <li>用户的话先存下来再去问模型：回答没等来，问的话也不会丢；</li>
 *   <li>模型选的查询再核对一遍角色，求职责查不了 HR 的工具。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantService {

    /** 路由结果：不需要查数据（和 agent-service 约定一致） */
    static final String NO_TOOL = "none";
    /** 最多带几条历史对话给模型、每条最长多少字 */
    private static final int HISTORY_MESSAGES = 8;
    private static final int HISTORY_CHARS = 400;
    /** 一句问话最长多少字 */
    private static final int QUESTION_CHARS = 1000;
    /** 对话标题取第一句问话的前多少字 */
    private static final int TITLE_CHARS = 30;
    private static final int RECENT_CONVERSATIONS = 20;
    /** 智能服务没在运行时先给用户的这句话 */
    static final String NO_ANSWER = "智能服务暂时没有回应，请稍后再试。";
    /** 一句话都没回答出来时兜底的话 */
    static final String EMPTY_ANSWER = "这次没有回答出来，请换个说法再问一次。";

    private static final Map<String, List<String>> SUGGESTIONS = Map.of(
            "SEEKER", List.of("我投了哪些岗位？", "我接下来有几场面试？", "我的简历里有哪些技能？", "给我推荐一些岗位"),
            "HR", List.of("我收到了多少投递？", "接下来的面试安排", "我的招聘看板", "有哪些在招的 Java 岗位？"),
            "ADMIN", List.of("平台有多少用户？", "平台有多少在招岗位？"));

    private final AssistantConversationMapper conversationMapper;
    private final AssistantMessageMapper messageMapper;
    private final AssistantTools tools;
    private final AgentFeignClient agentFeignClient;
    private final StringRedisTemplate redisTemplate;

    /** 会话列表：最近的在前，最多 20 个。点过“新对话”但一句话都没说的不在里面 */
    public List<Map<String, Object>> conversations() {
        return conversationMapper.selectList(new LambdaQueryWrapper<AssistantConversation>()
                        .eq(AssistantConversation::getUserId, UserContext.userId())
                        .gt(AssistantConversation::getMessageCount, 0)
                        .orderByDesc(AssistantConversation::getUpdatedAt)
                        .last("LIMIT " + RECENT_CONVERSATIONS))
                .stream().map(AssistantService::conversationView).toList();
    }

    /** 打开助手：接着最近的一个对话；一个都没有时是空的 */
    public Map<String, Object> open() {
        AssistantConversation latest = latestConversation();
        return latest == null ? empty() : messages(latest.getId());
    }

    /**
     * 新对话：给一个还没说过话的对话。页面发出第一句话之前就要知道对话编号（边生成边显示要按编号取），
     * 所以这里就落库；之前点过“新对话”却一句话没发的，直接沿用它，一个人名下最多留一个空对话
     */
    public Map<String, Object> create() {
        AssistantConversation empty = emptyConversation();
        return messages((empty == null ? insertConversation(UserContext.userId()) : empty).getId());
    }

    /** 某个对话的全部消息 */
    public Map<String, Object> messages(Long conversationId) {
        AssistantConversation conversation = owned(conversationId);
        List<Map<String, Object>> messages = messageMapper.selectList(new LambdaQueryWrapper<AssistantMessage>()
                        .eq(AssistantMessage::getConversationId, conversationId)
                        .orderByAsc(AssistantMessage::getId))
                .stream().map(this::messageView).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("conversation", conversationView(conversation));
        result.put("messages", messages);
        result.put("suggestions", suggestions());
        return result;
    }

    /**
     * 发一句话并等回答。conversationId 为空表示开一个新对话。
     * 返回 {conversation, message}，message 是助手这一句
     */
    public Map<String, Object> send(Long conversationId, String content) {
        String question = content == null ? "" : content.trim();
        if (question.isEmpty()) {
            throw new BusinessException(400, "请输入问题");
        }
        if (question.length() > QUESTION_CHARS) {
            throw new BusinessException(400, "问题不能超过 " + QUESTION_CHARS + " 字");
        }
        Long userId = UserContext.userId();
        String role = UserContext.role();
        AssistantConversation conversation;
        if (conversationId == null) {
            // 没给对话编号：有现成的空对话就用它，没有才建一个
            conversation = emptyConversation();
            if (conversation == null) {
                conversation = insertConversation(userId);
            }
        } else {
            conversation = owned(conversationId);
        }
        if (!acquireLock(conversation.getId())) {
            throw new BusinessException(429, "上一句还在回答，请稍候再发");
        }
        try {
            // 用户的话先存下来：回答没等来，问的话也不会丢
            AssistantMessage asked = append(conversation.getId(), AssistantMessage.ROLE_USER, question, null, null);
            List<Map<String, Object>> history = history(conversation.getId(), asked.getId());
            Route route = chooseTool(question, role, history, conversation.getId());
            String tool = route.tool();
            String toolLabel = null;
            String data = null;
            if (!NO_TOOL.equals(tool) && tools.supports(role, tool)) {
                toolLabel = tools.labelOf(tool);
                data = tools.run(role, userId, tool, route.args());
            } else {
                tool = null;
            }
            Map<String, Object> answer = answer(question, role, history, toolLabel, data, conversation.getId());
            String message = str(answer.get("message")).trim();
            if (message.isEmpty()) {
                message = EMPTY_ANSWER;
            }
            // 这句话是大模型说的还是规则说的、用的哪个模型、为什么退回了规则，一并记在消息上，页面上照实标出来
            String source = AiSource.isValid(str(answer.get("source"))) ? str(answer.get("source")) : AiSource.RULE;
            AssistantMessage reply = append(conversation.getId(), AssistantMessage.ROLE_ASSISTANT, message, tool, source,
                    AiSource.MODEL.equals(source) ? AiResults.text(answer, "model") : null,
                    AiSource.RULE.equals(source) ? AiResults.text(answer, "fallbackReason") : null);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("conversation", conversationView(touch(conversation, question)));
            result.put("message", messageView(reply));
            return result;
        } finally {
            releaseLock(conversation.getId());
        }
    }

    /** 模型选的查询和它填的参数 */
    private record Route(String tool, Map<String, Object> args) {
    }

    /** 第一步：让模型选查询。智能服务没在运行时当作不查数据，直接进入回答 */
    private Route chooseTool(String question, String role, List<Map<String, Object>> history, Long conversationId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("role", role);
        body.put("history", history);
        body.put("tools", tools.specsFor(role));
        body.put("refId", conversationId);
        try {
            Result<Map<String, Object>> result = agentFeignClient.assistantRoute(body);
            if (result == null || result.getCode() != 200 || result.getData() == null) {
                return new Route(NO_TOOL, Map.of());
            }
            Map<String, Object> data = result.getData();
            Map<String, Object> args = new LinkedHashMap<>();
            if (data.get("args") instanceof Map<?, ?> raw) {
                raw.forEach((key, value) -> args.put(String.valueOf(key), value));
            }
            String tool = str(data.get("tool"));
            return new Route(tool.isEmpty() ? NO_TOOL : tool, args);
        } catch (RuntimeException e) {
            log.warn("智能助手没能判断要不要查数据，改为直接回答: {}", e.getMessage());
            return new Route(NO_TOOL, Map.of());
        }
    }

    /** 这一句回答已经说出来的部分。页面在等回答的这段时间里每隔一小会儿来取一次，边生成边显示 */
    public Map<String, Object> streaming(Long conversationId) {
        owned(conversationId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("phase", "none");
        result.put("partial", "");
        try {
            Result<Map<String, Object>> turn = agentFeignClient.assistantStreamPartial(conversationId);
            if (turn != null && turn.getCode() == 200 && turn.getData() != null
                    && turn.getData().get("phase") instanceof String phase
                    && turn.getData().get("partial") instanceof String partial) {
                result.put("phase", phase);
                result.put("partial", partial);
            }
        } catch (RuntimeException e) {
            // 取不到就当没有：不影响正常的等待
            log.debug("读取智能助手正在生成的回答失败: {}", e.getMessage());
        }
        return result;
    }

    /** 第二步：让模型组织回答。智能服务没在运行时给一句能照着做的话，也存进对话 */
    private Map<String, Object> answer(String question, String role, List<Map<String, Object>> history,
                                       String toolLabel, String data, Long conversationId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("role", role);
        body.put("history", history);
        body.put("toolLabel", toolLabel);
        body.put("data", data);
        body.put("refId", conversationId);
        try {
            Result<Map<String, Object>> result = agentFeignClient.assistantAnswer(body);
            if (result != null && result.getCode() == 200 && result.getData() != null) {
                return result.getData();
            }
        } catch (RuntimeException e) {
            log.warn("智能助手没有给出回答: {}", e.getMessage());
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("message", NO_ANSWER);
        fallback.put("source", AiSource.RULE);
        return fallback;
    }

    /** 当前这句问话之前的几句，按时间顺序 */
    private List<Map<String, Object>> history(Long conversationId, Long beforeMessageId) {
        List<AssistantMessage> recent = messageMapper.selectList(new LambdaQueryWrapper<AssistantMessage>()
                .eq(AssistantMessage::getConversationId, conversationId)
                .lt(AssistantMessage::getId, beforeMessageId)
                .orderByDesc(AssistantMessage::getId)
                .last("LIMIT " + HISTORY_MESSAGES));
        List<Map<String, Object>> history = new ArrayList<>();
        for (int i = recent.size() - 1; i >= 0; i--) {
            AssistantMessage message = recent.get(i);
            String content = message.getContent() == null ? "" : message.getContent();
            Map<String, Object> turn = new LinkedHashMap<>();
            turn.put("role", message.getRole());
            turn.put("content", content.length() <= HISTORY_CHARS ? content : content.substring(0, HISTORY_CHARS));
            history.add(turn);
        }
        return history;
    }

    /** 当前用户最近的一个对话，没有就为空 */
    private AssistantConversation latestConversation() {
        return conversationMapper.selectOne(new LambdaQueryWrapper<AssistantConversation>()
                .eq(AssistantConversation::getUserId, UserContext.userId())
                .orderByDesc(AssistantConversation::getUpdatedAt)
                .last("LIMIT 1"));
    }

    /** 当前用户还没说过话的那个对话（点过“新对话”没发消息），没有就为空 */
    private AssistantConversation emptyConversation() {
        return conversationMapper.selectOne(new LambdaQueryWrapper<AssistantConversation>()
                .eq(AssistantConversation::getUserId, UserContext.userId())
                .eq(AssistantConversation::getMessageCount, 0)
                .orderByDesc(AssistantConversation::getId)
                .last("LIMIT 1"));
    }

    private AssistantConversation insertConversation(Long userId) {
        AssistantConversation conversation = new AssistantConversation();
        conversation.setUserId(userId);
        conversation.setTitle("");
        conversation.setMessageCount(0);
        conversationMapper.insert(conversation);
        return conversation;
    }

    private AssistantMessage append(Long conversationId, String role, String content, String tool, String source) {
        return append(conversationId, role, content, tool, source, null, null);
    }

    private AssistantMessage append(Long conversationId, String role, String content, String tool, String source,
                                    String model, String fallbackReason) {
        AssistantMessage message = new AssistantMessage();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setTool(tool);
        message.setSource(source);
        message.setModel(model);
        message.setFallbackReason(fallbackReason);
        messageMapper.insert(message);
        return message;
    }

    /** 一问一答存完后更新对话：第一句问话当标题，消息数加二 */
    private AssistantConversation touch(AssistantConversation conversation, String question) {
        if (conversation.getTitle() == null || conversation.getTitle().isEmpty()) {
            conversation.setTitle(question.length() <= TITLE_CHARS ? question : question.substring(0, TITLE_CHARS));
        }
        conversation.setMessageCount((conversation.getMessageCount() == null ? 0 : conversation.getMessageCount()) + 2);
        conversationMapper.updateById(conversation);
        return conversation;
    }

    /** 这个对话必须是当前用户自己的 */
    private AssistantConversation owned(Long conversationId) {
        AssistantConversation conversation = conversationId == null ? null : conversationMapper.selectById(conversationId);
        if (conversation == null) {
            throw new BusinessException(404, "对话不存在");
        }
        if (!conversation.getUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权查看该对话");
        }
        return conversation;
    }

    /**
     * 同一个对话一次只回答一句。锁在 Redis 里，回答完就释放；Redis 不可用时不挡用户，
     * 最坏的情况是连点两下重复回答一次
     */
    private boolean acquireLock(Long conversationId) {
        try {
            Boolean locked = redisTemplate.opsForValue()
                    .setIfAbsent(CacheKeys.assistantLock(conversationId), "1", CacheKeys.ASSISTANT_LOCK_TTL);
            return !Boolean.FALSE.equals(locked);
        } catch (RuntimeException e) {
            log.warn("Redis 不可用，智能助手的发送锁没有生效: {}", e.getMessage());
            return true;
        }
    }

    private void releaseLock(Long conversationId) {
        try {
            redisTemplate.delete(CacheKeys.assistantLock(conversationId));
        } catch (RuntimeException e) {
            log.debug("释放智能助手的发送锁失败（会自动过期）: {}", e.getMessage());
        }
    }

    private static Map<String, Object> empty() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("conversation", null);
        result.put("messages", List.of());
        result.put("suggestions", suggestions());
        return result;
    }

    /** 页面上可以一点就问的例句，按角色给 */
    private static List<String> suggestions() {
        return SUGGESTIONS.getOrDefault(UserContext.role(), SUGGESTIONS.get("SEEKER"));
    }

    private static Map<String, Object> conversationView(AssistantConversation conversation) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", conversation.getId());
        view.put("title", conversation.getTitle() == null ? "" : conversation.getTitle());
        view.put("messageCount", conversation.getMessageCount());
        view.put("createdAt", conversation.getCreatedAt());
        view.put("updatedAt", conversation.getUpdatedAt());
        return view;
    }

    private Map<String, Object> messageView(AssistantMessage message) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", message.getId());
        view.put("role", message.getRole());
        view.put("content", message.getContent());
        view.put("tool", message.getTool());
        view.put("toolLabel", message.getTool() == null ? null : tools.labelOf(message.getTool()));
        view.put("source", message.getSource());
        // 和其它 AI 结果的 aiMeta 长得一样，页面直接用同一套文案函数标出模型名或退回规则的原因
        if (message.getSource() != null) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("source", message.getSource());
            meta.put("model", message.getModel());
            meta.put("fallbackReason", message.getFallbackReason());
            view.put("aiMeta", meta);
        }
        view.put("createdAt", message.getCreatedAt());
        return view;
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
