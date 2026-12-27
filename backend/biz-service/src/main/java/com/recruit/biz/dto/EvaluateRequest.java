package com.recruit.biz.dto;

import jakarta.validation.constraints.NotNull;

/**
 * dialogue 可以为空：候选人在系统里做过 AI 文字面试时，评价直接取那份对话记录。
 * 两者都没有时由服务层报错
 */
public record EvaluateRequest(
        @NotNull(message = "请指定面试") Long interviewId,
        String dialogue
) {
}
