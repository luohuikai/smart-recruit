package com.recruit.user.dto;

public record LoginResponse(
        String token,
        UserInfo user,
        Long companyId
) {
}
