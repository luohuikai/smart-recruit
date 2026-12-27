package com.recruit.common.category;

import java.util.List;
import java.util.Map;

/**
 * 职位类别（方向）。HR 发布岗位时从这里选；已有岗位由 sql/job_category.sql 按岗位名称和技能归类。
 *
 * <p>推荐召回先按它筛岗位：只把和求职者技能方向对得上的岗位交给向量和模型，
 * 不用每次把全部在招岗位都发给大模型。
 */
public final class JobCategories {

    /** 全部类别，顺序也是前端下拉的顺序 */
    public static final List<String> ALL = List.of(
            "后端开发", "前端开发", "全栈开发", "移动端", "测试", "算法", "数据分析", "大数据", "运维/DevOps", "网络安全",
            "网络工程", "数据库/DBA", "嵌入式", "游戏开发", "区块链", "基础软件", "UI/UX设计", "产品经理", "技术支持", "技术管理");

    /** 技能词典按技能推断出的岗位方向 → 职位类别 */
    private static final Map<String, String> BY_ROLE = Map.ofEntries(
            Map.entry("后端开发工程师", "后端开发"),
            Map.entry("前端开发工程师", "前端开发"),
            Map.entry("移动端开发工程师", "移动端"),
            Map.entry("测试工程师", "测试"),
            Map.entry("算法工程师", "算法"),
            Map.entry("数据分析师", "数据分析"),
            Map.entry("大数据开发工程师", "大数据"),
            Map.entry("运维工程师", "运维/DevOps"),
            Map.entry("网络工程师", "网络工程"),
            Map.entry("网络安全工程师", "网络安全"),
            Map.entry("数据库开发工程师", "数据库/DBA"),
            Map.entry("嵌入式开发工程师", "嵌入式"),
            Map.entry("游戏开发工程师", "游戏开发"),
            Map.entry("区块链开发工程师", "区块链"),
            Map.entry("产品经理", "产品经理"),
            Map.entry("UX/UI 设计师", "UI/UX设计"));

    private JobCategories() {
    }

    /** 类别的规范写法；不在列表里的返回空串 */
    public static String normalize(String category) {
        if (category == null) {
            return "";
        }
        String text = category.trim();
        return ALL.contains(text) ? text : "";
    }

    /** 技能词典推断出的岗位方向对应的类别；对不上返回空串 */
    public static String ofRole(String role) {
        if (role == null) {
            return "";
        }
        return BY_ROLE.getOrDefault(role.trim(), "");
    }
}
