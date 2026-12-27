package com.recruit.common.category;

import com.recruit.common.exception.BusinessException;

import java.util.List;

/**
 * 公司性质。HR 在“企业信息”里选，求职者在岗位列表里按它筛。
 * 新建的公司可以不选（存空）；选了就必须是名单里的写法
 */
public final class CompanyNatures {

    /** 全部选项，顺序也是页面上的顺序 */
    public static final List<String> ALL = List.of("外资", "国企", "民营", "政府机关", "事业单位");

    private CompanyNatures() {
    }

    /** 规范写法；没填返回 null，不在名单里报 400 */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String nature = value.trim();
        if (!ALL.contains(nature)) {
            throw new BusinessException(400, "公司性质只能是：" + String.join("、", ALL));
        }
        return nature;
    }
}
