package com.recruit.agent.embedding;

/**
 * 岗位向量化的输入文本。
 *
 * <p>只拼岗位自身的内容（名称、技能、职责、要求），不拼职位类别：类别是 HR 发布岗位时选的方向，
 * 推荐召回已经先按它筛过一轮（见设计说明 4.9），向量只负责比较岗位自身的内容像不像。
 *
 * <p>每个字段有单独的长度上限：职责和要求通常最长，如果只限制总长度，要求长的岗位会把
 * "任职要求"整段截掉。名称和技能信息密度最高，不截断。
 */
public final class JobEmbeddingText {

    private static final int SKILLS_MAX_CHARS = 200;
    private static final int DESCRIPTION_MAX_CHARS = 400;
    private static final int REQUIREMENTS_MAX_CHARS = 400;

    private JobEmbeddingText() {
    }

    public static String of(String title, String skills, String description, String requirements) {
        StringBuilder text = new StringBuilder();
        append(text, "岗位名称：", title, Integer.MAX_VALUE);
        append(text, "技能要求：", skills, SKILLS_MAX_CHARS);
        append(text, "岗位职责：", description, DESCRIPTION_MAX_CHARS);
        append(text, "任职要求：", requirements, REQUIREMENTS_MAX_CHARS);
        return text.toString();
    }

    private static void append(StringBuilder text, String label, String value, int maxChars) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (text.length() > 0) {
            text.append('\n');
        }
        String trimmed = value.trim();
        text.append(label).append(trimmed.length() <= maxChars ? trimmed : trimmed.substring(0, maxChars));
    }
}
