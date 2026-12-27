package com.recruit.biz.dto;

import jakarta.validation.constraints.NotBlank;

public record StatusRequest(
        @NotBlank(message = "请指定状态") String status
) {
}
