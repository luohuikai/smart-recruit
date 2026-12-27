package com.recruit.agent.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 复核员给的每条建议都要能点回原文：引用属实的留下，引用在材料里找不到的丢掉
 */
class ReviewNotesTest {

    private static final String MATERIAL = ReviewNotes.normalize("问：Redis 的持久化方式有哪些？\n"
            + "答：RDB 快照和 AOF 日志，我们项目里 AOF 每 秒刷一次盘。\n"
            + "工作年限：应届生（2026 届毕业，尚无正式工作经历）\n"
            + "{\"dimensions\": {\"专业技能\": 75}, \"summary\": \"候选人具备扎实的 Java 后端开发基础\"}");

    private static Map<String, Object> issue(String type, String severity, String quote, String against) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("type", type);
        issue.put("severity", severity);
        issue.put("where", "第 1 题");
        issue.put("quote", quote);
        issue.put("against", against);
        issue.put("advice", "请 HR 核实");
        return issue;
    }

    @Test
    @SuppressWarnings("unchecked")
    void issuesWhoseQuotesExistAreKeptAndSortedBySeverity() {
        List<Map<String, Object>> raw = List.of(
                issue("resume_conflict", "low", "RDB 快照和 AOF 日志", "工作年限：应届生"),
                issue("answer_conflict", "HIGH", "我们项目里 AOF 每秒刷一次盘", "候选人具备扎实的 Java 后端开发基础"));

        Map<String, Object> tidy = ReviewNotes.tidy(raw, MATERIAL);

        List<Map<String, Object>> issues = (List<Map<String, Object>>) tidy.get("issues");
        assertEquals(2, issues.size());
        assertEquals("high", issues.get(0).get("severity"), "严重的排前面");
        assertEquals("answer_conflict", issues.get(0).get("type"));
        assertEquals(0, tidy.get("dropped"));
        assertEquals(List.of("type", "severity", "where", "quote", "against", "advice"),
                new ArrayList<>(issues.get(0).keySet()));
    }

    /** 引用是编的：记录里根本没有这句话，这条不能给 HR 看 */
    @Test
    @SuppressWarnings("unchecked")
    void aFabricatedQuoteIsDroppedEvenWhenTheOtherSideIsReal() {
        List<Map<String, Object>> raw = List.of(
                issue("quote_not_found", "high", "我上线过日活百万的系统", "RDB 快照和 AOF 日志"));

        Map<String, Object> tidy = ReviewNotes.tidy(raw, MATERIAL);

        assertEquals(List.of(), tidy.get("issues"));
        assertEquals(1, tidy.get("dropped"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void unknownTypesAndSeveritiesAreNormalizedAndTooManyIssuesAreCapped() {
        List<Map<String, Object>> raw = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            raw.add(issue("whatever", "HIGH", "RDB 快照和 AOF 日志", ""));
        }
        raw.add(issue("Resume_Conflict", "critical", "", "候选人具备扎实的 Java 后端开发基础"));

        Map<String, Object> tidy = ReviewNotes.tidy(raw, MATERIAL);

        List<Map<String, Object>> issues = (List<Map<String, Object>>) tidy.get("issues");
        assertEquals(8, issues.size());
        assertEquals(3, tidy.get("dropped"), "11 条都有出处，只留 8 条");
        assertEquals("other", issues.get(0).get("type"));
        assertEquals("high", issues.get(0).get("severity"));
    }

    /** 复核员常把真原文连起来说、或加标签：这些不算编造 */
    @Test
    void connectedAndLabeledQuotesCountAsGrounded() {
        String source = MATERIAL;
        assertTrue(ReviewNotes.grounded("RDB 快照和 AOF 日志……我们项目里 AOF 每秒刷一次盘", source), "省略号连起来");
        assertTrue(ReviewNotes.grounded("候选人简历：工作年限：应届生（2026 届毕业，尚无正式工作经历）", source), "前面带标签");
        assertTrue(ReviewNotes.grounded("评价 summary：候选人具备扎实的 Java 后端开发基础", source), "标签里带空格和英文");
        assertTrue(ReviewNotes.grounded("评价称“候选人具备扎实的 Java 后端开发基础”，与记录不符。", source), "引号里是原话");
        assertTrue(ReviewNotes.grounded("工作年限：应届生", source), "六个字的短引用按整段算");
        assertTrue(ReviewNotes.grounded("专业技能：75；总结：候选人具备扎实的 Java 后端开发基础", source), "分号连起来");

        assertFalse(ReviewNotes.grounded("RDB 快照和 AOF 日志……我们项目里从来没用过 Redis", source), "后半句是编的");
        assertFalse(ReviewNotes.grounded("评价称“候选人三年经验丰富”，与记录不符。", source), "引号里的话记录里没有");
        assertFalse(ReviewNotes.grounded("", source));
        assertFalse(ReviewNotes.grounded("   ", source));
    }

    @Test
    void longestCommonSubstringIsMeasuredOnNormalizedText() {
        assertEquals(3, ReviewNotes.longestCommon("abc123xyz", "zz123abczz"));
        assertEquals(0, ReviewNotes.longestCommon("", "abc"));
        assertEquals("工作年限8年", ReviewNotes.normalize("工作年限：8 年"));
    }
}
