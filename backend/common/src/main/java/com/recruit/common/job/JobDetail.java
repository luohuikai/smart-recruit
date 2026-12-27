package com.recruit.common.job;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 岗位的结构化介绍：职位亮点、关键词、“我们在找谁？”、关键职责。
 *
 * <p>岗位详情页原来只有 HR 填的“岗位职责”“任职要求”两段文字。现在拆成求职者一眼能看懂的几块：
 * HR 可以手填，也可以让大模型按岗位原文整理（agent-service）。两种来源都先在这里过同一套检查：
 * 去掉序号和标点、限制条数和长度、去重。
 *
 * <p>大模型生成的还要过 {@link #grounded}：逐条对照岗位原文，这一条里的词几乎没有一个能在原文里找到，
 * 说明是模型自己编的（最常见的是编福利待遇），就不采用。原文本身不是中文的（演示库里有英文写的岗位）
 * 不做这一步，因为模型是把原文翻译过来的，按词对不上。
 */
public final class JobDetail {

    public static final int MAX_HIGHLIGHTS = 5;
    public static final int MAX_KEYWORDS = 8;
    public static final int MAX_RESPONSIBILITIES = 5;

    /** 单条亮点、单条职责各自的长度上限（字符）；超出的截断，但不在英文单词中间切 */
    public static final int HIGHLIGHT_LENGTH = 30;
    /** 单个关键词的长度上限；超出的整条丢弃。英文的技术名称有的到二十多个字符，所以不能太短 */
    public static final int KEYWORD_LENGTH = 30;
    public static final int RESPONSIBILITY_LENGTH = 60;
    public static final int LOOKING_FOR_LENGTH = 300;

    // 筛完之后至少剩这么多条，才值得在页面上单独占一个板块
    private static final int MIN_HIGHLIGHTS = 2;
    private static final int MIN_KEYWORDS = 3;
    private static final int MIN_RESPONSIBILITIES = 2;
    // 贴合度门槛：这一条里的词有多大比例出现在岗位原文里
    private static final double GROUNDED_HIGHLIGHT = 0.5;
    private static final double GROUNDED_KEYWORD = 0.6;
    private static final double GROUNDED_RESPONSIBILITY = 0.5;
    private static final double GROUNDED_LOOKING_FOR = 0.35;

    /** 行首的序号或项目符号：“1.”“2、”“3)”“（4）”“-”“•” */
    private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-*•·▪–—]+|\\d{1,2}\\s*[.、)）]|[(（]\\d{1,2}[)）])\\s*");
    /** 结尾的句读 */
    private static final Pattern TRAILING = Pattern.compile("[\\s；;。，,、.．!！]+$");
    /** 英文或数字的词：saas、spring、boot、c++、html5 */
    private static final Pattern ASCII_TOKEN = Pattern.compile("[a-z0-9][a-z0-9+#._-]+");
    private static final char CJK_START = '\u4e00';
    private static final char CJK_END = '\u9fa5';

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    /** 四块内容；没有的是空列表或空字符串，页面上不显示 */
    public record Detail(List<String> highlights, List<String> keywords, String lookingFor, List<String> responsibilities) {

        public boolean isEmpty() {
            return highlights.isEmpty() && keywords.isEmpty() && lookingFor.isEmpty() && responsibilities.isEmpty();
        }

        public Map<String, Object> toMap() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("highlights", highlights);
            out.put("keywords", keywords);
            out.put("lookingFor", lookingFor);
            out.put("responsibilities", responsibilities);
            return out;
        }
    }

    public static final Detail EMPTY = new Detail(List.of(), List.of(), "", List.of());

    private JobDetail() {
    }

    /**
     * 整理 HR 填的或模型生成的内容。列表项可以传集合，也可以传字符串：按行分开的、JSON 数组、或者只有一项。
     * null 和认不出的写法按空处理，不抛异常
     */
    public static Detail normalize(Object highlights, Object keywords, Object lookingFor, Object responsibilities) {
        return new Detail(
                items(highlights, MAX_HIGHLIGHTS, HIGHLIGHT_LENGTH, false),
                items(keywords, MAX_KEYWORDS, KEYWORD_LENGTH, true),
                sentence(lookingFor, LOOKING_FOR_LENGTH),
                items(responsibilities, MAX_RESPONSIBILITIES, RESPONSIBILITY_LENGTH, false));
    }

    /**
     * 大模型生成的内容再对照岗位原文。source 是对照用的全文（名称、技能、职责、要求拼在一起），
     * 每一条里得有足够比例的词能在里面找到，找不到的丢掉；丢完不够一个板块的，整块留空。
     *
     * <p>正文（职责、要求）不是中文写的岗位不做这一步：演示库里有正文用英文写的岗位，模型把内容翻译成了中文，
     * 按词对不上是正常的。是不是中文只看正文——名称和技能里的英文技术名不算，否则技术词多的中文岗位会被误判
     */
    public static Detail grounded(Detail detail, String source, String prose) {
        if (detail.isEmpty() || !mostlyChinese(prose)) {
            return detail;
        }
        Set<String> sourceGrams = grams(source);
        List<String> highlights = keepGrounded(detail.highlights(), GROUNDED_HIGHLIGHT, sourceGrams);
        if (highlights.size() < MIN_HIGHLIGHTS) {
            highlights = List.of();
        }
        List<String> keywords = keepGrounded(detail.keywords(), GROUNDED_KEYWORD, sourceGrams);
        if (keywords.size() < MIN_KEYWORDS) {
            keywords = List.of();
        }
        List<String> responsibilities = keepGrounded(detail.responsibilities(), GROUNDED_RESPONSIBILITY, sourceGrams);
        if (responsibilities.size() < MIN_RESPONSIBILITIES) {
            responsibilities = List.of();
        }
        String lookingFor = ratio(detail.lookingFor(), sourceGrams) >= GROUNDED_LOOKING_FOR ? detail.lookingFor() : "";
        return new Detail(highlights, keywords, lookingFor, responsibilities);
    }

    /** 列表存库用：["a","b"]；空列表存 null */
    public static String toJson(List<String> items) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        try {
            return JSON.writeValueAsString(items);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 存库的 JSON 数组读回列表；不是合法的 JSON 数组或里面有不是字符串的项，按空列表处理 */
    public static List<String> listFromJson(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<String> out = new ArrayList<>();
            for (Object item : JSON.readValue(json, new TypeReference<List<Object>>() {
            })) {
                if (item instanceof String text && StringUtils.hasText(text)) {
                    out.add(text);
                }
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * 整理成列表。dropOverlong 为 true 时（关键词）超过长度上限的整条丢弃——截断的关键词没有意义
     * （“Natural Language Processing”被截成“Natural Language Pro”）；为 false 时截断
     */
    private static List<String> items(Object value, int max, int length, boolean dropOverlong) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : rawItems(value)) {
            String text = tidy(raw, true);
            if (text.isEmpty() || (dropOverlong && text.length() > length) || !seen.add(key(text))) {
                continue;
            }
            text = TRAILING.matcher(cut(text, length)).replaceFirst("");
            out.add(text);
            if (out.size() >= max) {
                break;
            }
        }
        return List.copyOf(out);
    }

    private static List<String> rawItems(Object value) {
        if (value instanceof Collection<?> list) {
            return list.stream().map(item -> item == null ? "" : String.valueOf(item)).toList();
        }
        if (!(value instanceof String text) || text.isBlank()) {
            return List.of();
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("[")) {
            try {
                return JSON.readValue(trimmed, STRING_LIST);
            } catch (Exception e) {
                // 不是合法的 JSON 数组：按一行一项处理
            }
        }
        return List.of(trimmed.split("\\r?\\n"));
    }

    private static String sentence(Object value, int length) {
        String raw;
        if (value instanceof Collection<?> list) {
            // 模型偶尔把一段话写成几句的数组
            raw = String.join("", list.stream().map(item -> item == null ? "" : String.valueOf(item)).toList());
        } else {
            raw = value instanceof String string ? string : "";
        }
        // 一段话保留结尾的句号，它不是列表项
        String text = cut(tidy(raw, false), length);
        return text.length() >= 10 ? text : "";
    }

    /** 去掉行首序号、把连续的空白（含换行）并成一个空格；列表项还要去掉结尾的句读 */
    private static String tidy(String raw, boolean stripTrailing) {
        String text = BULLET.matcher(raw).replaceFirst("").replaceAll("\\s+", " ").trim();
        if (stripTrailing) {
            text = TRAILING.matcher(text).replaceFirst("");
        }
        return text;
    }

    /**
     * 按长度截断，但不在英文单词或数字的中间切：切口落在单词里时退到这个单词之前，
     * 退得太少（不到上限的一半，比如整条就是一个长单词）就照常硬切。中文没有单词边界，照常在长度处切
     */
    static String cut(String text, int length) {
        if (text.length() <= length) {
            return text;
        }
        int end = length;
        if (isWordChar(text.charAt(end - 1)) && isWordChar(text.charAt(end))) {
            while (end > 0 && isWordChar(text.charAt(end - 1))) {
                end--;
            }
            if (end < length / 2) {
                end = length;
            }
        }
        return text.substring(0, end).trim();
    }

    private static boolean isWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    /** 去重用的键：忽略大小写和空白 */
    private static String key(String text) {
        return text.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private static List<String> keepGrounded(List<String> items, double threshold, Set<String> sourceGrams) {
        List<String> out = new ArrayList<>();
        for (String item : items) {
            if (ratio(item, sourceGrams) >= threshold) {
                out.add(item);
            }
        }
        return out;
    }

    /** text 里的词有多大比例出现在原文里：中文按相邻两个字算一个词，英文和数字按整词 */
    static double ratio(String text, Set<String> sourceGrams) {
        Set<String> mine = grams(text);
        if (mine.isEmpty()) {
            return 0;
        }
        int hit = 0;
        for (String gram : mine) {
            if (sourceGrams.contains(gram)) {
                hit++;
            }
        }
        return (double) hit / mine.size();
    }

    static Set<String> grams(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        Set<String> out = new HashSet<>();
        Matcher tokens = ASCII_TOKEN.matcher(lower);
        while (tokens.find()) {
            out.add(tokens.group());
        }
        int previous = -1;
        for (int i = 0; i < lower.length(); ) {
            int codePoint = lower.codePointAt(i);
            if (codePoint >= CJK_START && codePoint <= CJK_END) {
                if (previous >= 0) {
                    out.add(new String(Character.toChars(previous)) + new String(Character.toChars(codePoint)));
                }
                previous = codePoint;
            } else {
                previous = -1;
            }
            i += Character.charCount(codePoint);
        }
        return out;
    }

    /** 这段正文是不是以中文为主：汉字不少于英文字母 */
    static boolean mostlyChinese(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        int cjk = 0;
        int letters = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= CJK_START && c <= CJK_END) {
                cjk++;
            } else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                letters++;
            }
        }
        return cjk >= letters;
    }
}
