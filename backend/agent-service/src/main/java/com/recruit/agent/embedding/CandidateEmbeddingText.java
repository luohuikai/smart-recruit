package com.recruit.agent.embedding;

import java.util.List;
import java.util.Map;

/**
 * 候选人向量化的输入文本：和岗位文本（{@link JobEmbeddingText}）用同样的写法，技能和经历职位是最主要的两类信息。
 *
 * <p>只收档案里和岗位相关的事实（字段白名单，见 ProfileNormalizer.forMatching），姓名、联系方式、简介不进来
 */
public final class CandidateEmbeddingText {

    private static final int SKILLS_MAX_ITEMS = 40;
    private static final int EXPERIENCE_MAX_ITEMS = 5;
    private static final int POSITION_MAX_CHARS = 30;

    private CandidateEmbeddingText() {
    }

    @SuppressWarnings("unchecked")
    public static String of(Map<String, Object> candidate) {
        StringBuilder text = new StringBuilder();
        Object skills = candidate.get("skills");
        if (skills instanceof List<?> list && !list.isEmpty()) {
            text.append("技能：").append(String.join("、", list.stream().limit(SKILLS_MAX_ITEMS).map(String::valueOf).toList()));
        }
        Object experience = candidate.get("workExperience");
        if (experience instanceof List<?> list) {
            for (Object item : list.stream().limit(EXPERIENCE_MAX_ITEMS).toList()) {
                if (item instanceof Map<?, ?> entry && entry.get("position") != null) {
                    String position = String.valueOf(entry.get("position")).trim();
                    if (position.isEmpty()) {
                        continue;
                    }
                    if (text.length() > 0) {
                        text.append('\n');
                    }
                    text.append("工作经历：").append(position, 0, Math.min(POSITION_MAX_CHARS, position.length()));
                }
            }
        }
        return text.toString();
    }
}
