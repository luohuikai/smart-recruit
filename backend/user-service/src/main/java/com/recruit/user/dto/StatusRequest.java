package com.recruit.user.dto;

import jakarta.validation.constraints.NotNull;

public record StatusRequest(
        @NotNull(message = "请指定状态") Integer status
) {
}
