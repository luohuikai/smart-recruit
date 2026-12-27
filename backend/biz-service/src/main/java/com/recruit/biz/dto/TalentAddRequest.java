package com.recruit.biz.dto;

import jakarta.validation.constraints.NotNull;

public record TalentAddRequest(
        @NotNull(message = "请指定候选人") Long seekerId,
        Long resumeId,
        String tags,
        String note
) {
}
