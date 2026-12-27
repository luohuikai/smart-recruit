package com.recruit.biz.service;

import com.recruit.common.category.CompanyNatures;
import com.recruit.common.exception.BusinessException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 岗位列表的四个筛选条件：每个有哪些选项、页面上怎么写、传进来的值合不合法。
 * 选项表同时给筛选面板用（GET /biz/jobs/filters 按它返回选项和数量），页面不写死这些文字。
 *
 * <p>工作年限的三档是把库里各种写法归并后的结果：“在校生 / 应届生”是应届岗和实习、兼职岗，
 * “一年以上”是 1-3年、3-5年、5年以上，“无需经验”是不限。薪资按岗位的薪资下限（K）分四档。
 * SQL 里对应的条件和这里的归并要一致（JobMapper）。
 */
public final class JobFilters {

    /** value 是接口参数的取值，label 是页面上的文字，countKey 是计数查询里对应的列名 */
    public record Option(String value, String label, String countKey) {
    }

    public static final List<Option> EDUCATION = List.of(
            new Option("不限", "无学历要求", "eduAny"), new Option("大专", "大专", "eduCollege"),
            new Option("本科", "本科", "eduBachelor"), new Option("硕士", "硕士", "eduMaster"),
            new Option("博士", "博士", "eduDoctor"));

    public static final List<Option> EXPERIENCE = List.of(
            new Option("fresh", "在校生 / 应届生", "expFresh"), new Option("year1", "一年以上", "expYear1"),
            new Option("any", "无需经验", "expAny"));

    public static final List<Option> SALARY = List.of(
            new Option("lt10", "10K 以下", "salLt10"), new Option("10-20", "10–20K", "sal10to20"),
            new Option("20-30", "20–30K", "sal20to30"), new Option("gt30", "30K 以上", "salGt30"));

    public static final List<Option> NATURE = List.of(
            new Option("外资", "外资", "natForeign"), new Option("国企", "国企", "natState"),
            new Option("民营", "民营", "natPrivate"), new Option("政府机关", "政府机关", "natGov"),
            new Option("事业单位", "事业单位", "natPublic"));

    private JobFilters() {
    }

    /** 四个筛选参数：不合法的值直接报 400，空值当成没选 */
    public record Selection(String education, String experience, String salary, String nature) {

        public static Selection of(String education, String experience, String salary, String nature) {
            return new Selection(check("学历", education, EDUCATION), check("工作年限", experience, EXPERIENCE),
                    check("薪资", salary, SALARY), check("公司性质", nature, NATURE));
        }

        /** 选了几个条件 */
        public int count() {
            return (education != null ? 1 : 0) + (experience != null ? 1 : 0)
                    + (salary != null ? 1 : 0) + (nature != null ? 1 : 0);
        }
    }

    private static String check(String name, String value, List<Option> options) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        boolean known = options.stream().anyMatch(option -> option.value().equals(trimmed));
        if (!known) {
            throw new BusinessException(400, name + "筛选的值不认识：" + trimmed);
        }
        return trimmed;
    }

    /** 按取值查页面上的文字；找不到返回 null */
    public static String label(List<Option> options, String value) {
        return options.stream().filter(option -> option.value().equals(value)).map(Option::label).findFirst().orElse(null);
    }

    /** 四组选项和公司性质名单一致（两处都改才对得上） */
    static {
        List<String> natures = NATURE.stream().map(Option::value).toList();
        if (!natures.equals(CompanyNatures.ALL)) {
            throw new IllegalStateException("JobFilters.NATURE 和 CompanyNatures.ALL 不一致");
        }
    }

    /**
     * 筛选面板的数据：当前城市 / 类别下符合条件的岗位总数，和四组选项——每个选项后面跟着“再按它筛，还剩几个”。
     * 四组各自独立计数（互不影响），页面据此把数量为 0 的选项置灰
     */
    public static Map<String, Object> panel(Map<String, Object> counts) {
        Map<String, Object> panel = new LinkedHashMap<>();
        panel.put("total", number(counts, "total"));
        panel.put("education", withCounts(EDUCATION, counts));
        panel.put("experience", withCounts(EXPERIENCE, counts));
        panel.put("salary", withCounts(SALARY, counts));
        panel.put("nature", withCounts(NATURE, counts));
        return panel;
    }

    private static List<Map<String, Object>> withCounts(List<Option> options, Map<String, Object> counts) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Option option : options) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("value", option.value());
            item.put("label", option.label());
            item.put("count", number(counts, option.countKey()));
            items.add(item);
        }
        return items;
    }

    private static long number(Map<String, Object> counts, String key) {
        if (counts == null) {
            return 0;
        }
        Object value = counts.get(key);
        if (value == null) {
            value = counts.get(key.toUpperCase());
        }
        return value instanceof Number n ? n.longValue() : 0;
    }
}
