package com.recruit.agent.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 面试复核结果进出页面之前的把关。
 *
 * <p>复核员（大模型）给出的每条建议都要附原文引用。实验里它引用的 124 处原文全部属实，但大模型并不保证每次都这样，
 * 所以这里逐条核对：引用的原文在材料里找不到的问题直接丢掉，HR 看到的每一条都能点回原文。
 * 核对按较宽的口径算，因为复核员常把几段真原文用省略号连起来、或在前面加“评价 evidence index 1:”这样的标签。
 */
final class ReviewNotes {

    /** 问题的类型；复核员给出不认识的类型时归到 other（页面上照常显示，只是不参与筛选） */
    static final Set<String> TYPES = Set.of("evaluation_mismatch", "score_inconsistent", "quote_not_found",
            "resume_conflict", "answer_conflict", "other");
    private static final Set<String> SEVERITIES = Set.of("high", "medium", "low");
    /** 最多给 HR 看几条：再多就成了噪音 */
    private static final int MAX_ISSUES = 8;
    private static final int MAX_TEXT = 400;
    /** 引用和材料的最长公共子串至少这么长才算有出处 */
    private static final int MIN_RUN = 8;
    private static final Pattern CONNECTORS = Pattern.compile("……|…|\\.\\.\\.|；| / |\\n");
    private static final Pattern QUOTED = Pattern.compile("[“\"]([^”\"]{6,})[”\"]");
    private static final Pattern NON_TEXT = Pattern.compile("[\\s\\p{P}\\p{S}]");

    private ReviewNotes() {
    }

    /** 一条建议：原文引用和与之矛盾的另一处，至少要有一边能在材料里找到出处 */
    record Issue(String type, String severity, String where, String quote, String against, String advice) {

        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("type", type);
            map.put("severity", severity);
            map.put("where", where);
            map.put("quote", quote);
            map.put("against", against);
            map.put("advice", advice);
            return map;
        }
    }

    /**
     * 把复核员的原始输出整理成给页面的：字段归一、按严重程度排序、丢掉引用没有出处的。
     * 返回 {issues: [...], dropped: 丢掉了几条}
     */
    static Map<String, Object> tidy(List<Map<String, Object>> raw, String material) {
        String source = normalize(material);
        List<Issue> kept = new ArrayList<>();
        int dropped = 0;
        for (Map<String, Object> item : raw == null ? List.<Map<String, Object>>of() : raw) {
            Issue issue = normalize(item);
            boolean quoteFound = grounded(issue.quote(), source);
            boolean againstFound = grounded(issue.against(), source);
            // 写了引用却找不到出处，这条就不能给 HR 看；两边都没写引用的也不要
            if ((!issue.quote().isEmpty() && !quoteFound) || (!issue.against().isEmpty() && !againstFound)
                    || (issue.quote().isEmpty() && issue.against().isEmpty())) {
                dropped++;
                continue;
            }
            kept.add(issue);
        }
        kept.sort((a, b) -> rank(a.severity()) - rank(b.severity()));
        List<Map<String, Object>> issues = new ArrayList<>();
        for (Issue issue : kept.subList(0, Math.min(kept.size(), MAX_ISSUES))) {
            issues.add(issue.toMap());
        }
        dropped += Math.max(0, kept.size() - MAX_ISSUES);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("issues", issues);
        result.put("dropped", dropped);
        return result;
    }

    private static Issue normalize(Map<String, Object> item) {
        if (item == null) {
            return new Issue("other", "medium", "", "", "", "");
        }
        String type = text(item.get("type")).toLowerCase(Locale.ROOT);
        String severity = text(item.get("severity")).toLowerCase(Locale.ROOT);
        return new Issue(TYPES.contains(type) ? type : "other", SEVERITIES.contains(severity) ? severity : "medium",
                clip(text(item.get("where")), 60), clip(text(item.get("quote")), MAX_TEXT),
                clip(text(item.get("against")), MAX_TEXT), clip(text(item.get("advice")), MAX_TEXT));
    }

    private static int rank(String severity) {
        return switch (severity) {
            case "high" -> 0;
            case "medium" -> 1;
            default -> 2;
        };
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    /** 引用的原文在材料里有没有出处；source 是已经去过空白和标点的材料 */
    static boolean grounded(String quote, String source) {
        if (quote == null || quote.isBlank()) {
            return false;
        }
        for (String fragment : CONNECTORS.split(quote)) {
            String needle = normalize(fragment);
            if (needle.length() < 6) {
                continue;
            }
            Matcher matcher = QUOTED.matcher(fragment);
            List<String> spans = new ArrayList<>();
            while (matcher.find()) {
                spans.add(matcher.group(1));
            }
            // 一段话里用引号包着几处原话、其余是复核员自己的说明：引号里的每一处都要原样找得到
            if (!spans.isEmpty()) {
                if (spans.stream().allMatch(span -> source.contains(normalize(span)))) {
                    continue;
                }
                return false;
            }
            int colon = fragment.indexOf('：') >= 0 ? fragment.indexOf('：') : fragment.indexOf(':');
            String unlabeled = colon >= 0 ? normalize(fragment.substring(colon + 1)) : "";
            if (!covered(needle, source) && !(unlabeled.length() >= 6 && covered(unlabeled, source))) {
                return false;
            }
        }
        return true;
    }

    /** 整段都在材料里，或者有足够长的一大片在（短引用按整段算） */
    private static boolean covered(String needle, String source) {
        int common = longestCommon(needle, source);
        return common == needle.length() || common >= Math.max(MIN_RUN, needle.length() * 0.8);
    }

    static String normalize(String text) {
        return text == null ? "" : NON_TEXT.matcher(text).replaceAll("");
    }

    /** 两个字符串最长公共子串的长度 */
    static int longestCommon(String a, String b) {
        int m = a.length();
        int n = b.length();
        if (m == 0 || n == 0) {
            return 0;
        }
        int[] previous = new int[n + 1];
        int best = 0;
        for (int i = 1; i <= m; i++) {
            int[] current = new int[n + 1];
            char ai = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                if (ai == b.charAt(j - 1)) {
                    current[j] = previous[j - 1] + 1;
                    if (current[j] > best) {
                        best = current[j];
                    }
                }
            }
            previous = current;
        }
        return best;
    }
}
