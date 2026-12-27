package com.recruit.biz.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

public record InterviewRequest(
        @NotNull(message = "请选择投递记录") Long applicationId,
        @NotNull(message = "请选择面试时间") LocalDateTime interviewTime,
        String type,
        String location,
        String remark
) {
}
