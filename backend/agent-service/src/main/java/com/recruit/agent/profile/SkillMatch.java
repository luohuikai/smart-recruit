package com.recruit.agent.profile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 按技能集合算岗位与候选人的重合度：岗位的每个技能，候选人档案里有对应规范名的算命中。
 * 没有模型时的匹配分、推荐排序，以及推荐召回时候选池的排序，用的都是这一套
 */
public final class SkillMatch {

    public record Result(int score, List<String> matched, List<String> missing) {
    }

    private SkillMatch() {
    }

    public static Result of(ProfileNormalizer profiles, Map<String, Object> profile, Map<String, Object> job) {
        Set<String> candidateKeys = profiles.skillKeys(profile);
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        Set<String> counted = new HashSet<>();
        for (String skill : split(job.get("skills"))) {
            Set<String> keys = profiles.skillKeysOf(skill);
            // 不像技能名的写法不算进分母；一个写法对应两个技能时两个都算命中与否
            if (keys.isEmpty() || !counted.addAll(keys)) {
                continue;
            }
            (keys.stream().anyMatch(candidateKeys::contains) ? matched : missing).add(skill);
        }
        int total = matched.size() + missing.size();
        int score = total == 0 ? 70 : 50 + Math.round(45.0f * matched.size() / total);
        String city = text(job.get("city"));
        String candidateCity = text(profile.get("city"));
        if (!city.isEmpty() && !candidateCity.isEmpty() && (city.contains(candidateCity) || candidateCity.contains(city))) {
            score += 5;
        }
        return new Result(Math.max(30, Math.min(100, score)), matched, missing);
    }

    private static List<String> split(Object skills) {
        List<String> result = new ArrayList<>();
        String text = text(skills);
        if (text.isEmpty()) {
            return result;
        }
        for (String item : text.split("[,，、;；]")) {
            if (!item.trim().isEmpty()) {
                result.add(item.trim());
            }
        }
        return result;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
