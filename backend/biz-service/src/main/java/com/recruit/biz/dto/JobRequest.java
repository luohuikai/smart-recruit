package com.recruit.biz.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * HR 发布 / 编辑岗位时提交的内容。title 到 requirements 是岗位本身；
 * highlights 到 detailSource 是岗位介绍，可以不填（由 HR 自己写，或点“AI 整理”后带上来）
 */
public record JobRequest(
        @NotBlank(message = "请输入岗位名称") String title,
        String category,
        String city,
        Integer salaryMin,
        Integer salaryMax,
        String jobType,
        String educationReq,
        String experienceReq,
        Integer headcount,
        String skills,
        String description,
        String requirements,
        List<String> highlights,
        List<String> keywords,
        String lookingFor,
        List<String> responsibilities,
        String status,
        String detailSource
) {
}
