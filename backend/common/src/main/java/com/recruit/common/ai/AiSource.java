package com.recruit.common.ai;

/**
 * AI 结果的来源。agent-service 产出结果、biz-service 存档、前端据此区分显示，三处共用这两个取值。
 * 没有配置大模型 Key 时得到的是本地规则结果，必须让使用者看得出来，而不是一律标成 AI。
 */
public final class AiSource {

    /** 大模型 */
    public static final String MODEL = "MODEL";

    /** 本地规则：未配置 Key 或大模型调用失败时的降级结果 */
    public static final String RULE = "RULE";

    private AiSource() {
    }

    public static boolean isValid(String source) {
        return MODEL.equals(source) || RULE.equals(source);
    }
}
