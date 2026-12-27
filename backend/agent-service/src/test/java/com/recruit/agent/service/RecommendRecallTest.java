package com.recruit.agent.service;

import com.recruit.agent.client.EmbeddingClient;
import com.recruit.agent.entity.AiJobVector;
import com.recruit.agent.mapper.AiJobVectorMapper;
import com.recruit.agent.profile.ProfileNormalizer;
import com.recruit.agent.profile.SkillDictionary;
import com.recruit.agent.service.RecommendRecall.Recall;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 推荐召回：先按技能方向筛，再按向量相似度排；没有向量服务或调用失败时退回技能重合度
 */
class RecommendRecallTest {

    private final EmbeddingClient embeddingClient = mock(EmbeddingClient.class);
    private final AiJobVectorMapper vectorMapper = mock(AiJobVectorMapper.class);
    private final ProfileNormalizer profiles = new ProfileNormalizer(new SkillDictionary());
    private final RecommendRecall recall = new RecommendRecall(embeddingClient, vectorMapper, profiles);

    private static Map<String, Object> profile(String... skills) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("skills", List.of(skills));
        profile.put("city", "北京");
        return profile;
    }

    private static Map<String, Object> job(long id, String title, String category, String skills) {
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("id", id);
        job.put("title", title);
        job.put("category", category);
        job.put("skills", skills);
        job.put("description", "负责相关系统的开发");
        job.put("requirements", "本科");
        job.put("city", "上海");
        return job;
    }

    private static List<Object> ids(Recall result) {
        return result.jobs().stream().map(job -> job.get("id")).toList();
    }

    /** 向量由文本决定：候选人文本以“技能”开头；岗位看标题 */
    private static float[] vectorOf(String text) {
        if (text.startsWith("技能") || text.startsWith("岗位名称：Java 好")) {
            return new float[]{1, 0};
        }
        if (text.startsWith("岗位名称：Java 差")) {
            return new float[]{0.6f, 0.8f};
        }
        return new float[]{0, 1};
    }

    private void vectorsFollowTheText() {
        when(embeddingClient.enabled()).thenReturn(true);
        when(embeddingClient.model()).thenReturn("embed-test");
        when(embeddingClient.embed(anyList())).thenAnswer(invocation -> {
            List<String> texts = invocation.getArgument(0);
            List<float[]> out = new ArrayList<>();
            for (String text : texts) {
                out.add(vectorOf(text));
            }
            return out;
        });
    }

    /** 把 upsert 进来的向量行记下来，之后的查询就返回它们 */
    private List<AiJobVector> storeUpserts() {
        List<AiJobVector> rows = new ArrayList<>();
        when(vectorMapper.upsert(any())).thenAnswer(invocation -> {
            rows.add(invocation.getArgument(0));
            return 1;
        });
        when(vectorMapper.selectList(any())).thenAnswer(invocation -> new ArrayList<>(rows));
        return rows;
    }

    @Test
    void directionsComeFromTheSkillsWithTheStrongestOneFirst() {
        assertEquals(List.of("前端开发"), recall.directionsOf(profile("Vue", "React", "JavaScript", "Webpack")),
                "技能全在前端方向");
        // 后端 3 项、运维 1 项、算法 1 项：只差主方向一项以内的才算，所以只剩后端
        assertEquals(List.of("后端开发"), recall.directionsOf(profile("Java", "Spring Boot", "MySQL", "Redis", "Kubernetes", "PyTorch")));
        // 后端 2 项、前端 1 项、算法 1 项、运维 1 项：都只差一项，按项数和名称排序后最多 3 个
        assertEquals(List.of("后端开发", "前端开发", "算法"),
                recall.directionsOf(profile("JavaScript", "Spring Boot", "MySQL", "Kubernetes", "Machine Learning")));
        assertEquals(List.of(), recall.directionsOf(profile("英语", "驾驶")), "词典里没有的技能推不出方向");
    }

    @Test
    void theCategoryChosenByHrWinsAndIsOtherwiseDerivedFromTheSkills() {
        assertEquals("测试", recall.categoryOf(job(1, "Java 开发", "测试", "Java,Spring Boot")), "HR 选的类别优先");
        assertEquals("后端开发", recall.categoryOf(job(2, "Java 开发", null, "Spring Boot,MySQL")));
        assertEquals("后端开发", recall.categoryOf(job(3, "Java 开发", "随便写的", "Spring Boot,MySQL")), "不在列表里的类别不算选了");
        assertEquals("", recall.categoryOf(job(4, "销售经理", "", "沟通能力,抗压能力")));
    }

    @Test
    void withoutEmbeddingJobsInTheCandidatesDirectionComeFirstOrderedBySkillOverlap() {
        Map<String, Object> candidate = profile("Java", "Spring Boot", "MySQL");
        List<Map<String, Object>> jobs = List.of(
                job(1, "前端", "前端开发", "Vue,JavaScript"),
                job(2, "Java 差", "后端开发", "Java,RabbitMQ,Zookeeper"),
                job(3, "Java 好", "后端开发", "Java,Spring Boot,MySQL,RocketMQ"),
                job(4, "测试", "测试", "Java,Selenium,JMeter"));

        Recall result = recall.recall(candidate, jobs, 2);

        assertEquals(List.of("后端开发"), result.directions());
        assertEquals(List.of(3L, 2L), ids(result), "方向内的两个岗位，技能重合多的在前");
        assertEquals("rule", result.method());
        assertEquals(4, result.total());
        assertEquals(4, result.pool());
        assertTrue(String.valueOf(result.note()).contains("未配置向量化服务"));
        verify(embeddingClient, never()).embed(anyList());

        // 方向内只有 2 个、要 3 个：用别的方向的岗位按技能重合度补
        assertEquals(List.of(3L, 2L, 4L), ids(recall.recall(candidate, jobs, 3)), "测试岗有 Java，排在纯前端岗前面");
    }

    @Test
    void vectorsRankThePoolAndJobVectorsAreReusedUntilTheJobChanges() {
        vectorsFollowTheText();
        List<AiJobVector> rows = storeUpserts();
        Map<String, Object> candidate = profile("Java");
        Map<String, Object> good = job(3, "Java 好", "后端开发", "Java,Spring Boot");
        Map<String, Object> far = job(2, "Java 差", "后端开发", "Java,RocketMQ");
        Map<String, Object> testing = job(1, "测试", "测试", "Selenium");

        Recall result = recall.recall(candidate, List.of(testing, far, good), 2);

        assertEquals("vector", result.method());
        assertNull(result.note());
        assertEquals(List.of(3L, 2L), ids(result), "和候选人向量最接近的岗位在前");
        assertEquals(3, result.pool(), "只有语言类技能推不出方向时，所有岗位都进候选池");
        assertEquals(3, rows.size(), "三个岗位的向量都写进了缓存");
        assertEquals("embed-test", rows.get(0).getModel());
        assertEquals(2, rows.get(0).getDimensions());

        // 再召回一次：岗位向量直接用缓存，向量化服务只算候选人这一条
        org.mockito.Mockito.clearInvocations(embeddingClient);
        recall.recall(candidate, List.of(testing, far, good), 2);
        ArgumentCaptor<List<String>> texts = ArgumentCaptor.forClass(List.class);
        verify(embeddingClient, times(1)).embed(texts.capture());
        assertEquals(1, texts.getValue().size(), "只有候选人文本需要现算");
        assertTrue(texts.getValue().get(0).startsWith("技能：Java"), texts.getValue().get(0));

        // 岗位改了名字：文本哈希对不上，这个岗位重新向量化（候选人一条、改过的岗位一条，分两次请求）
        org.mockito.Mockito.clearInvocations(embeddingClient);
        Map<String, Object> renamed = job(3, "Java 更好", "后端开发", "Java,Spring Boot");
        recall.recall(candidate, List.of(far, renamed), 2);
        ArgumentCaptor<List<String>> again = ArgumentCaptor.forClass(List.class);
        verify(embeddingClient, times(2)).embed(again.capture());
        List<List<String>> requests = again.getAllValues();
        assertEquals(1, requests.get(0).size());
        assertEquals(List.of("岗位名称：Java 更好\n技能要求：Java,Spring Boot\n岗位职责：负责相关系统的开发\n任职要求：本科"), requests.get(1),
                "没改的岗位不重算");

        // 换了向量化模型：缓存向量的含义变了，两个岗位全部重算
        org.mockito.Mockito.clearInvocations(embeddingClient);
        when(embeddingClient.model()).thenReturn("embed-v2");
        recall.recall(candidate, List.of(far, renamed), 2);
        ArgumentCaptor<List<String>> all = ArgumentCaptor.forClass(List.class);
        verify(embeddingClient, times(2)).embed(all.capture());
        assertEquals(2, all.getAllValues().get(1).size());
    }

    @Test
    void anEmbeddingFailureFallsBackToSkillOverlapInsteadOfFailingTheRecommendation() {
        when(embeddingClient.enabled()).thenReturn(true);
        when(embeddingClient.model()).thenReturn("embed-test");
        when(embeddingClient.embed(anyList())).thenThrow(new IllegalStateException("向量化服务调用失败：HTTP 500"));

        Recall result = recall.recall(profile("Java"), List.of(
                job(2, "Java 差", "后端开发", "Java,RocketMQ"),
                job(3, "Java 好", "后端开发", "Java")), 1);

        assertEquals("rule", result.method());
        assertEquals(List.of(3L), ids(result));
        assertTrue(String.valueOf(result.note()).contains("向量化服务调用失败"));
    }

    @Test
    void vectorsRoundTripAndCosineIsComputedCorrectly() {
        float[] vector = {0.5f, -1.25f, 3f, 0f};
        assertArrayEquals(vector, RecommendRecall.decode(RecommendRecall.encode(vector)));
        assertEquals(1.0, RecommendRecall.cosine(new float[]{1, 0}, new float[]{2, 0}), 1e-6);
        assertEquals(0.0, RecommendRecall.cosine(new float[]{1, 0}, new float[]{0, 1}), 1e-6);
        assertEquals(-1.0, RecommendRecall.cosine(new float[]{1, 0}, null), 1e-6, "没有向量的岗位排在最后");
        assertEquals(-1.0, RecommendRecall.cosine(new float[]{1, 0}, new float[]{1, 0, 0}), 1e-6, "维度对不上不能比");
    }
}
