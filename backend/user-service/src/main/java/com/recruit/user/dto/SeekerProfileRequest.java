package com.recruit.user.dto;

/** 求职者档案的修改请求。phone / email 可以为空：为空表示不改，账号上原来的保留 */
public record SeekerProfileRequest(
        String realName,
        String gender,
        String city,
        String education,
        String school,
        String major,
        Integer workYears,
        String skills,
        String selfIntro,
        String phone,
        String email
) {
}
