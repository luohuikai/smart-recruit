package com.recruit.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterHrRequest(
        @NotBlank(message = "请输入用户名") @Size(min = 3, max = 20, message = "用户名长度需为3-20位") String username,
        @NotBlank(message = "请输入密码") @Size(min = 6, max = 20, message = "密码长度需为6-20位") String password,
        String nickname,
        String phone,
        String email,
        @NotBlank(message = "请输入企业名称") String companyName
) {
}
