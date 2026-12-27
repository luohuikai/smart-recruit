package com.recruit.biz.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.entity.SeekerProfile;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 取候选人档案，即简历解析出来的结果。biz-service 调用 agent-service 的匹配、推荐、出题时传的是它，
 * 不再传简历原文——原文只进解析环节（见 agent-service 的 ProfileNormalizer）。
 *
 * 这里只做字段白名单：匹配、推荐、出题用得到的字段才发出去，姓名、联系方式、简介和经历描述都留在 biz-service。
 * 技能写法的归一要用技能词典，词典在 agent-service，由它收到档案后统一做（所以改造前解析的旧档案也能正确匹配）。
 */
public final class CandidateProfiles {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 档案里的字段（工作经历单独处理） */
    private static final List<String> FIELDS = List.of("education", "school", "major", "workYears", "city", "skills");
    /** 一段工作经历里用得到的字段；描述是自由文本，不发 */
    private static final List<String> EXPERIENCE_FIELDS = List.of("company", "position", "period");

    private CandidateProfiles() {
    }

    /** 简历解析出来的档案；没有解析结果或不是合法 JSON 时返回 null */
    public static Map<String, Object> of(Resume resume) {
        return resume == null ? null : parse(resume.getParsedJson());
    }

    /** 把存库的 parsed_json 读成档案；为空或不是合法 JSON 时返回 null */
    public static Map<String, Object> parse(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        Map<String, Object> stored;
        try {
            stored = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return null;
        }
        Map<String, Object> profile = new LinkedHashMap<>();
        for (String field : FIELDS) {
            if (stored.get(field) != null) {
                profile.put(field, stored.get(field));
            }
        }
        profile.put("workExperience", experiences(stored.get("workExperience")));
        return profile;
    }

    private static List<Map<String, Object>> experiences(Object raw) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Map<String, Object> experience = new LinkedHashMap<>();
                    for (String field : EXPERIENCE_FIELDS) {
                        if (map.get(field) != null) {
                            experience.put(field, String.valueOf(map.get(field)));
                        }
                    }
                    result.add(experience);
                }
            }
        }
        return result;
    }

    /**
     * 没有简历时用求职者档案拼一份。只用结构化字段，不带自我介绍——那是自由文本，和简历原文一样不进下游
     */
    public static Map<String, Object> of(SeekerProfile profile) {
        if (profile == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("education", profile.getEducation());
        result.put("school", profile.getSchool());
        result.put("major", profile.getMajor());
        result.put("workYears", profile.getWorkYears());
        result.put("city", profile.getCity());
        result.put("skills", profile.getSkills());
        return result;
    }
}
