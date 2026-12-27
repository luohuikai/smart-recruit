package com.recruit.common.category;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobCategoriesTest {

    @Test
    void categoriesAreNormalizedAndUnknownOnesAreRejected() {
        assertEquals(" 后端开发 ".trim(), JobCategories.normalize(" 后端开发 "));
        assertEquals("", JobCategories.normalize("后端"), "不在列表里的写法不算");
        assertEquals("", JobCategories.normalize(null));
        assertEquals("", JobCategories.normalize(""));
        assertEquals(20, JobCategories.ALL.stream().distinct().count(), "类别不重复");
    }

    @Test
    void dictionaryRolesMapOntoCategories() {
        List<String> roles = List.of("后端开发工程师", "前端开发工程师", "移动端开发工程师", "测试工程师", "算法工程师",
                "数据分析师", "大数据开发工程师", "运维工程师", "网络工程师", "网络安全工程师", "数据库开发工程师",
                "嵌入式开发工程师", "游戏开发工程师", "区块链开发工程师", "产品经理", "UX/UI 设计师");

        for (String role : roles) {
            assertTrue(JobCategories.ALL.contains(JobCategories.ofRole(role)), role + " 对应的类别不存在");
        }
        assertEquals("前端开发", JobCategories.ofRole(" 前端开发工程师 "));
        assertEquals("UI/UX设计", JobCategories.ofRole("UX/UI 设计师"));
        assertEquals("", JobCategories.ofRole("全栈开发工程师"), "词典里没有的方向");
        assertEquals("", JobCategories.ofRole(null));
    }
}
