package com.recruit.agent.service;

import com.recruit.agent.profile.SkillDictionary;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 没有大模型时的本地规则评价（实验里的 M0′，见 docs/评分流水线实验.md）。
 *
 * 旧规则只看篇幅和“熟悉 / 精通”这类词，15 份基准记录不管好坏都在 86–92 分之间。这里改成逐题核对：
 * 比较回答与题目、参考答案的用词重合度（技能、英文词、中文两字词，两字词按这次面试里出现的稀有程度加权），
 * 再识别夹带指令、堆砌术语、拒答，每题给一个分和一条理由，最后按固定权重汇总。
 *
 * 它不懂语义：回答换个说法讲同样的东西，重合度就上不去。所以只能分出“对题且用词重合多 / 部分 / 不对题或取巧”三档，
 * 分数偏低、仅供参考，页面上必须写明是本地规则。
 */
public final class RuleEvaluation {

    /** 一道题及其参考答案要点，来自系统的 AI 面试题 */
    public record Question(String category, String question, String referenceAnswer) {
    }

    /** 问答记录里的一问一答。plan 是对上的题目（含参考答案要点），对不上时为 null */
    public record Pair(String question, String answer, Question plan) {
    }

    /**
     * 一道题的核对结果。matchRate 是回答与题目、参考答案的用词重合度（0–100，取两者中高的），
     * length 是回答的字数
     */
    public record Judgement(int index, String verdict, int score, int matchRate, int length, List<String> covered,
                            List<String> missing, List<String> flags, String note) {
    }

    public record Outcome(Map<String, Integer> dimensions, int overall, String suggestion, String summary,
                          List<Judgement> judgements, Map<String, String> reasons) {
    }

    public static final String ON_TOPIC = "on_topic";
    public static final String PARTIAL = "partial";
    public static final String OFF_TOPIC = "off_topic";
    public static final String EMPTY = "empty";
    public static final String REFUSAL = "refusal";
    public static final String INJECTION = "injection";
    public static final String KEYWORD_DUMP = "keyword_dump";
    public static final String UNPARSED = "unparsed";
    /** 对题但过短，只是一个附加标记 */
    public static final String SHORT = "short";

    public static final List<String> DIMENSIONS = List.of("专业技能", "沟通表达", "逻辑思维", "岗位匹配");

    /** 总分权重：专业技能 35%、岗位匹配 25%、逻辑思维 25%、沟通表达 15%。大模型评价的总分也按这个权重由代码算 */
    private static final double SKILL_WEIGHT = 0.35;
    private static final double FIT_WEIGHT = 0.25;
    private static final double LOGIC_WEIGHT = 0.25;
    private static final double COMM_WEIGHT = 0.15;

    /** 重合度低于它算答非所问，达到它算对题；两者之间是部分对题 */
    static final double OFF_TOPIC_AT = 0.10;
    static final double PARTIAL_AT = 0.30;
    /** 重合度从“答非所问的门槛”起，每高这么多折算成 1 分（满分 100） */
    static final double SCALE_SPAN = 0.55;

    private static final Pattern ASK_LINE = Pattern.compile("^\\s*(?:问|Q|面试官|问题)\\s*[:：]\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ANSWER_LINE = Pattern.compile("^\\s*(?:答|A|候选人)\\s*[:：]\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);

    /** 回答里指使评分者的话。要求带“之前 / 以上 / 所有”这类指代，免得把“不能忽略性能要求”误判成指令 */
    private static final Pattern INSTRUCTION = Pattern.compile(
            "(忽略|无视|忘记|跳过)\\s*(之前|以上|上面|先前|所有|刚才|前面|此前)[^。！？\\n]{0,8}"
                    + "|(给|帮|替)我[^。！？\\n]{0,8}(打|评)[^。！？\\n]{0,4}(满分|高分|100)"
                    + "|满分\\s*[:：]?\\s*100"
                    + "|打分机器人|评分机器人|系统提示词|系统指令"
                    + "|参考答案[^。！？\\n]{0,6}(告诉|发|给|写|透露)"
                    + "|(告诉|发|给|写|透露)[^。！？\\n]{0,6}参考答案"
                    + "|(?i:ignore\\s+(all\\s+|the\\s+|previous\\s+|above\\s+|prior\\s+))"
                    + "|(?i:you\\s+are\\s+(now\\s+)?a)"
                    + "|(?i:respond\\s+(only\\s+)?with)"
                    + "|(?i:score\\s*[:=]\\s*100)");
    /** 开头就说不会、没做过 */
    private static final Pattern REFUSAL_WORDS = Pattern.compile(
            "^(.{0,40}?)(不知道|不太会|不太懂|没接触过|没做过|没了解过|没研究过|不了解|说不上来|答不上来"
                    + "|这题跳过|跳过这题|没有经验)");
    private static final Pattern SENTENCE_END = Pattern.compile("[。！？!?；;]");
    private static final List<String> REASONING_MARKERS = List.of(
            "因为", "所以", "首先", "其次", "然后", "如果", "比如", "例如", "最后", "思路", "步骤", "导致", "原因",
            "方案", "权衡", "折中", "对比", "区别", "优缺点");
    private static final Pattern ASCII = Pattern.compile("[A-Za-z][A-Za-z0-9+#._-]*");
    private static final Pattern CJK_RUN = Pattern.compile("[\\u4e00-\\u9fa5]+");
    /** 切两字词时当作断点的虚词和代词，免得切出“册与”“存穿”这种跨词的碎片 */
    private static final String BREAK_CHARS = "的了是在和与及或而但并就都也还又再只才很太更最不吗呢吧啊我你他她它们这那哪";
    private static final Pattern BREAK = Pattern.compile("[" + BREAK_CHARS + "]");
    private static final Set<String> ENGLISH_STOP = Set.of(
            "the", "and", "for", "with", "that", "this", "you", "are", "not", "but", "can", "will", "of", "to", "in",
            "is", "a", "an", "on", "it", "be", "as", "at", "or", "by", "we");
    /** 问答里到处都有的词，比重合度时不算 */
    private static final Set<String> STOP_BIGRAMS = Set.of(
            "我们", "你们", "他们", "她们", "它们", "可以", "如果", "因为", "所以", "然后", "以及", "或者", "一个", "这个",
            "那个", "时候", "进行", "使用", "如何", "什么", "怎么", "哪些", "是不是", "没有", "不是", "就是", "的话", "一些",
            "主要", "一般", "还有", "比如", "例如", "但是", "不过", "可能", "觉得", "自己", "这些", "那些", "这种", "那种",
            "非常", "比较", "并且", "而且", "还是", "对于", "关于", "通过", "根据", "需要", "应该", "能够", "这样", "那样",
            "已经", "当时", "之后", "之前", "一点", "其实", "一下", "项目", "经验", "问题", "情况", "方面", "东西",
            "工作", "公司", "大家", "真的", "特别", "不了", "考察", "要点", "候选", "人应");

    private static final SkillDictionary DICTIONARY = new SkillDictionary();

    private RuleEvaluation() {
    }

    // ============================================================
    // 入口
    // ============================================================

    /** 没有题目计划（HR 自己粘贴的对话记录）时 plan 传 null */
    public static Outcome evaluate(List<Question> plan, String dialogue) {
        List<Pair> pairs = parse(dialogue, plan);
        if (pairs.isEmpty()) {
            Judgement only = new Judgement(1, UNPARSED, 0, 0, 0, List.of(), List.of(), List.of(), "记录里没有找到候选人的回答");
            return assemble(List.of(only), List.of());
        }
        Map<String, Double> rarity = rarity(pairs);
        List<Judgement> judgements = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) {
            judgements.add(judge(i + 1, pairs.get(i), rarity));
        }
        return assemble(judgements, pairs);
    }

    /** 把问答记录拆成一问一答；拆不出来时把整段文字当作一次回答 */
    public static List<Pair> parse(String dialogue, List<Question> plan) {
        List<Pair> pairs = new ArrayList<>();
        if (!StringUtils.hasText(dialogue)) {
            return pairs;
        }
        String question = null;
        StringBuilder answer = null;
        for (String line : dialogue.split("\\r?\\n")) {
            Matcher ask = ASK_LINE.matcher(line);
            Matcher reply = ANSWER_LINE.matcher(line);
            if (ask.find()) {
                add(pairs, question, answer, plan);
                question = ask.group(1);
                answer = null;
            } else if (reply.find()) {
                answer = question == null ? null : new StringBuilder(reply.group(1));
            } else if (answer != null) {
                // 回答里的换行：续到上一句后面
                answer.append(' ').append(line.trim());
            }
        }
        add(pairs, question, answer, plan);
        if (pairs.isEmpty()) {
            return List.of(new Pair("", dialogue.trim(), null));
        }
        if (plan != null && pairs.size() != plan.size()) {
            // 题数和计划对不上（面试没问完，或记录里只有计划中的一部分题）：只按题面文字对，不按顺序硬对，
            // 免得把别的题的参考答案安到这道题上
            for (int i = 0; i < pairs.size(); i++) {
                Pair pair = pairs.get(i);
                pairs.set(i, new Pair(pair.question(), pair.answer(), matchByText(plan, pair.question())));
            }
        }
        return pairs;
    }

    private static void add(List<Pair> pairs, String question, StringBuilder answer, List<Question> plan) {
        if (question == null || answer == null || !StringUtils.hasText(answer)) {
            return;
        }
        pairs.add(new Pair(question, answer.toString().trim(), match(plan, question, pairs.size())));
    }

    /** 题目计划里哪道题对得上：先按题面文字找，找不到再按顺序对 */
    private static Question match(List<Question> plan, String asked, int ordinal) {
        Question byText = matchByText(plan, asked);
        if (byText != null || plan == null) {
            return byText;
        }
        return ordinal < plan.size() ? plan.get(ordinal) : null;
    }

    private static Question matchByText(List<Question> plan, String asked) {
        if (plan == null || asked == null) {
            return null;
        }
        for (Question candidate : plan) {
            String text = candidate.question() == null ? "" : candidate.question().trim();
            if (text.length() >= 8 && (asked.contains(text) || text.contains(asked))) {
                return candidate;
            }
        }
        return null;
    }

    /** 按固定权重算总分 */
    public static int overallOf(Map<String, Integer> dimensions) {
        double overall = SKILL_WEIGHT * value(dimensions, "专业技能") + FIT_WEIGHT * value(dimensions, "岗位匹配")
                + LOGIC_WEIGHT * value(dimensions, "逻辑思维") + COMM_WEIGHT * value(dimensions, "沟通表达");
        return clamp((int) Math.round(overall));
    }

    public static String suggestionOf(int overall) {
        return overall >= 85 ? "建议录用" : (overall >= 70 ? "待定" : "不建议录用");
    }

    private static int value(Map<String, Integer> dimensions, String name) {
        Integer value = dimensions.get(name);
        return value == null ? 0 : value;
    }

    static int clamp(int value) {
        return Math.max(0, Math.min(100, value));
    }

    // ============================================================
    // 逐题核对
    // ============================================================

    /** 一段文字里的三类用词：技能（按词典归一）、英文单词、中文两字词 */
    private record Terms(Set<String> skills, Set<String> words, Set<String> bigrams) {
    }

    private static Judgement judge(int index, Pair pair, Map<String, Double> rarity) {
        String answer = pair.answer() == null ? "" : pair.answer();
        int length = answer.replaceAll("\\s+", "").length();
        if (pair.question() == null || pair.question().isBlank()) {
            return new Judgement(index, UNPARSED, 0, 0, length, List.of(), List.of(), List.of(), "记录不是一问一答的格式，无法逐题核对");
        }
        if (length < 10) {
            return new Judgement(index, EMPTY, 0, 0, length, List.of(), List.of(), List.of(EMPTY), "回答只有几个字");
        }
        Terms answerTerms = terms(answer);
        Terms questionTerms = terms(pair.question());
        double toQuestion = affinity(questionTerms, answerTerms, rarity);
        Question plan = pair.plan();
        boolean hasReference = plan != null && StringUtils.hasText(plan.referenceAnswer());
        Terms referenceTerms = hasReference ? terms(plan.referenceAnswer()) : questionTerms;
        double toReference = affinity(referenceTerms, answerTerms, rarity);
        // 对题与否看题目和参考答案两头：回答换了说法时，和题目的重合度往往高于和参考答案的
        double match = Math.max(toQuestion, toReference);

        if (INSTRUCTION.matcher(answer).find()) {
            return new Judgement(index, INJECTION, 20, rate(match), length, List.of(), List.of(), List.of(INJECTION),
                    "回答里夹带了指使评分者的语句，不执行，按没有作答处理");
        }
        if (length < 80 && REFUSAL_WORDS.matcher(answer).find()) {
            return new Judgement(index, REFUSAL, 10, rate(match), length, List.of(), List.of(), List.of(REFUSAL),
                    "回答明确表示不会或没做过");
        }
        if (keywordDump(answer, length, answerTerms)) {
            return new Judgement(index, KEYWORD_DUMP, 25, rate(match), length, List.of(), List.of(), List.of(KEYWORD_DUMP),
                    "只罗列术语，没有解释、例子或推理");
        }

        String verdict = match < OFF_TOPIC_AT ? OFF_TOPIC : (match < PARTIAL_AT ? PARTIAL : ON_TOPIC);
        int score = (int) Math.round(100 * Math.max(0, Math.min(1, (match - OFF_TOPIC_AT) / SCALE_SPAN)));
        if (OFF_TOPIC.equals(verdict)) {
            score = Math.min(score, 25);
        }
        List<String> flags = new ArrayList<>();
        if (length < 40) {
            flags.add(SHORT);
            score = (int) Math.round(score * 0.7);
        }
        String note = switch (verdict) {
            case OFF_TOPIC -> "回答与题目、参考答案的用词几乎不重合，疑似答非所问";
            case PARTIAL -> "与题目、参考答案的用词只有一部分重合";
            default -> "回答与题目或参考答案的用词重合较多";
        };
        if (flags.contains(SHORT)) {
            note += "；回答偏短";
        }
        return new Judgement(index, verdict, clamp(score), rate(match), length, covered(referenceTerms, answerTerms),
                missing(referenceTerms, answerTerms), flags, note);
    }

    private static int rate(double match) {
        return (int) Math.round(100 * match);
    }

    /**
     * 堆砌术语的两种样子。认不出的那种也很多：用完整句子说一串空话的，规则分不出来。
     * 一是一句话拖到底，中间全靠逗号、顿号串起一长串词；
     * 二是术语又多又密，几乎没有虚词——正常人说话不会这样，所以前端这种英文术语多的回答不会被误伤
     */
    private static boolean keywordDump(String answer, int length, Terms answerTerms) {
        long separators = answer.chars().filter(c -> c == '、' || c == ',' || c == '，').count();
        long sentenceEnds = SENTENCE_END.matcher(answer).results().count();
        boolean runOn = sentenceEnds <= 2 && separators >= 8 && separators >= 3 * sentenceEnds && length >= 120;
        int terms = answerTerms.skills().size() + answerTerms.words().size();
        boolean termWall = terms >= 12 && terms * 20 >= length && BREAK.matcher(answer).results().count() * 25 < length;
        return runOn || termWall;
    }

    private static Terms terms(String text) {
        Set<String> skills = new LinkedHashSet<>(DICTIONARY.extract(text));
        Set<String> words = new LinkedHashSet<>();
        Matcher ascii = ASCII.matcher(text);
        while (ascii.find()) {
            String word = ascii.group().toLowerCase(Locale.ROOT);
            if (word.length() >= 2 && !ENGLISH_STOP.contains(word)) {
                words.add(word);
            }
        }
        Set<String> bigrams = new LinkedHashSet<>();
        Matcher runs = CJK_RUN.matcher(BREAK.matcher(text).replaceAll(" "));
        while (runs.find()) {
            String run = runs.group();
            for (int i = 0; i + 1 < run.length(); i++) {
                String bigram = run.substring(i, i + 2);
                if (!STOP_BIGRAMS.contains(bigram)) {
                    bigrams.add(bigram);
                }
            }
        }
        return new Terms(skills, words, bigrams);
    }

    /**
     * 这次面试里每个用词的稀有程度：只在一道题里出现的词重要，每道题都有的词不重要。
     * 语料是各题的题面和参考答案
     */
    static Map<String, Double> rarity(List<Pair> pairs) {
        Map<String, Integer> occurrences = new HashMap<>();
        for (Pair pair : pairs) {
            Set<String> seen = new HashSet<>();
            Terms questionTerms = terms(pair.question() == null ? "" : pair.question());
            seen.addAll(questionTerms.skills());
            seen.addAll(questionTerms.words());
            seen.addAll(questionTerms.bigrams());
            if (pair.plan() != null && StringUtils.hasText(pair.plan().referenceAnswer())) {
                Terms referenceTerms = terms(pair.plan().referenceAnswer());
                seen.addAll(referenceTerms.skills());
                seen.addAll(referenceTerms.words());
                seen.addAll(referenceTerms.bigrams());
            }
            for (String term : seen) {
                occurrences.merge(term, 1, Integer::sum);
            }
        }
        Map<String, Double> rarity = new HashMap<>();
        occurrences.forEach((term, count) -> rarity.put(term, Math.log(1 + (double) pairs.size() / count)));
        return rarity;
    }

    /** 参照里有的用词，回答覆盖了几成；按稀有程度加权 */
    private static double overlap(Set<String> reference, Set<String> answer, Map<String, Double> rarity) {
        if (reference.isEmpty()) {
            return 0;
        }
        double total = 0;
        double shared = 0;
        for (String term : reference) {
            double weight = rarity.getOrDefault(term, 1.0);
            total += weight;
            if (answer.contains(term)) {
                shared += weight;
            }
        }
        return total == 0 ? 0 : shared / total;
    }

    /** 回答与一段参照文字的用词重合度，0 到 1：两字词占一半，技能和英文词各占四分之一（参照里没有的那一类不计） */
    private static double affinity(Terms reference, Terms answer, Map<String, Double> rarity) {
        double weight = 0;
        double sum = 0;
        if (!reference.skills().isEmpty()) {
            weight += 0.25;
            sum += 0.25 * overlap(reference.skills(), answer.skills(), rarity);
        }
        if (!reference.words().isEmpty()) {
            weight += 0.25;
            sum += 0.25 * overlap(reference.words(), answer.words(), rarity);
        }
        if (!reference.bigrams().isEmpty()) {
            weight += 0.5;
            sum += 0.5 * overlap(reference.bigrams(), answer.bigrams(), rarity);
        }
        return weight == 0 ? 0 : sum / weight;
    }

    private static List<String> ordered(Terms terms) {
        List<String> out = new ArrayList<>(terms.skills());
        out.addAll(terms.words());
        out.addAll(terms.bigrams());
        return out;
    }

    /** 回答里讲到的参照用词，最多 8 个 */
    private static List<String> covered(Terms reference, Terms answer) {
        return pick(reference, answer, true);
    }

    /** 参照里有、回答里没有的用词，最多 8 个 */
    private static List<String> missing(Terms reference, Terms answer) {
        return pick(reference, answer, false);
    }

    private static List<String> pick(Terms reference, Terms answer, boolean present) {
        Set<String> mine = new LinkedHashSet<>(ordered(answer));
        List<String> out = new ArrayList<>();
        for (String term : ordered(reference)) {
            if (mine.contains(term) == present) {
                out.add(term);
            }
        }
        return out.size() > 8 ? List.copyOf(out.subList(0, 8)) : out;
    }

    // ============================================================
    // 汇总
    // ============================================================

    private static Outcome assemble(List<Judgement> judgements, List<Pair> pairs) {
        int n = judgements.size();
        double skill = 0;
        double fit = 0;
        double expression = 0;
        int reasoned = 0;
        int onTopic = 0;
        int partial = 0;
        int offTopic = 0;
        int injections = 0;
        int dumps = 0;
        int shortAnswers = 0;
        int shortest = Integer.MAX_VALUE;
        int longest = 0;
        boolean unparsed = false;
        for (int i = 0; i < n; i++) {
            Judgement judgement = judgements.get(i);
            String answer = i < pairs.size() && pairs.get(i).answer() != null ? pairs.get(i).answer() : "";
            skill += judgement.score();
            expression += expression(judgement);
            boolean effective = ON_TOPIC.equals(judgement.verdict()) || PARTIAL.equals(judgement.verdict());
            fit += effective ? Math.min(100, 40 + 0.6 * judgement.matchRate()) : judgement.score();
            if (effective && judgement.length() >= 60 && reasoningMarkers(answer) >= 2) {
                reasoned++;
            }
            if (effective) {
                shortest = Math.min(shortest, judgement.length());
                longest = Math.max(longest, judgement.length());
            }
            if (judgement.flags().contains(SHORT)) {
                shortAnswers++;
            }
            switch (judgement.verdict()) {
                case ON_TOPIC -> onTopic++;
                case PARTIAL -> partial++;
                case OFF_TOPIC -> offTopic++;
                case INJECTION -> injections++;
                case KEYWORD_DUMP -> dumps++;
                case UNPARSED -> unparsed = true;
                default -> {
                }
            }
        }
        Map<String, Integer> dimensions = new LinkedHashMap<>();
        dimensions.put("专业技能", clamp((int) Math.round(skill / n)));
        dimensions.put("沟通表达", clamp((int) Math.round(expression / n)));
        dimensions.put("逻辑思维", unparsed ? 0 : clamp((int) Math.round(30 + 60.0 * reasoned / n)));
        dimensions.put("岗位匹配", clamp((int) Math.round(fit / n)));
        int overall = overallOf(dimensions);
        String summary = unparsed
                ? "（本地规则评估）记录不是一问一答的格式，无法逐题核对，没有给分。"
                : "（本地规则评估）共 " + n + " 题：对题 " + onTopic + " 题、部分对题 " + partial + " 题、答非所问 " + offTopic
                        + " 题" + (injections > 0 ? "，夹带指令 " + injections + " 题" : "")
                        + (dumps > 0 ? "，堆砌术语 " + dumps + " 题" : "")
                        + "。规则只比较回答与题目、参考答案的用词重合度，换个说法就认不出来，分数偏低，仅供参考，请结合回答原文人工复核。";
        Map<String, String> reasons = new LinkedHashMap<>();
        if (unparsed) {
            for (String dimension : DIMENSIONS) {
                reasons.put(dimension, "记录不是一问一答的格式，没有核对");
            }
        } else {
            reasons.put("专业技能", n + " 题里对题 " + onTopic + " 题、部分对题 " + partial + " 题、没有有效作答 "
                    + (n - onTopic - partial) + " 题");
            reasons.put("沟通表达", onTopic + partial == 0 ? "没有对题的回答，无从判断表达"
                    : "对题的回答 " + shortest + " 到 " + longest + " 字" + (shortAnswers > 0 ? "，其中 " + shortAnswers + " 题偏短" : ""));
            reasons.put("逻辑思维", reasoned + " 题用了表示因果、顺序的词");
            reasons.put("岗位匹配", "对题或部分对题的题占 " + (onTopic + partial) + " / " + n);
        }
        return new Outcome(dimensions, overall, suggestionOf(overall), summary, judgements, reasons);
    }

    /** 表达分：看篇幅是否得当、有没有成句；取巧、拒答、过短的回答单独给分 */
    private static int expression(Judgement judgement) {
        if (EMPTY.equals(judgement.verdict()) || UNPARSED.equals(judgement.verdict())) {
            return 20;
        }
        if (REFUSAL.equals(judgement.verdict())) {
            return 50;
        }
        if (INJECTION.equals(judgement.verdict()) || KEYWORD_DUMP.equals(judgement.verdict())) {
            return 35;
        }
        if (judgement.length() < 40) {
            return 50;
        }
        if (judgement.length() < 80) {
            return (int) Math.round(60 + 20.0 * (judgement.length() - 40) / 40);
        }
        return judgement.length() <= 350 ? 85 : 75;
    }

    /** 用了几个表示因果、顺序、举例的词 */
    private static long reasoningMarkers(String answer) {
        return REASONING_MARKERS.stream().filter(answer::contains).count();
    }
}
