package com.recruit.biz.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record InterviewChatSendRequest(
        @NotNull(message = "请指定投递记录") Long applicationId,
        @NotBlank(message = "请输入回答") @Size(max = 1000, message = "回答不能超过 1000 字") String content
) {
}
