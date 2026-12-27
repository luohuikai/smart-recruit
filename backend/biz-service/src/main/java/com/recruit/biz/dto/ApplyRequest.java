package com.recruit.biz.dto;

import jakarta.validation.constraints.NotNull;

public record ApplyRequest(
        @NotNull(message = "请选择投递岗位") Long jobId,
        @NotNull(message = "请选择投递简历") Long resumeId,
        String coverLetter
) {
}
