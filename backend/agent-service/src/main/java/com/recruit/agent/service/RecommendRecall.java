package com.recruit.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.agent.client.EmbeddingClient;
import com.recruit.agent.embedding.CandidateEmbeddingText;
import com.recruit.agent.embedding.JobEmbeddingText;
import com.recruit.agent.entity.AiJobVector;
import com.recruit.agent.mapper.AiJobVectorMapper;
import com.recruit.agent.profile.ProfileNormalizer;
import com.recruit.agent.profile.SkillMatch;
import com.recruit.common.category.JobCategories;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 推荐召回：从全部在招岗位里先挑出少量相关的，再交给模型排序。
 *
 * <p>为什么要召回：原来的做法是把每个在招岗位都放进提示词，演示库有 400 多个岗位，一次推荐 5 万输入 token、
 * 3 秒多，岗位越多越贵，迟早超出上下文。
 *
 * <p>两步筛选，都在代码里做：
 * <ol>
 *   <li>按方向筛：候选人档案里的技能在词典里各有一个岗位方向，数得最多的就是他的方向；
 *       HR 选的职位类别（没选的按岗位技能推断）落在这些方向里的岗位优先。</li>
 *   <li>按相似度排：候选人和岗位各算一个向量，按余弦相似度取前 {@link #LIMIT} 个。岗位向量算过一次就缓存，
 *       岗位文本改了或换了模型才重算。</li>
 * </ol>
 * 没有配置向量化服务、或者调用失败时，退回到按技能重合度排序，推荐照样能用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendRecall {

    /** 最终交给模型（或规则）排序的岗位数 */
    public static final int LIMIT = 10;
    /** 参与向量排序的岗位数上限 */
    static final int POOL_SIZE = 60;
    static final String METHOD_VECTOR = "vector";
    static final String METHOD_RULE = "rule";

    /**
     * 召回结果。jobs 是交给排序的岗位；directions 是候选人的技能方向；
     * total 是在招岗位总数，pool 是进入向量排序的岗位数；method 是 vector 或 rule，note 说明没走向量的原因
     */
    public record Recall(List<Map<String, Object>> jobs, List<String> directions, int total, int pool,
                         String method, String note) {

        public Map<String, Object> summary() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("directions", directions);
            out.put("total", total);
            out.put("pool", pool);
            out.put("recalled", jobs.size());
            out.put("method", method);
            out.put("note", note);
            return out;
        }
    }

    private final EmbeddingClient embeddingClient;
    private final AiJobVectorMapper vectorMapper;
    private final ProfileNormalizer profiles;

    public Recall recall(Map<String, Object> candidate, List<Map<String, Object>> jobs) {
        return recall(candidate, jobs, LIMIT);
    }

    Recall recall(Map<String, Object> candidate, List<Map<String, Object>> jobs, int limit) {
        List<String> directions = directionsOf(candidate);
        // 候选池：方向内的岗位排前面，两拨各自按技能重合度从高到低；方向内不够时用别的方向的岗位补
        Map<Map<String, Object>, Integer> ruleScores = new HashMap<>();
        for (Map<String, Object> job : jobs) {
            ruleScores.put(job, SkillMatch.of(profiles, candidate, job).score());
        }
        Comparator<Map<String, Object>> byRule = Comparator.<Map<String, Object>>comparingInt(job -> ruleScores.get(job)).reversed();
        List<Map<String, Object>> inDirection = new ArrayList<>();
        List<Map<String, Object>> others = new ArrayList<>();
        for (Map<String, Object> job : jobs) {
            (directions.isEmpty() || directions.contains(categoryOf(job)) ? inDirection : others).add(job);
        }
        inDirection.sort(byRule);
        others.sort(byRule);
        List<Map<String, Object>> pool = new ArrayList<>(inDirection.subList(0, Math.min(POOL_SIZE, inDirection.size())));
        for (Map<String, Object> job : others) {
            if (pool.size() >= POOL_SIZE) {
                break;
            }
            pool.add(job);
        }
        if (!embeddingClient.enabled()) {
            return new Recall(ruleTop(pool, limit), directions, jobs.size(), pool.size(), METHOD_RULE, "未配置向量化服务，按技能重合度排序");
        }
        try {
            return vectorRecall(candidate, pool, directions, jobs.size(), limit);
        } catch (RuntimeException e) {
            // 召回是增强项：向量化服务出错不能让推荐整个失败
            log.warn("向量化失败，推荐召回改用技能重合度排序：{}", e.toString());
            return new Recall(ruleTop(pool, limit), directions, jobs.size(), pool.size(), METHOD_RULE, "向量化服务调用失败，按技能重合度排序");
        }
    }

    private Recall vectorRecall(Map<String, Object> candidate, List<Map<String, Object>> pool, List<String> directions,
                                int total, int limit) {
        String text = CandidateEmbeddingText.of(candidate);
        float[] candidateVector = text.isEmpty() ? null : embeddingClient.embed(List.of(text)).get(0);
        List<float[]> vectors = jobVectors(pool);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < pool.size(); i++) {
            order.add(i);
        }
        // 相似度相同的保持技能重合度的先后
        Map<Integer, Double> similarity = new HashMap<>();
        for (int i = 0; i < pool.size(); i++) {
            similarity.put(i, candidateVector == null ? Double.NEGATIVE_INFINITY : (double) cosine(candidateVector, vectors.get(i)));
        }
        order.sort(Comparator.comparingDouble((Integer i) -> similarity.get(i)).reversed());
        List<Map<String, Object>> recalled = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, order.size()); i++) {
            recalled.add(pool.get(order.get(i)));
        }
        return new Recall(recalled, directions, total, pool.size(), METHOD_VECTOR, null);
    }

    private static List<Map<String, Object>> ruleTop(List<Map<String, Object>> pool, int limit) {
        return new ArrayList<>(pool.subList(0, Math.min(limit, pool.size())));
    }

    /**
     * 候选池里每个岗位的向量。库里已有、模型和文本哈希都对得上的直接用；其余的现算并写回。
     * 文本为空的岗位没有向量，调用方按相似度最低处理
     */
    List<float[]> jobVectors(List<Map<String, Object>> jobs) {
        Map<Long, AiJobVector> cached = new HashMap<>();
        List<Long> ids = jobs.stream().map(RecommendRecall::jobId).toList();
        if (!ids.isEmpty()) {
            for (AiJobVector row : vectorMapper.selectList(new LambdaQueryWrapper<AiJobVector>().in(AiJobVector::getJobId, ids))) {
                cached.put(row.getJobId(), row);
            }
        }
        String model = embeddingClient.model();
        List<float[]> vectors = new ArrayList<>(Collections.nCopies(jobs.size(), null));
        List<String> texts = new ArrayList<>();
        List<Integer> pending = new ArrayList<>();
        for (int i = 0; i < jobs.size(); i++) {
            String text = jobText(jobs.get(i));
            AiJobVector row = cached.get(jobId(jobs.get(i)));
            if (text.isBlank()) {
                continue;
            }
            if (row != null && model.equals(row.getModel()) && hash(text).equals(row.getTextHash()) && row.getVector() != null) {
                vectors.set(i, decode(row.getVector()));
            } else {
                pending.add(i);
                texts.add(text);
            }
        }
        if (!texts.isEmpty()) {
            List<float[]> fresh = embeddingClient.embed(texts);
            for (int k = 0; k < pending.size() && k < fresh.size(); k++) {
                int i = pending.get(k);
                vectors.set(i, fresh.get(k));
                AiJobVector row = new AiJobVector();
                row.setJobId(jobId(jobs.get(i)));
                row.setModel(model);
                row.setTextHash(hash(texts.get(k)));
                row.setDimensions(fresh.get(k).length);
                row.setVector(encode(fresh.get(k)));
                vectorMapper.upsert(row);
            }
        }
        return vectors;
    }

    /** 候选人的技能方向：数得最多的为主方向，和主方向只差一项技能的方向也算，最多 3 个 */
    List<String> directionsOf(Map<String, Object> candidate) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String skill : profiles.skills(candidate.get("skills"))) {
            String category = JobCategories.ofRole(profiles.dictionary().roleOf(skill));
            if (!category.isEmpty()) {
                counts.merge(category, 1, Integer::sum);
            }
        }
        int top = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return counts.entrySet().stream()
                .filter(entry -> entry.getValue() >= Math.max(1, top - 1))
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(3)
                .map(Map.Entry::getKey)
                .toList();
    }

    /** 岗位的类别：HR 选的优先；没选或选得不对时，按岗位技能在词典里的方向推断 */
    String categoryOf(Map<String, Object> job) {
        String chosen = JobCategories.normalize(job.get("category") == null ? null : String.valueOf(job.get("category")));
        if (!chosen.isEmpty()) {
            return chosen;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String skill : profiles.skills(job.get("skills"))) {
            String category = JobCategories.ofRole(profiles.dictionary().roleOf(skill));
            if (!category.isEmpty()) {
                counts.merge(category, 1, Integer::sum);
            }
        }
        return counts.entrySet().stream()
                .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).orElse("");
    }

    static String jobText(Map<String, Object> job) {
        return JobEmbeddingText.of(text(job.get("title")), text(job.get("skills")), text(job.get("description")),
                text(job.get("requirements")));
    }

    private static String text(Object value) {
        if (value instanceof List<?> list) {
            return String.join(",", list.stream().map(String::valueOf).toList());
        }
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static Long jobId(Map<String, Object> job) {
        return job.get("id") instanceof Number n ? n.longValue() : 0L;
    }

    static double cosine(float[] a, float[] b) {
        if (b == null || a.length != b.length) {
            return -1;
        }
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        return normA == 0 || normB == 0 ? 0 : dot / Math.sqrt(normA * normB);
    }

    static String encode(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(Float.BYTES * vector.length);
        for (float value : vector) {
            buffer.putFloat(value);
        }
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    static float[] decode(String text) {
        byte[] bytes = Base64.getDecoder().decode(text);
        if (bytes.length % Float.BYTES != 0) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        float[] vector = new float[bytes.length / Float.BYTES];
        for (int i = 0; i < vector.length; i++) {
            vector[i] = buffer.getFloat();
        }
        return vector;
    }

    static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
