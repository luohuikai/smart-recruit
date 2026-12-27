package com.recruit.biz.service;

import com.recruit.biz.cache.ResultCache;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.mapper.SeekerProfileMapper;
import com.recruit.common.auth.UserContext;
import com.recruit.common.cache.CacheKeys;
import com.recruit.common.result.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 岗位推荐：全部在招岗位连同类别交给 agent-service 去召回，召回的说明原样带回给页面；
 * 结果在 Redis 里缓存 30 分钟，命中时仍要核对岗位是否在招，简历变了或点了“换一批”就重算
 */
class RecommendationServiceTest {

    private static final long SEEKER = 7L;

    private final JobMapper jobMapper = mock(JobMapper.class);
    private final ResumeMapper resumeMapper = mock(ResumeMapper.class);
    private final SeekerProfileMapper seekerProfileMapper = mock(SeekerProfileMapper.class);
    private final AgentFeignClient agentFeignClient = mock(AgentFeignClient.class);
    private final ResultCache cache = mock(ResultCache.class);
    private final RecommendationService service = new RecommendationService(jobMapper, resumeMapper, seekerProfileMapper,
            agentFeignClient, cache);

    private static Job job(long id, String title, String category) {
        Job job = new Job();
        job.setId(id);
        job.setTitle(title);
        job.setCategory(category);
        job.setSkills("Java");
        job.setStatus("PUBLISHED");
        job.setUpdatedAt(LocalDateTime.of(2026, 12, 1, 0, 0));
        return job;
    }

    /** agent-service 给的一次推荐：岗位 1 得 90 分，岗位 2 得 80 分 */
    private void agentRecommendsBoth() {
        Map<String, Object> recall = Map.of("directions", List.of("后端开发"), "total", 2, "recalled", 2, "method", "rule");
        when(agentFeignClient.recommend(any())).thenReturn(Result.ok(new LinkedHashMap<>(Map.of(
                "items", List.of(Map.of("jobId", 1, "score", 90, "reason", "技能匹配 2/2"),
                        Map.of("jobId", 2, "score", 80, "reason", "技能匹配 1/2")),
                "recall", recall,
                "aiMeta", Map.of("source", "RULE")))));
    }

    @BeforeEach
    void seeker() {
        UserContext.set(new UserContext.LoginUser(SEEKER, "seeker", "SEEKER"));
        Resume resume = new Resume();
        resume.setParsedJson("{\"skills\":[\"Java\",\"Spring Boot\"]}");
        when(resumeMapper.selectOne(any())).thenReturn(resume);
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    @Test
    @SuppressWarnings("unchecked")
    void everyPublishedJobGoesOutWithItsCategoryAndTheRecallSummaryComesBack() {
        when(jobMapper.selectList(any())).thenReturn(List.of(job(1, "Java 后端", "后端开发"), job(2, "前端", null)));
        Map<String, Object> recall = Map.of("directions", List.of("后端开发"), "total", 2, "recalled", 1, "method", "rule");
        when(agentFeignClient.recommend(any())).thenReturn(Result.ok(new LinkedHashMap<>(Map.of(
                "items", List.of(Map.of("jobId", 1, "score", 90, "reason", "技能匹配 2/2")),
                "recall", recall,
                "aiMeta", Map.of("source", "RULE")))));

        Map<String, Object> result = service.recommend(false);

        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).recommend(body.capture());
        List<Map<String, Object>> briefs = (List<Map<String, Object>>) body.getValue().get("jobs");
        assertEquals(2, briefs.size(), "全部在招岗位都发给 agent-service，由它去召回");
        assertEquals("后端开发", briefs.get(0).get("category"));
        assertEquals(null, briefs.get(1).get("category"), "HR 没选类别的岗位原样传空");
        assertSame(recall, result.get("recall"), "召回的说明带回给页面");
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals("Java 后端", items.get(0).get("title"), "推荐项补上岗位信息");
        assertEquals(90, items.get(0).get("score"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFreshRecommendationIsCachedForThirtyMinutesWithItsTimestamp() {
        when(jobMapper.selectList(any())).thenReturn(List.of(job(1, "Java 后端", "后端开发")));
        agentRecommendsBoth();

        long before = System.currentTimeMillis();
        Map<String, Object> result = service.recommend(false);

        ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
        verify(cache).put(eq(CacheKeys.recommend(SEEKER)), saved.capture(), eq(CacheKeys.AI_RESULT_TTL));
        assertEquals(false, result.get(RecommendationService.CACHED));
        assertEquals(false, saved.getValue().get(RecommendationService.CACHED), "存进去的就是返回的那份，下次读出来原样给");
        long generatedAt = (Long) result.get(RecommendationService.GENERATED_AT);
        assertTrue(generatedAt >= before && generatedAt <= System.currentTimeMillis());
        assertEquals(generatedAt, saved.getValue().get(RecommendationService.GENERATED_AT));
        assertEquals(1, ((List<?>) saved.getValue().get("items")).size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCachedRecommendationIsReturnedWithoutCallingTheModelButWithCurrentJobInfo() {
        Map<String, Object> cached = new LinkedHashMap<>();
        cached.put("aiMeta", Map.of("source", "MODEL", "model", "glm-5.2"));
        cached.put("recall", Map.of("method", "vector"));
        cached.put("items", new ArrayList<>(List.of(
                Map.of("jobId", 1, "score", 90, "reason", "技能匹配", "title", "Java 后端（旧标题）"),
                Map.of("jobId", 2, "score", 80, "reason", "技能匹配", "title", "前端"))));
        cached.put(RecommendationService.GENERATED_AT, 1_700_000_000_000L);
        when(cache.get(CacheKeys.recommend(SEEKER))).thenReturn(cached);
        // 岗位 1 改了标题还在招；岗位 2 已经下架
        when(jobMapper.selectList(any())).thenReturn(List.of(job(1, "Java 后端（急招）", "后端开发")));

        Map<String, Object> result = service.recommend(false);

        verify(agentFeignClient, never()).recommend(any());
        verify(resumeMapper, never()).selectOne(any());
        assertEquals(true, result.get(RecommendationService.CACHED));
        assertEquals(1_700_000_000_000L, result.get(RecommendationService.GENERATED_AT), "生成时间还是原来那次");
        assertEquals(Map.of("source", "MODEL", "model", "glm-5.2"), result.get("aiMeta"));
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(1, items.size(), "已经下架的岗位不再给出来");
        assertEquals("Java 后端（急招）", items.get(0).get("title"), "标题、薪资这些用现在的岗位信息");
        assertEquals(90, items.get(0).get("score"), "分数和理由还是那次的");
        verify(cache, never()).put(anyString(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void whenEveryRecommendedJobIsClosedItRecommendsAgain() {
        Map<String, Object> cached = new LinkedHashMap<>();
        cached.put("items", List.of(Map.of("jobId", 2, "score", 80, "reason", "技能匹配")));
        when(cache.get(CacheKeys.recommend(SEEKER))).thenReturn(cached);
        when(jobMapper.selectList(any())).thenReturn(List.of(job(1, "Java 后端", "后端开发")));
        agentRecommendsBoth();

        Map<String, Object> result = service.recommend(false);

        assertEquals(false, result.get(RecommendationService.CACHED));
        assertEquals(1L, ((List<Map<String, Object>>) result.get("items")).get(0).get("jobId"));
    }

    @Test
    void refreshIgnoresTheCacheAndRecommendsAgain() {
        when(jobMapper.selectList(any())).thenReturn(List.of(job(1, "Java 后端", "后端开发")));
        agentRecommendsBoth();

        Map<String, Object> result = service.recommend(true);

        verify(cache).evict(CacheKeys.recommend(SEEKER));
        verify(cache, never()).get(anyString());
        verify(agentFeignClient, times(1)).recommend(any());
        assertEquals(false, result.get(RecommendationService.CACHED));
    }

    @Test
    void anEmptyRecommendationIsNotCachedSoNewJobsShowUpRightAway() {
        when(jobMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> result = service.recommend(false);

        assertEquals(List.of(), result.get("items"));
        verify(cache, never()).put(anyString(), any(), any());
        verify(agentFeignClient, never()).recommend(any());
    }

    @Test
    void theMatchScoreIsCachedPerResumeAndJobAndReused() {
        when(jobMapper.selectById(5L)).thenReturn(job(5, "Java 后端", "后端开发"));
        Resume resume = new Resume();
        resume.setId(9L);
        resume.setSeekerId(SEEKER);
        resume.setParsedJson("{\"skills\":[\"Java\"]}");
        when(resumeMapper.selectById(9L)).thenReturn(resume);
        Map<String, Object> fresh = Map.of("score", 88, "summary", "比较匹配", "aiMeta", Map.of("source", "MODEL"));
        when(agentFeignClient.match(any())).thenReturn(Result.ok(new LinkedHashMap<>(fresh)));
        String field = CacheKeys.matchField(5L, RecommendationService.version(job(5, "Java 后端", "后端开发")));

        Map<String, Object> first = service.match(5L, 9L);

        verify(cache).putToHash(CacheKeys.match(9L), field, first, CacheKeys.AI_RESULT_TTL);

        when(cache.getFromHash(CacheKeys.match(9L), field)).thenReturn(Map.of("score", 88, "summary", "比较匹配"));
        Map<String, Object> second = service.match(5L, 9L);

        assertEquals(88, second.get("score"));
        verify(agentFeignClient, times(1)).match(any());
    }

    /** 岗位改过（updated_at 变了）就是另一个字段，旧分数不会再被读到 */
    @Test
    void anEditedJobIsMatchedAgain() {
        Job job = job(5, "Java 后端", "后端开发");
        when(jobMapper.selectById(5L)).thenReturn(job);
        Resume resume = new Resume();
        resume.setId(9L);
        resume.setSeekerId(SEEKER);
        resume.setParsedJson("{\"skills\":[\"Java\"]}");
        when(resumeMapper.selectById(9L)).thenReturn(resume);
        when(agentFeignClient.match(any())).thenReturn(Result.ok(new LinkedHashMap<>(Map.of("score", 88))));
        long before = RecommendationService.version(job);

        service.match(5L, 9L);
        job.setUpdatedAt(job.getUpdatedAt().plusDays(1));
        service.match(5L, 9L);

        verify(cache).getFromHash(CacheKeys.match(9L), CacheKeys.matchField(5L, before));
        verify(cache).getFromHash(CacheKeys.match(9L), CacheKeys.matchField(5L, before + 86_400));
        verify(agentFeignClient, times(2)).match(any());
    }

    @Test
    void cacheKeysTellTheResumeAndTheJobVersionApart() {
        assertEquals("cache:recommend:7", CacheKeys.recommend(SEEKER));
        assertEquals("cache:match:9", CacheKeys.match(9L));
        assertEquals("5:1700000000", CacheKeys.matchField(5L, 1_700_000_000L));
        assertEquals("5:0", CacheKeys.matchField(5L, 0L));
    }
}
