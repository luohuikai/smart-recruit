package com.recruit.biz.dto;

import jakarta.validation.constraints.NotNull;

public record QuestionGenerateRequest(
        @NotNull(message = "请指定投递记录") Long applicationId
) {
}
