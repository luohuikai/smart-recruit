package com.recruit.agent.service;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.recruit.common.ai.AiSource;

/**
 * AI 结果的来源标记，随每个结果一起返回（键名见 {@link AiCallRecorder#META_KEY}）。
 * 前端据此区分显示：没有配置大模型 Key 时，页面上显示的是“本地规则”，而不是一律打着 AI 的标签。
 *
 * @param source          MODEL = 大模型，RULE = 本地规则
 * @param model           模型名；规则结果为空
 * @param latencyMs       耗时（毫秒）
 * @param promptTokens    提示词 token 数；服务商没有返回时为空
 * @param completionTokens 回复 token 数
 * @param fallbackReason  降级为规则的原因，见 {@link AiCallLog} 的 REASON_*：未配置 Key、限流、超时、返回的格式不对、其它失败
 * @param callId          调用日志的 ID
 */
public record AiMeta(String source, String model, int latencyMs, Integer promptTokens, Integer completionTokens,
                     String fallbackReason, Long callId) {

    @JsonIgnore
    public boolean fromModel() {
        return AiSource.MODEL.equals(source);
    }
}
