package com.recruit.agent.profile;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 候选人档案的归一化。大模型和本地规则解析出来的结果都从这里过一遍再存库、再给下游用。
 *
 * 为什么要它：下游（匹配、推荐、出题、面试官）原先拿到的是简历原文，原文既长又不稳定，
 * 还能夹带指令。现在下游只认这份档案，它有几个性质：
 * - 确定性：同样的解析结果一定得到同样的档案。技能换成规范名并排序，学历归到四个等级，年限是整数，
 *   简介由规则拼出来而不是让模型自由发挥；
 * - 只有事实：学历、院校、专业、年限、城市、技能、经历的公司 / 职位 / 时间段，没有自由文本；
 * - 可以放心传给大模型：{@link #forMatching} 会去掉姓名、手机、邮箱，各字段都做过形状检查。
 */
@Component
public class ProfileNormalizer {

    private static final int MAX_EXPERIENCES = 8;
    private static final int SUMMARY_SKILLS = 12;
    private static final int MAX_WORK_YEARS = 50;
    private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}|\\d{3,4}-?\\d{7,8}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final Pattern LIST_SEPARATORS = Pattern.compile("[,，、;；|]");

    private final SkillDictionary dictionary;

    public ProfileNormalizer(SkillDictionary dictionary) {
        this.dictionary = dictionary;
    }

    /** 解析结果归一后存库。字段顺序固定；重复调用得到同样的结果 */
    public Map<String, Object> normalizeResume(Map<String, Object> raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", shortText(raw == null ? null : raw.get("name"), 20));
        result.put("phone", matching(raw == null ? null : raw.get("phone"), PHONE));
        result.put("email", matching(raw == null ? null : raw.get("email"), EMAIL));
        result.put("education", education(raw == null ? null : raw.get("education")));
        result.put("school", shortText(raw == null ? null : raw.get("school"), 30));
        result.put("major", shortText(raw == null ? null : raw.get("major"), 30));
        result.put("workYears", workYears(raw == null ? null : raw.get("workYears")));
        result.put("city", shortText(raw == null ? null : raw.get("city"), 20));
        result.put("skills", dictionary.canonicalize(asList(raw == null ? null : raw.get("skills"))));
        result.put("workExperience", experiences(raw == null ? null : raw.get("workExperience")));
        result.put("summary", summary(result));
        return result;
    }

    /**
     * 给匹配、推荐、出题、面试官用的档案：去掉姓名、手机、邮箱和简介，只留与岗位相关的事实。
     * 每次都重新归一，所以改造之前存下的简历（技能没有归一、经历里带描述）也能直接用
     */
    public Map<String, Object> forMatching(Map<String, Object> stored) {
        Map<String, Object> full = normalizeResume(stored);
        Map<String, Object> result = new LinkedHashMap<>();
        for (String field : List.of("education", "school", "major", "workYears", "city", "workExperience", "skills")) {
            result.put(field, full.get(field));
        }
        return result;
    }

    /** 档案里有没有可用信息 */
    public boolean isEmpty(Map<String, Object> profile) {
        Map<String, Object> normalized = normalizeResume(profile);
        return asList(normalized.get("skills")).isEmpty()
                && asList(normalized.get("workExperience")).isEmpty()
                && !StringUtils.hasText(String.valueOf(normalized.get("education")))
                && !StringUtils.hasText(String.valueOf(normalized.get("school")))
                && !StringUtils.hasText(String.valueOf(normalized.get("major")))
                && ((Integer) normalized.get("workYears")) == 0;
    }

    /** 档案技能的归一化键，匹配时用它求交集 */
    public Set<String> skillKeys(Map<String, Object> profile) {
        Set<String> keys = new LinkedHashSet<>();
        for (String skill : dictionary.canonicalize(asList(profile == null ? null : profile.get("skills")))) {
            keys.add(SkillDictionary.key(skill));
        }
        return keys;
    }

    /** 把岗位技能字段（逗号分隔的字符串或数组）归一，返回每个技能的归一化键 */
    public Set<String> skillKeysOf(Object skills) {
        Set<String> keys = new LinkedHashSet<>();
        for (String skill : dictionary.canonicalize(asList(skills))) {
            keys.add(SkillDictionary.key(skill));
        }
        return keys;
    }

    /** 规范名列表（去重排序） */
    public List<String> skills(Object skills) {
        return dictionary.canonicalize(asList(skills));
    }

    public SkillDictionary dictionary() {
        return dictionary;
    }

    /** 字符串按逗号等分隔符拆开；数组原样取出 */
    static List<Object> asList(Object value) {
        List<Object> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            result.addAll(list);
        } else if (value instanceof String s && StringUtils.hasText(s)) {
            for (String item : LIST_SEPARATORS.split(s)) {
                if (StringUtils.hasText(item)) {
                    result.add(item);
                }
            }
        }
        return result;
    }

    /** 短文本字段：去掉控制字符；像指令的整段丢弃；超长硬截 */
    static String shortText(Object value, int maxLength) {
        String text = SkillDictionary.clean(value);
        if (text.isEmpty() || SkillDictionary.looksLikeInstruction(text)) {
            return "";
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private static String matching(Object value, Pattern pattern) {
        String text = SkillDictionary.clean(value);
        if (text.isEmpty()) {
            return "";
        }
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group() : "";
    }

    /** 学历归到 博士 / 硕士 / 本科 / 大专，认不出返回空串 */
    public static String education(Object value) {
        String text = SkillDictionary.clean(value);
        if (text.isEmpty()) {
            return "";
        }
        String lower = text.toLowerCase();
        if (text.contains("博士") || lower.contains("phd") || lower.contains("doctor")) {
            return "博士";
        }
        if (text.contains("硕士") || text.contains("研究生") || lower.contains("master")) {
            return "硕士";
        }
        if (text.contains("本科") || text.contains("学士") || lower.contains("bachelor")) {
            return "本科";
        }
        if (text.contains("大专") || text.contains("专科") || text.contains("高职") || lower.contains("associate")) {
            return "大专";
        }
        return "";
    }

    /** 年限取第一个数字；"3年以上"、"3年" 都认；没有或认不出是 0 */
    public static int workYears(Object value) {
        int years = 0;
        if (value instanceof Number number) {
            years = (int) Math.floor(number.doubleValue());
        } else if (value != null) {
            Matcher matcher = NUMBER.matcher(String.valueOf(value));
            if (matcher.find()) {
                years = Integer.parseInt(matcher.group());
            }
        }
        return Math.max(0, Math.min(MAX_WORK_YEARS, years));
    }

    /** 经历只留 company / position / period 三个短字段；描述是自由文本，不保留 */
    static List<Map<String, Object>> experiences(Object value) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!(value instanceof List<?> list)) {
            return result;
        }
        for (Object item : list) {
            if (result.size() >= MAX_EXPERIENCES || !(item instanceof Map<?, ?> map)) {
                continue;
            }
            Map<String, Object> experience = new LinkedHashMap<>();
            experience.put("company", shortText(map.get("company"), 30));
            experience.put("position", shortText(map.get("position"), 30));
            experience.put("period", shortText(map.get("period"), 30));
            if (!experience.values().stream().allMatch(v -> String.valueOf(v).isEmpty())) {
                result.add(experience);
            }
        }
        return result;
    }

    /** 简介由规则拼：学历·院校；N年工作经验；最近任职；技能。不再让模型写，所以不会带入原文里的句子 */
    private static String summary(Map<String, Object> profile) {
        List<String> parts = new ArrayList<>();
        String education = String.valueOf(profile.get("education"));
        String school = String.valueOf(profile.get("school"));
        if (!education.isEmpty()) {
            parts.add(education + (school.isEmpty() ? "" : "·" + school));
        }
        int workYears = (Integer) profile.get("workYears");
        if (workYears > 0) {
            parts.add(workYears + "年工作经验");
        }
        for (Map<String, Object> experience : experiences(profile.get("workExperience"))) {
            String position = String.valueOf(experience.get("position"));
            if (!position.isEmpty()) {
                parts.add("最近任职：" + position);
                break;
            }
        }
        List<Object> skills = asList(profile.get("skills"));
        if (!skills.isEmpty()) {
            StringBuilder text = new StringBuilder("技能：");
            text.append(String.join("、", skills.subList(0, Math.min(SUMMARY_SKILLS, skills.size())).stream().map(String::valueOf).toList()));
            if (skills.size() > SUMMARY_SKILLS) {
                text.append(" 等 ").append(skills.size()).append(" 项");
            }
            parts.add(text.toString());
        }
        return parts.isEmpty() ? "简历已上传，信息待完善" : String.join("；", parts);
    }
}
