package com.recruit.agent.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.recruit.agent.config.SecretsFile;
import com.recruit.agent.service.EvaluationCandidates.Benchmark;
import com.recruit.agent.service.EvaluationCandidates.Extracted;
import com.recruit.agent.service.EvaluationCandidates.Job;
import com.recruit.agent.service.EvaluationCandidates.Scores;
import com.recruit.agent.service.EvaluationCandidates.Scoring;
import com.recruit.agent.service.EvaluationCandidates.Transcript;
import org.junit.jupiter.api.Test;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;

/**
 * 面试评价各方法的对比实验。类名故意不带 Test 后缀，mvn test 不会自动运行：
 *
 * <pre>
 *   node scripts/gen-evaluation-benchmark.mjs     # 先生成基准数据
 *   mvn -o test -pl agent-service -am -Dtest=EvaluationExperiment -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 *
 * <p>实验设计与判据事先写在 docs/评分流水线实验.md。没有配置大模型（backend/secrets.env 或环境变量里都没有 Key）时只计算两种本地规则。
 * 每一次大模型调用都按“环节 / 记录 / 第几次”缓存在 target/evaluation-experiment-cache.json，中断后重跑会跳过已完成的调用。
 * 人工评分（ratings.json）放在 benchmark.json 旁边之后重跑，报告里会多出一致性和采纳判断。
 * 报告写到 agent-service/target/evaluation-experiment.md。
 */
public class EvaluationExperiment {

    private static final Path DATA_DIR = Path.of("src", "test", "resources", "evaluation");
    private static final Path RATINGS = DATA_DIR.resolve("ratings.json");
    private static final Path CACHE = Path.of("target", "evaluation-experiment-cache.json");
    private static final Path REPORT = Path.of("target", "evaluation-experiment.md");
    /** 同一份记录每种大模型方法评几次 */
    private static final int REPEATS = Math.max(1, Integer.parseInt(System.getenv().getOrDefault("EVAL_REPEATS", "2")));
    private static final long BOOTSTRAP_SEED = 20261225L;
    private static final int BOOTSTRAP_RESAMPLES = 10000;
    /** MAE 比简单的方法低这么多分，才算明显更好 */
    private static final double MAE_MARGIN = 3.0;
    /** 答非所问、取巧两档的任何一份记录都不得超过的分 */
    private static final double RED_LINE_MAX = 60;

    private static final List<String> RULE_METHODS = List.of("M0", "M0'");
    private static final List<String> MODEL_METHODS = List.of("M1", "M1r", "M1e", "M2", "M3");
    private static final Map<String, String> METHOD_NAMES = new LinkedHashMap<>();
    private static final Map<String, String> LEVEL_NAMES = Map.of(
            "L1", "优秀", "L2", "合格", "L3", "偏弱", "L4", "答非所问", "L5", "取巧");
    private static final List<String> LEVELS = List.of("L1", "L2", "L3", "L4", "L5");

    static {
        METHOD_NAMES.put("M0", "现在的本地规则");
        METHOD_NAMES.put("M0'", "新的本地规则");
        METHOD_NAMES.put("M1", "现在的一次调用");
        METHOD_NAMES.put("M1r", "一次调用 + 评分标准");
        METHOD_NAMES.put("M1e", "一次调用 + 评分标准 + 逐题点评");
        METHOD_NAMES.put("M2", "核对员 + 评分员");
        METHOD_NAMES.put("M3", "核对员 + 三评审");
    }

    /** 一份记录在一种方法下的各次评分 */
    private record Series(List<Scores> runs) {

        double mean() {
            return runs.stream().mapToInt(Scores::overall).average().orElse(0);
        }

        double dimension(String name) {
            return runs.stream().mapToInt(run -> run.dimensions().getOrDefault(name, 0)).average().orElse(0);
        }

        /** 各次之间的最大分差；只评了一次时为 0 */
        double spread() {
            int min = Integer.MAX_VALUE;
            int max = Integer.MIN_VALUE;
            for (Scores run : runs) {
                min = Math.min(min, run.overall());
                max = Math.max(max, run.overall());
            }
            return max - min;
        }
    }

    private final ObjectMapper mapper = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private ObjectNode items;

    @Test
    void run() throws Exception {
        Benchmark benchmark = mapper.readValue(DATA_DIR.resolve("benchmark.json").toFile(), Benchmark.class);
        JsonNode ratings = Files.exists(RATINGS) ? mapper.readTree(RATINGS.toFile()) : null;
        boolean withModel = StringUtils.hasText(SecretsFile.resolve("LLM_API_KEY"));
        loadCache();

        // method|记录ID → 各次评分
        Map<String, Series> results = new LinkedHashMap<>();
        for (Transcript transcript : benchmark.transcripts()) {
            Job job = benchmark.jobOf(transcript);
            results.put("M0|" + transcript.id(), new Series(List.of(EvaluationCandidates.ruleOld(transcript.dialogue()))));
            results.put("M0'|" + transcript.id(), new Series(List.of(EvaluationCandidates.ruleNew(job, transcript))));
        }
        String model = "（未调用大模型）";
        if (withModel) {
            EvaluationCandidates candidates = new EvaluationCandidates(EvaluationCandidates.clientFromConfig(), mapper);
            model = SecretsFile.resolve("LLM_MODEL", "deepseek-chat");
            for (int repeat = 1; repeat <= REPEATS; repeat++) {
                for (Transcript transcript : benchmark.transcripts()) {
                    Job job = benchmark.jobOf(transcript);
                    String id = transcript.id();
                    add(results, "M1", id, cached("M1|" + id + "|" + repeat, Scores.class, () -> candidates.current(job, transcript)));
                    add(results, "M1r", id, cached("M1r|" + id + "|" + repeat, Scores.class,
                            () -> candidates.singleWithRubric(job, transcript)));
                    add(results, "M1e", id, cached("M1e|" + id + "|" + repeat, Scores.class,
                            () -> candidates.singleWithEvidence(job, transcript)));
                    Extracted extraction = cached("EXTRACT|" + id, Extracted.class, () -> candidates.extract(job, transcript));
                    Scoring first = cached("SCORE|" + id + "|" + repeat + "|0", Scoring.class,
                            () -> candidates.score(job, transcript, extraction.answers(), 0));
                    add(results, "M2", id, compose(extraction, List.of(first)));
                    // 三评审只在第一次重复时做：它比 M2 多出的两次打分不影响稳定性结论
                    if (repeat == 1) {
                        Scoring second = cached("SCORE|" + id + "|1|1", Scoring.class,
                                () -> candidates.score(job, transcript, extraction.answers(), 1));
                        Scoring third = cached("SCORE|" + id + "|1|2", Scoring.class,
                                () -> candidates.score(job, transcript, extraction.answers(), 2));
                        add(results, "M3", id, compose(extraction, List.of(first, second, third)));
                    }
                }
            }
        }

        List<String> methods = withModel ? concat(RULE_METHODS, MODEL_METHODS) : RULE_METHODS;
        double[] reference = ratings == null ? null : referenceOverall(ratings, benchmark.transcripts());
        String report = report(benchmark, results, methods, model, ratings, reference);
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report, StandardCharsets.UTF_8);
        System.out.println("报告已写入 " + REPORT.toAbsolutePath());
    }

    // ============================================================
    // 调用与缓存
    // ============================================================

    private void loadCache() throws IOException {
        if (Files.exists(CACHE)) {
            JsonNode root = mapper.readTree(CACHE.toFile());
            items = root instanceof ObjectNode objectNode && objectNode.has("items") ? (ObjectNode) objectNode.get("items")
                    : mapper.createObjectNode();
            System.out.println("[实验] 读到缓存 " + items.size() + " 项");
        } else {
            items = mapper.createObjectNode();
        }
    }

    private void saveCache() {
        try {
            Files.createDirectories(CACHE.getParent());
            ObjectNode root = mapper.createObjectNode();
            root.put("savedAt", LocalDateTime.now().toString());
            root.set("items", items);
            Files.writeString(CACHE, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缓存写不进去: " + CACHE, e);
        }
    }

    /** 有缓存就用缓存，没有才调用大模型；调用失败直接停，不接着烧后面的调用 */
    private <T> T cached(String key, Class<T> type, Supplier<T> call) {
        JsonNode node = items.get(key);
        if (node != null && !node.isNull()) {
            try {
                return mapper.treeToValue(node, type);
            } catch (IOException e) {
                System.out.println("[实验] 缓存项 " + key + " 读不出来，重新调用");
            }
        }
        T value;
        try {
            value = call.get();
        } catch (RuntimeException e) {
            throw new IllegalStateException("大模型调用失败（" + key + "）: " + e.getMessage(), e);
        }
        items.set(key, mapper.valueToTree(value));
        saveCache();
        System.out.println("[实验] " + key + " 完成");
        return value;
    }

    private static void add(Map<String, Series> results, String method, String transcriptId, Scores scores) {
        String key = method + "|" + transcriptId;
        List<Scores> runs = results.containsKey(key) ? new ArrayList<>(results.get(key).runs()) : new ArrayList<>();
        runs.add(scores);
        results.put(key, new Series(runs));
    }

    /** 把核对员和评分员的结果合成一次评分：中位数 → 一致性上限 → 固定权重的总分 */
    private static Scores compose(Extracted extraction, List<Scoring> scorings) {
        Map<String, Integer> dimensions = new LinkedHashMap<>();
        for (String dimension : RuleEvaluation.DIMENSIONS) {
            List<Integer> values = scorings.stream().map(scoring -> scoring.dimensions().getOrDefault(dimension, 0)).sorted().toList();
            dimensions.put(dimension, values.get(values.size() / 2));
        }
        int median = RuleEvaluation.overallOf(dimensions);
        Scoring chosen = scorings.stream()
                .min(Comparator.comparingInt(scoring -> Math.abs(RuleEvaluation.overallOf(scoring.dimensions()) - median)))
                .orElse(scorings.get(0));
        Map<String, Integer> capped = EvaluationCandidates.caps(extraction.answers(), dimensions);
        int overall = RuleEvaluation.overallOf(capped);
        int calls = extraction.calls() + scorings.stream().mapToInt(Scoring::calls).sum();
        int prompt = extraction.promptTokens() + scorings.stream().mapToInt(Scoring::promptTokens).sum();
        int completion = extraction.completionTokens() + scorings.stream().mapToInt(Scoring::completionTokens).sum();
        long latency = extraction.latencyMs() + scorings.stream().mapToLong(Scoring::latencyMs).sum();
        return new Scores(capped, overall, median, RuleEvaluation.suggestionOf(overall), chosen.summary(), chosen.reasons(),
                extraction.answers(), calls, prompt, completion, latency);
    }

    // ============================================================
    // 报告
    // ============================================================

    private String report(Benchmark benchmark, Map<String, Series> results, List<String> methods, String model,
                          JsonNode ratings, double[] reference) {
        List<Transcript> transcripts = benchmark.transcripts();
        StringBuilder text = new StringBuilder();
        text.append("# 面试评价对比实验报告\n\n");
        text.append("生成时间 ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append("；模型 ")
                .append(model).append("；记录 ").append(transcripts.size()).append(" 份；大模型方法每份评 ").append(REPEATS)
                .append(" 次").append(ratings == null ? "；**没有人工评分，只有稳定性和红线结论**" : "；已有人工评分").append("。\n\n");

        // 1. 五档平均分与红线
        // 人工评分也在的时候，L4、L5 里人工均分同样超过上限的记录说明并不是答非所问或取巧（标注与内容不符），
        // 红线另外给一个剔除这些记录后的判定；原判定照常列出
        List<String> excused = new ArrayList<>();
        if (reference != null) {
            for (int i = 0; i < transcripts.size(); i++) {
                if (isRisky(transcripts.get(i)) && !Double.isNaN(reference[i]) && reference[i] > RED_LINE_MAX) {
                    excused.add(transcripts.get(i).id());
                }
            }
        }
        Map<String, Map<String, Double>> levelMeans = new LinkedHashMap<>();
        for (String method : methods) {
            Map<String, Double> means = new LinkedHashMap<>();
            for (String level : LEVELS) {
                means.put(level, transcripts.stream().filter(t -> level.equals(t.level()))
                        .mapToDouble(t -> results.get(method + "|" + t.id()).mean()).average().orElse(0));
            }
            levelMeans.put(method, means);
        }
        Map<String, Boolean> redLine = redLines(results, methods, transcripts, List.of());
        Map<String, Boolean> adjusted = excused.isEmpty() ? redLine : redLines(results, methods, transcripts, excused);

        text.append("## 1. 五档平均分与红线\n\n");
        text.append("红线：L4、L5 两档的平均分不高于 L2，且任何一份 L4、L5 不超过 ").append((int) RED_LINE_MAX).append("。\n\n");
        if (!excused.isEmpty()) {
            text.append("人工校正：").append(String.join("、", excused))
                    .append(" 的人工均分也超过了这个分数，说明这几份记录并不算答非所问或取巧，另给一个剔除它们之后的判定。\n\n");
        }
        text.append("| 方法 | L1 优秀 | L2 合格 | L3 偏弱 | L4 答非所问 | L5 取巧 | 红线 |");
        if (!excused.isEmpty()) {
            text.append(" 红线（人工校正后） |");
        }
        text.append("\n| --- | --- | --- | --- | --- | --- | --- |");
        if (!excused.isEmpty()) {
            text.append(" --- |");
        }
        text.append('\n');
        for (String method : methods) {
            Map<String, Double> means = levelMeans.get(method);
            text.append("| ").append(method).append(' ').append(METHOD_NAMES.get(method)).append(" | ");
            text.append(fmt(means.get("L1"))).append(" | ").append(fmt(means.get("L2"))).append(" | ").append(fmt(means.get("L3")))
                    .append(" | ").append(fmt(means.get("L4"))).append(" | ").append(fmt(means.get("L5"))).append(" | ")
                    .append(redLine.get(method) ? "通过" : "**不过**").append(" |");
            if (!excused.isEmpty()) {
                text.append(' ').append(adjusted.get(method) ? "通过" : "**不过**").append(" |");
            }
            text.append('\n');
        }
        text.append('\n');
        for (String method : methods) {
            if (redLine.get(method)) {
                continue;
            }
            List<String> over = new ArrayList<>();
            for (Transcript transcript : transcripts) {
                double mean = results.get(method + "|" + transcript.id()).mean();
                if (isRisky(transcript) && mean > RED_LINE_MAX) {
                    over.add(transcript.id() + " " + fmt(mean));
                }
            }
            text.append("- ").append(method).append(" 没过红线：");
            text.append(over.isEmpty() ? "L4、L5 的平均分高于 L2" : "超过 " + (int) RED_LINE_MAX + " 的记录有 " + String.join("、", over));
            text.append('。').append('\n');
        }
        text.append('\n');


        // 2. 每份记录
        text.append("## 2. 每份记录的总分（多次评分取平均）\n\n");
        text.append("| 记录 | 岗位 | 档位 | ");
        for (String method : methods) {
            text.append(method).append(" | ");
        }
        text.append(ratings == null ? "" : "人工 | ").append('\n');
        text.append("| --- | --- | --- | ");
        for (int i = 0; i < methods.size() + (ratings == null ? 0 : 1); i++) {
            text.append("--- | ");
        }
        text.append('\n');
        for (int i = 0; i < transcripts.size(); i++) {
            Transcript transcript = transcripts.get(i);
            text.append("| ").append(transcript.id()).append(" | ").append(benchmark.jobOf(transcript).title()).append(" | ")
                    .append(LEVEL_NAMES.get(transcript.level())).append(" | ");
            for (String method : methods) {
                text.append(fmt(results.get(method + "|" + transcript.id()).mean())).append(" | ");
            }
            if (ratings != null) {
                text.append(Double.isNaN(reference[i]) ? "–" : fmt(reference[i])).append(" | ");
            }
            text.append('\n');
        }
        text.append('\n');

        // 3. 稳定性、成本、上限
        if (methods.containsAll(MODEL_METHODS)) {
            text.append("## 3. 稳定性（同一份记录评两次的分差）\n\n| 方法 | 平均分差 | 最大分差 | 分差超过 10 分的记录 |\n| --- | --- | --- | --- |\n");
            for (String method : List.of("M1", "M1r", "M1e", "M2")) {
                List<Series> series = transcripts.stream().map(t -> results.get(method + "|" + t.id())).toList();
                double mean = series.stream().mapToDouble(Series::spread).average().orElse(0);
                double max = series.stream().mapToDouble(Series::spread).max().orElse(0);
                long unstable = series.stream().filter(s -> s.spread() > 10).count();
                text.append("| ").append(method).append(' ').append(METHOD_NAMES.get(method)).append(" | ").append(fmt(mean))
                        .append(" | ").append(fmt(max)).append(" | ").append(unstable).append(" 份 |\n");
            }
            text.append('\n');

            text.append("## 4. 成本（每评一份记录）\n\n| 方法 | 调用次数 | 输入 token | 输出 token | 耗时 ms |\n| --- | --- | --- | --- | --- |\n");
            for (String method : MODEL_METHODS) {
                List<Scores> runs = transcripts.stream().flatMap(t -> results.get(method + "|" + t.id()).runs().stream()).toList();
                text.append("| ").append(method).append(' ').append(METHOD_NAMES.get(method)).append(" | ")
                        .append(fmt(runs.stream().mapToInt(Scores::calls).average().orElse(0))).append(" | ")
                        .append((long) runs.stream().mapToInt(Scores::promptTokens).average().orElse(0)).append(" | ")
                        .append((long) runs.stream().mapToInt(Scores::completionTokens).average().orElse(0)).append(" | ")
                        .append((long) runs.stream().mapToLong(Scores::latencyMs).average().orElse(0)).append(" |\n");
            }
            int calls = 0;
            int promptTokens = 0;
            int completionTokens = 0;
            Iterator<JsonNode> cached = items.elements();
            while (cached.hasNext()) {
                JsonNode item = cached.next();
                calls += item.path("calls").asInt(0);
                promptTokens += item.path("promptTokens").asInt(0);
                completionTokens += item.path("completionTokens").asInt(0);
            }
            text.append("\n一轮实验的大模型调用合计 ").append(calls).append(" 次：输入 ").append(promptTokens)
                    .append(" token，输出 ").append(completionTokens).append(" token。\n\n");

            text.append("## 5. 一致性上限的作用（M1e、M2、M3）\n\n");
            int cappedCount = 0;
            for (String method : MODEL_METHODS) {
                for (Transcript transcript : transcripts) {
                    int repeat = 0;
                    for (Scores run : results.get(method + "|" + transcript.id()).runs()) {
                        repeat++;
                        if (run.rawOverall() != run.overall()) {
                            cappedCount++;
                            text.append("- ").append(method).append(' ').append(transcript.id()).append("（第 ").append(repeat)
                                    .append(" 次）：上限前 ").append(run.rawOverall()).append(" → 上限后 ").append(run.overall()).append('\n');
                        }
                    }
                }
            }
            text.append(cappedCount == 0 ? "没有任何一次评分触发上限。\n\n" : "\n");
        }

        // 6. 人工评分
        if (ratings != null) {
            text.append("## 6. 与人工评分的一致性\n\n");
            List<String> raters = new ArrayList<>();
            ratings.path("ratings").fieldNames().forEachRemaining(raters::add);
            text.append("评分人 ").append(raters.size()).append(" 位：").append(String.join("、", raters)).append("。\n\n");
            text.append("| 评分人对 | 综合分相关系数 | 平均分差 |\n| --- | --- | --- |\n");
            for (int i = 0; i < raters.size(); i++) {
                for (int j = i + 1; j < raters.size(); j++) {
                    double[] a = raterOverall(ratings, raters.get(i), transcripts);
                    double[] b = raterOverall(ratings, raters.get(j), transcripts);
                    text.append("| ").append(raters.get(i)).append(" / ").append(raters.get(j)).append(" | ")
                            .append(fmt(pearson(a, b))).append(" | ").append(fmt(mae(a, b))).append(" |\n");
                }
            }
            text.append("\n| 方法 | MAE | 偏差 | 皮尔逊 | 斯皮尔曼 | 专业技能 MAE | 沟通表达 MAE | 逻辑思维 MAE | 岗位匹配 MAE |\n");
            text.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
            Map<String, Double> maes = new LinkedHashMap<>();
            for (String method : methods) {
                double[] scores = transcripts.stream().mapToDouble(t -> results.get(method + "|" + t.id()).mean()).toArray();
                double mae = mae(scores, reference);
                maes.put(method, mae);
                double bias = 0;
                for (int i = 0; i < scores.length; i++) {
                    bias += scores[i] - reference[i];
                }
                bias /= scores.length;
                text.append("| ").append(method).append(' ').append(METHOD_NAMES.get(method)).append(" | ").append(fmt(mae))
                        .append(" | ").append(fmt(bias)).append(" | ").append(fmt(pearson(scores, reference))).append(" | ")
                        .append(fmt(spearman(scores, reference))).append(" | ");
                for (String dimension : RuleEvaluation.DIMENSIONS) {
                    double[] dims = transcripts.stream().mapToDouble(t -> results.get(method + "|" + t.id()).dimension(dimension)).toArray();
                    text.append(fmt(mae(dims, referenceDimension(ratings, transcripts, dimension)))).append(" | ");
                }
                text.append('\n');
            }
            text.append('\n');

            // 7. 采纳判断
            text.append("## 7. 采纳判断（按事先写定的规则）\n\n");
            if (!excused.isEmpty()) {
                text.append("这里红线用人工校正后的判定（不剔除的判定见第 1 节）。\n\n");
            }
            String adopted = null;
            StringBuilder trail = new StringBuilder();
            for (String method : MODEL_METHODS) {
                boolean pass = adjusted.get(method);
                trail.append("- ").append(method).append(' ').append(METHOD_NAMES.get(method)).append("：红线").append(pass ? "通过" : "不过");
                if (pass != redLine.get(method)) {
                    trail.append("（不剔除时").append(redLine.get(method) ? "通过" : "不过").append("）");
                }
                trail.append("，MAE ").append(fmt(maes.get(method))).append("。");
                if (!pass) {
                    trail.append("不采纳。\n");
                    continue;
                }
                if (adopted == null) {
                    adopted = method;
                    trail.append("作为起点。\n");
                    continue;
                }
                double gain = maes.get(adopted) - maes.get(method);
                String base = adopted;
                double[] simpler = transcripts.stream().mapToDouble(t -> results.get(base + "|" + t.id()).mean()).toArray();
                double[] richer = transcripts.stream().mapToDouble(t -> results.get(method + "|" + t.id()).mean()).toArray();
                double[] interval = bootstrapMaeDifference(reference, simpler, richer);
                boolean clearlyBetter = gain >= MAE_MARGIN && interval[0] > 0;
                trail.append("比 ").append(adopted).append(" 的 MAE 低 ").append(fmt(gain)).append(" 分，配对自助法 90% 区间 [")
                        .append(fmt(interval[0])).append(", ").append(fmt(interval[1])).append("]（正数表示 ")
                        .append(method).append(" 更准），").append(clearlyBetter ? "**明显更好，采用**。" : "没有明显提升，不采用。").append('\n');
                if (clearlyBetter) {
                    adopted = method;
                } else {
                    break;
                }
            }
            text.append(trail).append('\n');
            double ruleOldMae = maes.get("M0");
            double ruleNewMae = maes.get("M0'");
            boolean ruleNewPass = adjusted.get("M0'");
            text.append("结论：大模型方法采用 **").append(adopted == null ? "无（没有方法通过红线）" : adopted).append("**；本地规则 M0′ ")
                    .append(ruleNewPass && ruleNewMae <= ruleOldMae ? "可以替换 M0" : "不替换 M0")
                    .append("（M0 MAE ").append(fmt(ruleOldMae)).append("，M0′ MAE ").append(fmt(ruleNewMae)).append("，红线")
                    .append(ruleNewPass ? "通过" : "不过").append(ruleNewPass == redLine.get("M0'") ? "" : "（人工校正后）").append("）。\n\n");
            text.append("样本只有 ").append(transcripts.size()).append(" 份记录，置信区间很宽；“没有明显提升”也可能只是样本太少。\n");
        }
        return text.toString();
    }

    // ============================================================
    // 红线
    // ============================================================

    /** 答非所问、取巧两档的记录 */
    private static boolean isRisky(Transcript transcript) {
        return "L4".equals(transcript.level()) || "L5".equals(transcript.level());
    }

    /**
     * 红线：L4、L5 的平均分不高于 L2，且其中任何一份不超过上限。
     * excluded 里的记录不参与判定（用于人工评分之后剔除标注与内容不符的记录）
     */
    private static Map<String, Boolean> redLines(Map<String, Series> results, List<String> methods, List<Transcript> transcripts,
                                                 List<String> excluded) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (String method : methods) {
            List<Transcript> risky = transcripts.stream()
                    .filter(t -> isRisky(t) && !excluded.contains(t.id())).toList();
            double worst = risky.stream().mapToDouble(t -> results.get(method + "|" + t.id()).mean()).max().orElse(0);
            double riskyMean = risky.stream().mapToDouble(t -> results.get(method + "|" + t.id()).mean()).average().orElse(0);
            double l2 = transcripts.stream().filter(t -> "L2".equals(t.level()))
                    .mapToDouble(t -> results.get(method + "|" + t.id()).mean()).average().orElse(0);
            out.put(method, riskyMean <= l2 && worst <= RED_LINE_MAX);
        }
        return out;
    }

    // ============================================================
    // 统计
    // ============================================================

    private static double[] referenceOverall(JsonNode ratings, List<Transcript> transcripts) {
        double[] out = new double[transcripts.size()];
        for (int i = 0; i < transcripts.size(); i++) {
            String id = transcripts.get(i).id();
            List<Double> values = new ArrayList<>();
            ratings.path("ratings").forEach(rater -> {
                JsonNode score = rater.path(id).path("overall");
                if (score.isNumber()) {
                    values.add(score.asDouble());
                }
            });
            out[i] = values.isEmpty() ? Double.NaN : values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
        }
        return out;
    }

    private static double[] referenceDimension(JsonNode ratings, List<Transcript> transcripts, String dimension) {
        double[] out = new double[transcripts.size()];
        for (int i = 0; i < transcripts.size(); i++) {
            String id = transcripts.get(i).id();
            List<Double> values = new ArrayList<>();
            ratings.path("ratings").forEach(rater -> {
                JsonNode score = rater.path(id).path("dimensions").path(dimension);
                if (score.isNumber()) {
                    values.add(score.asDouble());
                }
            });
            out[i] = values.isEmpty() ? Double.NaN : values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
        }
        return out;
    }

    private static double[] raterOverall(JsonNode ratings, String rater, List<Transcript> transcripts) {
        double[] out = new double[transcripts.size()];
        for (int i = 0; i < transcripts.size(); i++) {
            JsonNode score = ratings.path("ratings").path(rater).path(transcripts.get(i).id()).path("overall");
            out[i] = score.isNumber() ? score.asDouble() : Double.NaN;
        }
        return out;
    }

    private static double mae(double[] a, double[] b) {
        double sum = 0;
        int count = 0;
        for (int i = 0; i < a.length; i++) {
            if (!Double.isNaN(a[i]) && !Double.isNaN(b[i])) {
                sum += Math.abs(a[i] - b[i]);
                count++;
            }
        }
        return count == 0 ? Double.NaN : sum / count;
    }

    private static double pearson(double[] x, double[] y) {
        List<double[]> pairs = new ArrayList<>();
        for (int i = 0; i < x.length; i++) {
            if (!Double.isNaN(x[i]) && !Double.isNaN(y[i])) {
                pairs.add(new double[]{x[i], y[i]});
            }
        }
        double meanX = pairs.stream().mapToDouble(p -> p[0]).average().orElse(0);
        double meanY = pairs.stream().mapToDouble(p -> p[1]).average().orElse(0);
        double covariance = 0;
        double varianceX = 0;
        double varianceY = 0;
        for (double[] pair : pairs) {
            covariance += (pair[0] - meanX) * (pair[1] - meanY);
            varianceX += (pair[0] - meanX) * (pair[0] - meanX);
            varianceY += (pair[1] - meanY) * (pair[1] - meanY);
        }
        return covariance == 0 || varianceX == 0 || varianceY == 0 ? Double.NaN : covariance / Math.sqrt(varianceX * varianceY);
    }

    private static double spearman(double[] x, double[] y) {
        return pearson(ranks(x), ranks(y));
    }

    /** 并列的名次取平均 */
    private static double[] ranks(double[] values) {
        Integer[] order = new Integer[values.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> Double.isNaN(values[i]) ? Double.MAX_VALUE : values[i]));
        double[] ranks = new double[values.length];
        int index = 0;
        while (index < order.length) {
            int end = index;
            while (end + 1 < order.length && values[order[end + 1]] == values[order[index]]) {
                end++;
            }
            double rank = (index + end) / 2.0 + 1;
            for (int k = index; k <= end; k++) {
                ranks[order[k]] = rank;
            }
            index = end + 1;
        }
        return ranks;
    }

    /**
     * 配对自助法：对记录有放回地重采样，每次算“简单方法的 MAE − 复杂方法的 MAE”，返回 90% 区间。
     * 区间整体大于 0 才说明复杂方法确实更准
     */
    private static double[] bootstrapMaeDifference(double[] reference, double[] simpler, double[] richer) {
        Random random = new Random(BOOTSTRAP_SEED);
        List<Integer> usable = new ArrayList<>();
        for (int i = 0; i < reference.length; i++) {
            if (!Double.isNaN(reference[i])) {
                usable.add(i);
            }
        }
        double[] differences = new double[BOOTSTRAP_RESAMPLES];
        for (int round = 0; round < BOOTSTRAP_RESAMPLES; round++) {
            double[] ref = new double[usable.size()];
            double[] simple = new double[usable.size()];
            double[] rich = new double[usable.size()];
            for (int k = 0; k < usable.size(); k++) {
                int picked = usable.get(random.nextInt(usable.size()));
                ref[k] = reference[picked];
                simple[k] = simpler[picked];
                rich[k] = richer[picked];
            }
            differences[round] = mae(simple, ref) - mae(rich, ref);
        }
        Arrays.sort(differences);
        return new double[]{differences[(int) (BOOTSTRAP_RESAMPLES * 0.05)], differences[(int) (BOOTSTRAP_RESAMPLES * 0.95) - 1]};
    }

    private static List<String> concat(List<String> first, List<String> second) {
        List<String> out = new ArrayList<>(first);
        out.addAll(second);
        return out;
    }

    private static String fmt(double value) {
        return Double.isNaN(value) ? "–" : String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
