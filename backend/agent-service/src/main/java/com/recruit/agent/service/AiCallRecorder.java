package com.recruit.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.agent.client.AiPurpose;
import com.recruit.agent.client.ChatClient;
import com.recruit.agent.entity.AiCallLog;
import com.recruit.agent.mapper.AiCallLogMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * AI 能力的统一执行入口：先调大模型，未配置 Key 或调用失败时改用本地规则。
 *
 * 把这件事集中到一处，是为了让“降级”不再是悄悄发生的：
 * <ul>
 *   <li>每一次调用——不论结果来自大模型还是规则——都写一行 ai_call_log；</li>
 *   <li>每个结果都带上 aiMeta（来源、模型、耗时、token 用量），调用方和前端据此区分显示。</li>
 * </ul>
 * 日志只记规模与用量，不保存提示词和回复原文。
 */
@Slf4j
@Component
public class AiCallRecorder {

    /** 结果里存放来源标记的键 */
    public static final String META_KEY = "aiMeta";

    private final ChatClient chatClient;
    private final AiCallLogMapper callLogMapper;

    public AiCallRecorder(ChatClient chatClient, AiCallLogMapper callLogMapper) {
        this.chatClient = chatClient;
        this.callLogMapper = callLogMapper;
    }

    /** 大模型那一步的产出：业务结果加上这次调用的 token 用量 */
    public record Outcome(Map<String, Object> result, ChatClient.Usage usage) {
    }

    @FunctionalInterface
    public interface ModelCall {
        /** 结果不可用时直接抛异常，由本地规则兜底 */
        Outcome call() throws Exception;
    }

    /**
     * @param promptChars 提示词字符数，只用于日志
     * @param modelCall   大模型计算
     * @param ruleCall    本地规则计算；入参的合法性应在调用本方法之前校验，
     *                    这样“简历为空”这类错误不会被包装成一个规则结果
     */
    public Map<String, Object> execute(AiCall call, int promptChars, ModelCall modelCall,
                                       Supplier<Map<String, Object>> ruleCall) {
        if (!chatClient.enabled()) {
            long start = System.nanoTime();
            Map<String, Object> result = ruleCall.get();
            return withMeta(result, record(call, AiCallLog.SOURCE_RULE, null, elapsedMs(start), promptChars, null,
                    AiCallLog.REASON_NOT_CONFIGURED, true));
        }
        long start = System.nanoTime();
        try {
            Outcome outcome = modelCall.call();
            return withMeta(outcome.result(), record(call, AiCallLog.SOURCE_MODEL, chatClient.model(),
                    elapsedMs(start), promptChars, outcome.usage(), null, true));
        } catch (Exception e) {
            // 大模型是增强项：超时、限流、返回的不是合法 JSON 都不该让业务失败，改用规则并如实记录原因。
            // 原因分到限流 / 超时 / 格式不对，页面上好告诉用户是哪一种
            int latency = elapsedMs(start);
            String reason = AiCallLog.fallbackReasonOf(e);
            log.warn("{} 调用大模型失败（{}），降级为本地规则: {}", call.purpose(), reason, e.getMessage());
            try {
                Map<String, Object> result = ruleCall.get();
                return withMeta(result, record(call, AiCallLog.SOURCE_RULE, null, latency, promptChars, null, reason, true));
            } catch (RuntimeException ruleError) {
                record(call, AiCallLog.SOURCE_RULE, null, latency, promptChars, null, reason, false);
                throw ruleError;
            }
        }
    }

    /** 查调用日志时最多返回的条数：一份投递上的调用远到不了这么多 */
    private static final int MAX_TRACE_ROWS = 500;

    /** 一条业务记录：类型是 RESUME / APPLICATION / INTERVIEW 这些，和写日志时的 refType 一致 */
    public record Ref(String type, Long id) {
    }

    /**
     * 这些业务记录上的调用日志，按先后排列。用来在页面上还原“一份投递上哪些智能体处理过、
     * 每一步的来源、耗时和用量”。只读：不调用大模型，日志里本来也没有提示词和回复原文
     */
    public List<Map<String, Object>> callsOf(List<Ref> refs) {
        List<AiCallLog> rows = new ArrayList<>();
        for (Ref ref : refs) {
            if (ref.id() != null) {
                rows.addAll(callLogMapper.selectList(new LambdaQueryWrapper<AiCallLog>()
                        .eq(AiCallLog::getRefType, ref.type()).eq(AiCallLog::getRefId, ref.id())));
            }
        }
        return rows.stream().sorted(Comparator.comparing(AiCallLog::getId)).limit(MAX_TRACE_ROWS).map(AiCallRecorder::traceRow).toList();
    }

    private static Map<String, Object> traceRow(AiCallLog row) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("purpose", row.getPurpose());
        // 日志里可能留着已经去掉的用途，名字就按枚举名显示
        String label = row.getPurpose();
        try {
            label = AiPurpose.valueOf(label).label();
        } catch (IllegalArgumentException | NullPointerException ignored) {
            // 已下线的用途
        }
        out.put("name", label);
        out.put("source", row.getSource());
        out.put("model", row.getModel());
        out.put("latencyMs", row.getLatencyMs());
        out.put("promptTokens", row.getPromptTokens());
        out.put("completionTokens", row.getCompletionTokens());
        out.put("fallbackReason", row.getFallbackReason());
        out.put("at", row.getCreatedAt() == null ? null : row.getCreatedAt().format(TIMESTAMP));
        return out;
    }

    private Map<String, Object> withMeta(Map<String, Object> result, AiMeta meta) {
        result.put(META_KEY, meta);
        return result;
    }

    /** 写一行调用日志并返回来源标记。日志写不进去不影响业务结果 */
    private AiMeta record(AiCall call, String source, String model, int latencyMs, int promptChars,
                          ChatClient.Usage usage, String fallbackReason, boolean ok) {
        AiCallLog entry = new AiCallLog();
        entry.setUserId(call.userId());
        entry.setPurpose(call.purpose().name());
        entry.setRefType(call.refType());
        entry.setRefId(call.refId());
        entry.setSource(source);
        entry.setModel(model);
        entry.setPromptTokens(usage == null ? null : usage.promptTokens());
        entry.setCompletionTokens(usage == null ? null : usage.completionTokens());
        entry.setPromptChars(promptChars);
        entry.setLatencyMs(latencyMs);
        entry.setOk(ok);
        entry.setFallbackReason(fallbackReason);
        Long callId = null;
        try {
            callLogMapper.insert(entry);
            callId = entry.getId();
        } catch (Exception e) {
            log.warn("写 AI 调用日志失败: {}", e.getMessage());
        }
        return new AiMeta(source, model, latencyMs, entry.getPromptTokens(), entry.getCompletionTokens(),
                fallbackReason, callId);
    }

    private static final java.time.format.DateTimeFormatter TIMESTAMP =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static int elapsedMs(long startNanos) {
        return (int) Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
    }
}
