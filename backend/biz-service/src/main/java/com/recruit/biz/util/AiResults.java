package com.recruit.biz.util;

import com.recruit.common.ai.AiSource;

import java.util.Map;

/**
 * 读取 agent-service 返回的 AI 结果里的来源标记。
 * 结果的键 aiMeta 对应 agent-service 的 AiMeta：source 为 MODEL（大模型）或 RULE（本地规则）。
 */
public final class AiResults {

    public static final String META_KEY = "aiMeta";

    private AiResults() {
    }

    /** 结果来源：MODEL / RULE；没有标记或取值不认识时为 null（旧数据、老版本的 agent-service） */
    public static String source(Map<String, Object> result) {
        if (result == null || !(result.get(META_KEY) instanceof Map<?, ?> meta)
                || !(meta.get("source") instanceof String source) || !AiSource.isValid(source)) {
            return null;
        }
        return source;
    }

    /** aiMeta 里的一个文字字段（如 model、fallbackReason）；没有标记或这个字段为空时为 null */
    public static String text(Map<String, Object> result, String key) {
        if (result == null || !(result.get(META_KEY) instanceof Map<?, ?> meta) || meta.get(key) == null) {
            return null;
        }
        return String.valueOf(meta.get(key));
    }
}
