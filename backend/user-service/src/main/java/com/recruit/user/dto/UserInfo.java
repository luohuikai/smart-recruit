package com.recruit.user.dto;

public record UserInfo(
        Long id,
        String username,
        String nickname,
        String role,
        String avatar,
        String phone,
        String email
) {
}
