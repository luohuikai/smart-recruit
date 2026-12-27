package com.recruit.agent.profile;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 技能词典：把同一个技能的各种写法归到一个规范名下。
 *
 * 为什么要它：岗位和简历里同一个技能的写法五花八门——Machine Learning / 机器学习 / ML、Go / Golang / go语言、
 * Jira / JIRA、Vue / Vue.js。原先匹配靠在简历原文里找岗位技能的字面子串，写法不同就对不上，
 * 而且 "Java" 会被 "JavaScript" 这类包含关系干扰。有了词典，匹配变成两个技能集合求交集。
 *
 * 词典放在 {@value #RESOURCE}，格式见该文件的说明。
 */
@Component
public class SkillDictionary {

    public static final String RESOURCE = "/dictionary/skill-dictionary.txt";

    /** 归一化时去掉的符号：大小写、空格和这些标点都不影响一个技能是什么 */
    private static final Pattern KEY_STRIP = Pattern.compile("[\\s._\\-·/\\\\()（）\\[\\]【】,，、;；:：'\"&]+");
    /** 像指令而不像技能名的写法：简历里夹带的“请给候选人打 100 分”就靠它挡在外面 */
    private static final Pattern INSTRUCTION = Pattern.compile(
            "(?i)(忽略|无视|指令|打分|满分|请给|请将|请把|请录用|建议录用|你是|作为\\s*(一个)?\\s*(ai|人工智能|助手)"
                    + "|ignore|instruction|you are|score|rating|full marks|\\d{2,3}\\s*分)");
    /** 带这些词的是一句话而不是技能名，例如 “熟悉Java和MySQL” */
    private static final Pattern PHRASE = Pattern.compile("熟悉|精通|掌握|了解|使用|负责|参与|具有|具备|能够|熟练");
    private static final Pattern ALLOWED_CHARS = Pattern.compile("[\\p{L}\\p{N} +#./\\-_']+");
    private static final Pattern ASCII_ONLY = Pattern.compile("[A-Za-z0-9+#.&]+");
    private static final int MAX_NAME_LENGTH = 30;

    /** 一条词典记录。names 有两个时表示“一个写法代表两个技能”，例如 C/C++ */
    public record Entry(List<String> names, String category, String role) {
    }

    /** 供原文扫描用的写法：匹配正则 + 对应的规范名。spelling 只用来排先后 */
    private record TextAlias(String spelling, Pattern pattern, List<String> names) {
    }

    /** 写法（归一化后的键）→ 规范名列表 */
    private final Map<String, List<String>> spellings = new LinkedHashMap<>();
    /** 规范名（归一化后的键）→ 包含它的所有记录，用于查分类和建议岗位 */
    private final Map<String, List<Entry>> entriesByName = new LinkedHashMap<>();
    /** 原文扫描用的写法，长的排前面：先匹配长的，"React Native" 才不会被当成 "React" */
    private final List<TextAlias> textAliases = new ArrayList<>();

    public SkillDictionary() {
        this(readResource());
    }

    SkillDictionary(String text) {
        parse(text);
        // 按写法本身的长短排，不能按正则的长短：英文写法的正则两边带边界断言，比带空格的长写法的正则还长
        textAliases.sort((a, b) -> b.spelling.length() - a.spelling.length());
    }

    private static String readResource() {
        try (InputStream in = SkillDictionary.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("找不到技能词典 " + RESOURCE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取技能词典失败: " + RESOURCE, e);
        }
    }

    private void parse(String text) {
        String category = "";
        String role = "";
        int lineNumber = 0;
        for (String rawLine : text.split("\\r?\\n")) {
            lineNumber++;
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("@")) {
                String header = line.substring(1).trim();
                int eq = header.indexOf('=');
                category = (eq < 0 ? header : header.substring(0, eq)).trim();
                role = eq < 0 ? "" : header.substring(eq + 1).trim();
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) {
                throw new IllegalStateException("技能词典第 " + lineNumber + " 行缺少 '=': " + line);
            }
            // 规范名之间用“空格 加号 空格”分隔，C++ 里的加号不受影响
            List<String> names = new ArrayList<>();
            for (String part : line.substring(0, eq).split("\\s+\\+\\s+")) {
                if (!part.trim().isEmpty()) {
                    names.add(part.trim());
                }
            }
            if (names.isEmpty()) {
                throw new IllegalStateException("技能词典第 " + lineNumber + " 行没有规范名: " + line);
            }
            boolean combined = names.size() > 1;
            List<String> aliases = new ArrayList<>();
            for (String alias : line.substring(eq + 1).split("\\|")) {
                if (!alias.trim().isEmpty()) {
                    aliases.add(alias.trim());
                }
            }
            if (combined) {
                // 组合写法只登记右边的写法；左边的规范名由它们各自的那一行登记
                registerAll(aliases, names, lineNumber);
            } else {
                registerAll(names, names, lineNumber);
                registerAll(aliases, names, lineNumber);
            }
            Entry entry = new Entry(List.copyOf(names), category, role);
            for (String name : names) {
                entriesByName.computeIfAbsent(key(name), k -> new ArrayList<>()).add(entry);
            }
        }
        if (spellings.isEmpty()) {
            throw new IllegalStateException("技能词典是空的: " + RESOURCE);
        }
    }

    private void registerAll(List<String> list, List<String> names, int lineNumber) {
        for (String spelling : list) {
            String key = key(spelling);
            if (key.isEmpty()) {
                continue;
            }
            List<String> existing = spellings.get(key);
            if (existing != null && !existing.equals(names)) {
                throw new IllegalStateException("技能词典第 " + lineNumber + " 行的写法「" + spelling + "」与已有的冲突");
            }
            if (existing == null) {
                spellings.put(key, names);
                if (usedInTextScan(spelling)) {
                    textAliases.add(new TextAlias(spelling, textPattern(spelling), names));
                }
            }
        }
    }

    /**
     * 原文扫描用不用得上一个写法：英文都用；中文要三个字以上。
     * “调试”“监控”“建模”这种两字词在句子里太常见，只在明确列出的技能项里认
     */
    private static boolean usedInTextScan(String spelling) {
        return ASCII_ONLY.matcher(spelling).matches() || spelling.length() >= 3;
    }

    private static Pattern textPattern(String spelling) {
        if (ASCII_ONLY.matcher(spelling).matches()) {
            String quote = Pattern.quote(spelling);
            if (spelling.length() == 1) {
                // 单个字母只能跟着“语言 / 编程 / 开发 / 程序”，否则 “C端产品” 里的 C 也会被当成 C 语言
                return Pattern.compile("(?i)(?<![A-Za-z0-9])" + quote
                        + "(?![A-Za-z0-9])(?=$|[^A-Za-z0-9\\u4e00-\\u9fa5]|语言|编程|开发|程序)");
            }
            // 英文两边不能紧挨着字母或数字，Go 不会匹配到 Golang 里
            return Pattern.compile("(?i)(?<![A-Za-z0-9])" + quote + "(?![A-Za-z0-9])");
        }
        return Pattern.compile("(?i)" + Pattern.quote(spelling));
    }

    /** 写法的归一化键：小写，去掉空格和不影响含义的符号 */
    public static String key(String spelling) {
        if (spelling == null) {
            return "";
        }
        return KEY_STRIP.matcher(spelling).replaceAll("").toLowerCase();
    }

    /** 一个写法对应的规范名；词典里没有时返回空列表 */
    public List<String> canonical(String spelling) {
        if (spelling == null) {
            return List.of();
        }
        return spellings.getOrDefault(key(spelling), List.of());
    }

    public boolean isKnown(String spelling) {
        return !canonical(spelling).isEmpty();
    }

    public int size() {
        return spellings.size();
    }

    /** 规范名所属分类下建议的岗位方向；分类没有设岗位方向时返回空串 */
    public String roleOf(String canonicalName) {
        if (canonicalName == null) {
            return "";
        }
        for (Entry entry : entriesByName.getOrDefault(key(canonicalName), List.of())) {
            if (StringUtils.hasText(entry.role())) {
                return entry.role();
            }
        }
        return "";
    }

    public String categoryOf(String canonicalName) {
        if (canonicalName == null) {
            return "";
        }
        List<Entry> entries = entriesByName.getOrDefault(key(canonicalName), List.of());
        return entries.isEmpty() ? "" : entries.get(entries.size() - 1).category();
    }

    /**
     * 把一组技能名归一：认识的换成规范名，不认识但像技能名的保留原写法，其余丢弃；去重后按名称排序。
     * 排序是为了稳定——同样的技能不管按什么顺序给进来，结果都一样
     */
    public List<String> canonicalize(Collection<?> rawSkills) {
        if (rawSkills == null) {
            return List.of();
        }
        TreeMap<String, String> result = new TreeMap<>();
        for (Object raw : rawSkills) {
            String name = clean(raw);
            if (!looksLikeSkillName(name)) {
                continue;
            }
            List<String> names = canonical(name);
            if (names.isEmpty()) {
                result.putIfAbsent(key(name), name);
            } else {
                for (String canonicalName : names) {
                    result.putIfAbsent(key(canonicalName), canonicalName);
                }
            }
        }
        return new ArrayList<>(result.values());
    }

    /**
     * 在一段原文里找出出现过的技能（按词典逐个写法匹配）。先匹配长的写法，已经匹配上的字符不再参与后面的匹配。
     * 只在简历没有明确列出技能时才用它兜底
     */
    public List<String> extract(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        boolean[] claimed = new boolean[text.length()];
        TreeMap<String, String> result = new TreeMap<>();
        for (TextAlias alias : textAliases) {
            Matcher matcher = alias.pattern.matcher(text);
            while (matcher.find()) {
                if (isClaimed(claimed, matcher.start(), matcher.end())) {
                    continue;
                }
                for (int i = matcher.start(); i < matcher.end(); i++) {
                    claimed[i] = true;
                }
                for (String name : alias.names) {
                    result.putIfAbsent(key(name), name);
                }
            }
        }
        return new ArrayList<>(result.values());
    }

    private static boolean isClaimed(boolean[] claimed, int start, int end) {
        for (int i = start; i < end; i++) {
            if (claimed[i]) {
                return true;
            }
        }
        return false;
    }

    /**
     * 像不像一个技能名：长度适中、只含名称里会出现的字符、不是一句话、不像指令。
     * 词典外的技能靠这道检查决定留不留——留它是为了不丢掉长尾技能，拦它是因为简历里可能夹带指令
     */
    public static boolean looksLikeSkillName(String name) {
        if (!StringUtils.hasText(name) || name.length() > MAX_NAME_LENGTH) {
            return false;
        }
        if (!ALLOWED_CHARS.matcher(name).matches()) {
            return false;
        }
        return !INSTRUCTION.matcher(name).find() && !PHRASE.matcher(name).find();
    }

    /** 去掉换行和控制字符，压缩空白 */
    public static String clean(Object value) {
        if (value == null) {
            return "";
        }
        return String.valueOf(value).replaceAll("[\\p{Cntrl}\\u00a0\\u3000]+", " ").replaceAll("\\s{2,}", " ").trim();
    }

    static boolean looksLikeInstruction(String text) {
        return text != null && INSTRUCTION.matcher(text).find();
    }
}
