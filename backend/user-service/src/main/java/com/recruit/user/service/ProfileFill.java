package com.recruit.user.service;

import com.recruit.user.entity.SeekerProfile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 用简历解析出来的信息补全求职者档案。
 *
 * 解析结果是一份字段不固定的 JSON（见 agent-service 的简历解析提示词），档案是固定的几列。这里只做两件事：
 * 按键对号入座，把学历、工作年限这些写法不一的值归一成档案里的写法。只填档案里空着的项，本人填过的不覆盖。
 * 纯计算，不碰数据库，方便单独测试。
 */
public final class ProfileFill {

    /** 档案里各项最多放多少字：自我介绍是从简历摘要来的，可能很长 */
    private static final int INTRO_CHARS = 300;
    private static final int SKILL_MAX = 15;
    private static final Pattern PHONE = Pattern.compile("^1\\d{10}$");
    private static final Pattern EMAIL = Pattern.compile("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$");

    private ProfileFill() {
    }

    /** 把解析结果里档案还空着的项填上，返回填了哪几项（中文名称，给页面提示用） */
    public static List<String> fill(SeekerProfile profile, Map<String, Object> parsed) {
        List<String> filled = new ArrayList<>();
        if (parsed == null || parsed.isEmpty()) {
            return filled;
        }
        if (blank(profile.getRealName())) {
            String name = text(parsed.get("name"));
            if (!name.isEmpty()) {
                profile.setRealName(name);
                filled.add("姓名");
            }
        }
        if (blank(profile.getCity())) {
            String city = text(parsed.get("city"));
            if (!city.isEmpty()) {
                profile.setCity(city);
                filled.add("城市");
            }
        }
        if (blank(profile.getEducation())) {
            String education = education(parsed.get("education"));
            if (!education.isEmpty()) {
                profile.setEducation(education);
                filled.add("学历");
            }
        }
        if (blank(profile.getSchool())) {
            String school = text(parsed.get("school"));
            if (!school.isEmpty()) {
                profile.setSchool(school);
                filled.add("学校");
            }
        }
        if (blank(profile.getMajor())) {
            String major = text(parsed.get("major"));
            if (!major.isEmpty()) {
                profile.setMajor(major);
                filled.add("专业");
            }
        }
        if (profile.getWorkYears() == null || profile.getWorkYears() == 0) {
            Integer years = years(parsed.get("workYears"));
            if (years != null && years > 0) {
                profile.setWorkYears(years);
                filled.add("工作年限");
            }
        }
        if (blank(profile.getSkills())) {
            List<String> skills = skills(parsed.get("skills"));
            if (!skills.isEmpty()) {
                profile.setSkills(String.join(", ", skills));
                filled.add("技能");
            }
        }
        if (blank(profile.getSelfIntro())) {
            String summary = text(parsed.get("summary"));
            if (!summary.isEmpty()) {
                profile.setSelfIntro(summary.length() <= INTRO_CHARS ? summary : summary.substring(0, INTRO_CHARS));
                filled.add("自我介绍");
            }
        }
        return filled;
    }

    /** 简历里的手机号：去掉空格和横线以后是 11 位大陆手机号才算数，否则返回 null */
    public static String phone(Map<String, Object> parsed) {
        if (parsed == null) {
            return null;
        }
        String digits = text(parsed.get("phone")).replaceAll("[\\s-]", "");
        return PHONE.matcher(digits).matches() ? digits : null;
    }

    /** 简历里的邮箱：格式不对的返回 null */
    public static String email(Map<String, Object> parsed) {
        if (parsed == null) {
            return null;
        }
        String email = text(parsed.get("email"));
        return !email.isEmpty() && EMAIL.matcher(email).matches() ? email : null;
    }

    /** 学历归一成档案里的写法：本科 / 硕士 / 博士 / 大专；认不出来的原样保留（截短），空串表示没有 */
    static String education(Object value) {
        String raw = text(value);
        if (raw.isEmpty()) {
            return "";
        }
        if (raw.contains("博士")) {
            return "博士";
        }
        if (raw.contains("硕士") || raw.contains("研究生")) {
            return "硕士";
        }
        if (raw.contains("本科") || raw.contains("学士")) {
            return "本科";
        }
        if (raw.contains("大专") || raw.contains("专科") || raw.contains("高职")) {
            return "大专";
        }
        return raw.length() <= 10 ? raw : raw.substring(0, 10);
    }

    /** 工作年限：“3 年”“3-5年”“workYears: 3” 都取 3；应届、没有工作经历的是 0；认不出来返回 null */
    static Integer years(Object value) {
        if (value instanceof Number number) {
            return clamp(number.intValue());
        }
        String raw = text(value);
        Matcher matcher = Pattern.compile("\\d+").matcher(raw);
        if (!matcher.find()) {
            return null;
        }
        try {
            return clamp(Integer.parseInt(matcher.group()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer clamp(int years) {
        return years < 0 ? 0 : Math.min(years, 50);
    }

    /** 技能：解析结果是列表就用列表，是一段文字就按常见分隔符拆；去重、最多留 15 个 */
    static List<String> skills(Object value) {
        LinkedHashSet<String> skills = new LinkedHashSet<>();
        if (value instanceof List<?> list) {
            list.forEach(item -> add(skills, text(item)));
        } else {
            Arrays.stream(text(value).split("[,，、;；\\s]+")).forEach(item -> add(skills, item));
        }
        return skills.stream().limit(SKILL_MAX).toList();
    }

    private static void add(LinkedHashSet<String> skills, String item) {
        String skill = item.trim();
        if (!skill.isEmpty()) {
            skills.add(skill);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
