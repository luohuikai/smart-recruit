package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.biz.cache.ResultCache;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.entity.SeekerProfile;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.mapper.SeekerProfileMapper;
import com.recruit.biz.util.AiResults;
import com.recruit.biz.util.CandidateProfiles;
import com.recruit.common.auth.UserContext;
import com.recruit.common.cache.CacheKeys;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 岗位智能推荐 & 简历岗位智能匹配（Feign 调用 agent-service）。
 *
 * 两个结果都在 Redis 里缓存 30 分钟（{@link ResultCache}）：
 * - 推荐结果按求职者存。一次推荐要几秒钟、一次大模型调用，回一趟首页不该每次重算；简历或档案一变就清掉
 *   （见 ResumeService 和 user-service 的 ProfileService），页面上有“换一批”可以主动重算。
 *   命中缓存时仍然核对一遍：推荐过的岗位还要在招，标题、薪资这些用现在的岗位信息展示。
 * - 匹配分按“简历 + 岗位”存，简历重新解析时清掉；岗位改过（updated_at 变了）就当没算过。
 * Redis 不可用时都不缓存，功能照常可用，只是每次都重新算。
 */
@Service
@RequiredArgsConstructor
public class RecommendationService {

    /** 推荐结果是什么时候生成的（毫秒时间戳），页面据此显示“几分钟前生成” */
    public static final String GENERATED_AT = "generatedAt";
    /** 这次是不是直接取的缓存 */
    public static final String CACHED = "cached";

    private final JobMapper jobMapper;
    private final ResumeMapper resumeMapper;
    private final SeekerProfileMapper seekerProfileMapper;
    private final AgentFeignClient agentFeignClient;
    private final ResultCache cache;

    /**
     * 岗位智能推荐：根据求职者默认简历（或档案）为已发布岗位打分排序。
     * refresh 为 true（用户点了“换一批”）时不读缓存，重新算一遍
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> recommend(boolean refresh) {
        Long seekerId = UserContext.userId();
        String cacheKey = CacheKeys.recommend(seekerId);
        if (refresh) {
            cache.evict(cacheKey);
        } else {
            Map<String, Object> cached = stillValid(cache.get(cacheKey));
            if (cached != null) {
                return cached;
            }
        }
        Map<String, Object> profile = resolveProfile(seekerId);
        if (profile == null) {
            throw new BusinessException(400, "请先上传简历或完善个人档案后再使用智能推荐");
        }
        List<Job> jobs = jobMapper.selectList(new LambdaQueryWrapper<Job>().eq(Job::getStatus, "PUBLISHED"));
        Map<String, Object> result = new LinkedHashMap<>();
        if (jobs.isEmpty()) {
            result.put("items", new ArrayList<>());
            return result;
        }
        Map<Long, Job> jobMap = new LinkedHashMap<>();
        List<Map<String, Object>> jobBriefs = new ArrayList<>();
        for (Job job : jobs) {
            jobMap.put(job.getId(), job);
            Map<String, Object> brief = new LinkedHashMap<>();
            brief.put("id", job.getId());
            brief.put("title", job.getTitle());
            brief.put("category", job.getCategory());
            brief.put("city", job.getCity());
            brief.put("salaryMin", job.getSalaryMin());
            brief.put("salaryMax", job.getSalaryMax());
            brief.put("educationReq", job.getEducationReq());
            brief.put("experienceReq", job.getExperienceReq());
            brief.put("skills", job.getSkills());
            brief.put("description", job.getDescription());
            brief.put("requirements", job.getRequirements());
            jobBriefs.add(brief);
        }
        // 全部在招岗位都发给 agent-service，由它先召回再交给模型排序；返回里带召回的说明
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("profile", profile);
        body.put("jobs", jobBriefs);
        Result<Map<String, Object>> feign = agentFeignClient.recommend(body);
        if (feign == null || feign.getCode() != 200 || feign.getData() == null) {
            throw new BusinessException(500, "智能推荐服务暂不可用");
        }
        List<Map<String, Object>> items = feign.getData().get("items") instanceof List
                ? (List<Map<String, Object>>) feign.getData().get("items") : List.of();
        // 推荐来自大模型还是本地规则，原样带给前端；没有 Key 时页面不会再写成“由大模型推荐”
        if (feign.getData().get(AiResults.META_KEY) instanceof Map<?, ?> meta) {
            result.put(AiResults.META_KEY, meta);
        }
        if (feign.getData().get("recall") instanceof Map<?, ?> recall) {
            result.put("recall", recall);
        }
        List<Map<String, Object>> enriched = new ArrayList<>();
        for (Map<String, Object> item : items) {
            Long jobId = item.get("jobId") instanceof Number n ? n.longValue() : null;
            Job job = jobId == null ? null : jobMap.get(jobId);
            if (job == null) {
                continue;
            }
            enriched.add(view(job, item.get("score"), item.get("reason")));
        }
        result.put("items", enriched);
        result.put(GENERATED_AT, System.currentTimeMillis());
        result.put(CACHED, false);
        // 没有可推荐的岗位时不缓存：否则新发布的岗位要等半小时才出现在推荐里
        if (!enriched.isEmpty()) {
            cache.put(cacheKey, result, CacheKeys.AI_RESULT_TTL);
        }
        return result;
    }

    /**
     * 缓存的推荐还能不能用：里面的岗位还要在招，在招的用现在的岗位信息重新拼一遍（标题、薪资可能改过）。
     * 推荐过的岗位都下架了就返回 null，重新推荐
     */
    private Map<String, Object> stillValid(Map<String, Object> cached) {
        if (cached == null || !(cached.get("items") instanceof List<?> items) || items.isEmpty()) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (Object item : items) {
            if (item instanceof Map<?, ?> map && map.get("jobId") instanceof Number n) {
                ids.add(n.longValue());
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        Map<Long, Job> published = new HashMap<>();
        for (Job job : jobMapper.selectList(new LambdaQueryWrapper<Job>().in(Job::getId, ids).eq(Job::getStatus, "PUBLISHED"))) {
            published.put(job.getId(), job);
        }
        List<Map<String, Object>> fresh = new ArrayList<>();
        for (Object item : items) {
            if (item instanceof Map<?, ?> map && map.get("jobId") instanceof Number n && published.containsKey(n.longValue())) {
                fresh.add(view(published.get(n.longValue()), map.get("score"), map.get("reason")));
            }
        }
        if (fresh.isEmpty()) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        if (cached.get(AiResults.META_KEY) instanceof Map<?, ?> meta) {
            result.put(AiResults.META_KEY, meta);
        }
        if (cached.get("recall") instanceof Map<?, ?> recall) {
            result.put("recall", recall);
        }
        result.put("items", fresh);
        result.put(GENERATED_AT, cached.get(GENERATED_AT) instanceof Number n ? n.longValue() : System.currentTimeMillis());
        result.put(CACHED, true);
        return result;
    }

    /** 推荐项：模型给的排序和理由，加上岗位自己的信息 */
    private static Map<String, Object> view(Job job, Object score, Object reason) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("jobId", job.getId());
        vo.put("title", job.getTitle());
        vo.put("city", job.getCity());
        vo.put("salaryMin", job.getSalaryMin());
        vo.put("salaryMax", job.getSalaryMax());
        vo.put("jobType", job.getJobType());
        vo.put("educationReq", job.getEducationReq());
        vo.put("experienceReq", job.getExperienceReq());
        vo.put("skills", job.getSkills());
        vo.put("score", score);
        vo.put("reason", reason);
        return vo;
    }

    /**
     * 简历与岗位智能匹配（求职者在岗位详情页点击"智能匹配"）。
     * 同一份简历对同一个岗位 30 分钟内不重算；岗位改过就重新算
     */
    public Map<String, Object> match(Long jobId, Long resumeId) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        Resume resume = resumeMapper.selectById(resumeId);
        if (resume == null || !resume.getSeekerId().equals(UserContext.userId())) {
            throw new BusinessException(400, "简历不存在或不属于当前用户");
        }
        String hashKey = CacheKeys.match(resumeId);
        String field = CacheKeys.matchField(jobId, version(job));
        Map<String, Object> cached = cache.getFromHash(hashKey, field);
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        // 只用这份简历的解析结果，不再退回到别的简历或原文：用户选了哪份简历，就按哪份算
        Map<String, Object> profile = CandidateProfiles.of(resume);
        if (profile == null) {
            throw new BusinessException(400, "简历尚未解析成功，请先在简历页重新解析");
        }
        Map<String, Object> jobInfo = new LinkedHashMap<>();
        jobInfo.put("title", job.getTitle());
        jobInfo.put("city", job.getCity());
        jobInfo.put("educationReq", job.getEducationReq());
        jobInfo.put("experienceReq", job.getExperienceReq());
        jobInfo.put("skills", job.getSkills());
        jobInfo.put("description", job.getDescription());
        jobInfo.put("requirements", job.getRequirements());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("profile", profile);
        body.put("job", jobInfo);
        body.put("refId", jobId);
        Result<Map<String, Object>> feign = agentFeignClient.match(body);
        if (feign == null || feign.getCode() != 200 || feign.getData() == null) {
            throw new BusinessException(500, "智能匹配服务暂不可用");
        }
        cache.putToHash(hashKey, field, feign.getData(), CacheKeys.AI_RESULT_TTL);
        return feign.getData();
    }

    /** 岗位的版本：用修改时间。没改过内容的岗位版本不变，匹配分可以沿用 */
    static long version(Job job) {
        return job.getUpdatedAt() == null ? 0L : job.getUpdatedAt().atZone(ZoneId.systemDefault()).toInstant().getEpochSecond();
    }

    /**
     * 推荐用的候选人档案：优先默认简历的解析结果 -> 最新简历的 -> 求职者档案的结构化字段；都没有返回 null
     */
    private Map<String, Object> resolveProfile(Long seekerId) {
        Resume resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getSeekerId, seekerId).eq(Resume::getIsDefault, 1).last("LIMIT 1"));
        Map<String, Object> profile = CandidateProfiles.of(resume);
        if (profile == null) {
            resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                    .eq(Resume::getSeekerId, seekerId).orderByDesc(Resume::getId).last("LIMIT 1"));
            profile = CandidateProfiles.of(resume);
        }
        if (profile != null) {
            return profile;
        }
        return CandidateProfiles.of(seekerProfileMapper.selectOne(
                new LambdaQueryWrapper<SeekerProfile>().eq(SeekerProfile::getUserId, seekerId)));
    }
}
