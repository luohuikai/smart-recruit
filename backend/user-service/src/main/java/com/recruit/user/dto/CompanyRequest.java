package com.recruit.user.dto;

import jakarta.validation.constraints.NotBlank;

/** company.nature 取值见 CompanyNatures；不选传空，传了不在名单里的值会被拒绝 */
public record CompanyRequest(
        @NotBlank(message = "请输入企业名称") String name,
        String industry,
        String scale,
        String nature,
        String city,
        String address,
        String website,
        String description
) {
}
