package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.dto.JobRequest;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Company;
import com.recruit.biz.entity.Job;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.CompanyMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.util.CamelMapUtil;
import com.recruit.common.ai.AiSource;
import com.recruit.common.auth.UserContext;
import com.recruit.common.category.JobCategories;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.job.JobDetail;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 岗位发布管理服务
 */
@Service
@RequiredArgsConstructor
public class JobService {

    private static final Set<String> JOB_STATUS = Set.of("DRAFT", "PUBLISHED", "CLOSED");
    /** 岗位介绍的几列：只在详情页用，列表接口不带 */
    private static final List<String> DETAIL_KEYS = List.of(
            "highlightsJson", "keywordsJson", "lookingFor", "responsibilitiesJson", "detailSource");

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final ApplicationMapper applicationMapper;
    private final AgentFeignClient agentFeignClient;
    private final JobViewCounter viewCounter;

    /**
     * 求职者/公开岗位列表：关键字、城市、职位类别，加上筛选面板里的四个条件（学历 / 工作年限 / 薪资 / 公司性质），
     * 都可以同时生效。筛选值不认识直接报 400
     */
    public IPage<Map<String, Object>> publicPage(String keyword, String city, String category,
                                                 JobFilters.Selection selection, int page, int size) {
        IPage<Map<String, Object>> result = CamelMapUtil.camelPage(jobMapper.selectPublishedPage(
                new Page<>(page, size), keyword, city, category,
                selection.education(), selection.experience(), selection.salary(), selection.nature()));
        result.getRecords().forEach(job -> DETAIL_KEYS.forEach(job::remove));
        return result;
    }

    /** 筛选面板：当前关键字 / 城市 / 类别下，四个条件的每个选项各有多少在招岗位 */
    public Map<String, Object> filterPanel(String keyword, String city, String category) {
        return JobFilters.panel(jobMapper.selectFilterCounts(keyword, city, category));
    }

    /** “为你推荐”最多给几个同类岗位 */
    static final int SIMILAR_SIZE = 5;

    /**
     * 相似岗位：同职位的其它在招岗位里，按技能重合度从高到低取 5 个；同类的不够时用最近发布的补齐。
     * 这里不走大模型：类别和技能都是岗位自己的字段，按集合求交就够了（见系统设计说明 4.9 对召回的处理）
     */
    public List<Map<String, Object>> similar(Long id) {
        Job job = jobMapper.selectById(id);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        List<Map<String, Object>> picked = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        ids.add(id);
        if (StringUtils.hasText(job.getCategory())) {
            List<Map<String, Object>> same = CamelMapUtil.camelList(
                    jobMapper.selectSameCategory(id, job.getCategory(), job.getCity(), 30));
            List<String> skills = skills(job.getSkills());
            // 同城的、新的已经排在前面；技能重合多的排到最前面，重合度相同的保持原来的先后
            same.sort((a, b) -> Integer.compare(overlap(skills, skills((String) b.get("skills"))),
                    overlap(skills, skills((String) a.get("skills")))));
            for (Map<String, Object> item : same) {
                if (picked.size() >= SIMILAR_SIZE) {
                    break;
                }
                picked.add(item);
                ids.add(((Number) item.get("id")).longValue());
            }
        }
        if (picked.size() < SIMILAR_SIZE) {
            for (Map<String, Object> item : CamelMapUtil.camelList(
                    jobMapper.selectLatestPublished(id, SIMILAR_SIZE + ids.size()))) {
                if (picked.size() >= SIMILAR_SIZE) {
                    break;
                }
                if (ids.add(((Number) item.get("id")).longValue())) {
                    picked.add(item);
                }
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> item : picked) {
            Map<String, Object> card = new LinkedHashMap<>();
            for (String key : SIMILAR_KEYS) {
                if (item.get(key) != null) {
                    card.put(key, item.get(key));
                }
            }
            result.add(card);
        }
        return result;
    }

    /** 相似岗位卡片上要显示的字段：不带岗位描述和岗位介绍，点进去再看 */
    private static final List<String> SIMILAR_KEYS = List.of(
            "id", "title", "companyName", "city", "salaryMin", "salaryMax", "jobType", "educationReq",
            "experienceReq", "category", "skills", "applicationCount", "recentApplicationCount");

    /** 技能标签：逗号、顿号、分号、竖线是分隔；技能名内部的空格保留（Spring Boot 是一个技能，不是两个） */
    static List<String> skills(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        return Arrays.stream(text.split("[,，、;；|]+"))
                .map(String::trim).filter(s -> !s.isEmpty()).map(String::toLowerCase).distinct().toList();
    }

    /** 两个岗位共同的技能有几个（不分大小写） */
    static int overlap(List<String> a, List<String> b) {
        Set<String> other = new HashSet<>();
        for (String skill : b) {
            other.add(skill.toLowerCase());
        }
        int count = 0;
        for (String skill : a) {
            if (other.contains(skill.toLowerCase())) {
                count++;
            }
        }
        return count;
    }

    /** 岗位详情：岗位介绍的四块内容拆成列表，页面直接用 */
    public Map<String, Object> detail(Long id) {
        Map<String, Object> job = jobMapper.selectDetailById(id);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        job = CamelMapUtil.camel(job);
        job.put("highlights", JobDetail.listFromJson((String) job.remove("highlightsJson")));
        job.put("keywords", JobDetail.listFromJson((String) job.remove("keywordsJson")));
        job.put("responsibilities", JobDetail.listFromJson((String) job.remove("responsibilitiesJson")));
        // 浏览量每人每岗位每天只加一次：第一次看才写库，返回给页面的数字也只在第一次看时加一
        Long viewerId = UserContext.userId();
        if (viewerId != null && viewCounter.firstViewToday(id, viewerId)) {
            jobMapper.update(null, new LambdaUpdateWrapper<Job>()
                    .eq(Job::getId, id).setSql("view_count = view_count + 1"));
            if (job.get("viewCount") instanceof Number n) {
                job.put("viewCount", n.intValue() + 1);
            }
        }
        if ("SEEKER".equals(UserContext.role())) {
            // 只认进行中的投递：已撤回 / 被拒的允许重新投递，页面不能一直显示"已投递"
            Long applied = applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                    .eq(Application::getJobId, id).eq(Application::getSeekerId, UserContext.userId())
                    .in(Application::getStatus, "SUBMITTED", "VIEWED", "INTERVIEWING"));
            job.put("applied", applied > 0);
        }
        return job;
    }

    /** HR 发布岗位 */
    public Job create(JobRequest req) {
        Long hrUserId = UserContext.userId();
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getHrUserId, hrUserId).last("LIMIT 1"));
        if (company == null) {
            throw new BusinessException(400, "请先完善企业信息");
        }
        Job job = new Job();
        fillJob(job, req);
        job.setCompanyId(company.getId());
        job.setHrUserId(hrUserId);
        job.setViewCount(0);
        job.setStatus(normalizeStatus(req.status(), "PUBLISHED"));
        jobMapper.insert(job);
        return present(jobMapper.selectById(job.getId()));
    }

    /** HR 修改岗位 */
    public Job update(Long id, JobRequest req) {
        Job job = getOwnJob(id);
        fillJob(job, req);
        if (StringUtils.hasText(req.status()) && JOB_STATUS.contains(req.status())) {
            job.setStatus(req.status());
        }
        jobMapper.updateById(job);
        return present(jobMapper.selectById(id));
    }

    /**
     * 用 AI 把岗位内容整理成岗位介绍（职位亮点、关键词、“我们在找谁？”、关键职责）。
     * 只返回草稿，不落库：HR 核对、修改后随岗位一起保存。没有 Key 或调用失败时退回本地规则，来源标记照常带出
     */
    public Map<String, Object> generateDetail(JobRequest req) {
        if (!StringUtils.hasText(req.title()) && !StringUtils.hasText(req.description())
                && !StringUtils.hasText(req.requirements())) {
            throw new BusinessException(400, "请先填写岗位内容");
        }
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("title", req.title());
        job.put("category", req.category());
        job.put("city", req.city());
        job.put("salaryMin", req.salaryMin());
        job.put("salaryMax", req.salaryMax());
        job.put("skills", req.skills());
        job.put("description", req.description());
        job.put("requirements", req.requirements());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("job", job);
        Result<Map<String, Object>> feign = agentFeignClient.jobDetail(body);
        if (feign == null || feign.getCode() != 200 || feign.getData() == null) {
            throw new BusinessException(500, "岗位介绍整理服务暂不可用");
        }
        return feign.getData();
    }

    /** HR 的岗位列表和保存后的返回：岗位介绍的 JSON 数组拆成列表，原始的 JSON 字符串不再返回 */
    private static Job present(Job job) {
        if (job != null) {
            job.setHighlights(JobDetail.listFromJson(job.getHighlightsJson()));
            job.setKeywords(JobDetail.listFromJson(job.getKeywordsJson()));
            job.setResponsibilities(JobDetail.listFromJson(job.getResponsibilitiesJson()));
            job.setHighlightsJson(null);
            job.setKeywordsJson(null);
            job.setResponsibilitiesJson(null);
        }
        return job;
    }

    /** 修改岗位状态（HR 本人或管理员） */
    public void updateStatus(Long id, String status) {
        if (!JOB_STATUS.contains(status)) {
            throw new BusinessException(400, "非法的岗位状态");
        }
        Job job = jobMapper.selectById(id);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        String role = UserContext.role();
        boolean allowed = "ADMIN".equals(role)
                || ("HR".equals(role) && job.getHrUserId().equals(UserContext.userId()));
        if (!allowed) {
            throw new BusinessException(403, "无权操作该岗位");
        }
        job.setStatus(status);
        jobMapper.updateById(job);
    }

    /** HR 查看自己的岗位列表 */
    public IPage<Job> hrPage(String status, String keyword, int page, int size) {
        LambdaQueryWrapper<Job> wrapper = new LambdaQueryWrapper<Job>()
                .eq(Job::getHrUserId, UserContext.userId());
        if (StringUtils.hasText(status)) {
            wrapper.eq(Job::getStatus, status);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.like(Job::getTitle, keyword);
        }
        wrapper.orderByDesc(Job::getId);
        IPage<Job> result = jobMapper.selectPage(new Page<>(page, size), wrapper);
        result.getRecords().forEach(JobService::present);
        return result;
    }

    private Job getOwnJob(Long id) {
        Job job = jobMapper.selectById(id);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        if (!job.getHrUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该岗位");
        }
        return job;
    }

    private void fillJob(Job job, JobRequest req) {
        job.setTitle(req.title());
        // 类别必须是列表里的写法；没选或选得不对的留空，推荐召回时按岗位技能推断
        String category = JobCategories.normalize(req.category());
        job.setCategory(category.isEmpty() ? null : category);
        job.setCity(req.city());
        job.setSalaryMin(req.salaryMin() == null ? 0 : req.salaryMin());
        job.setSalaryMax(req.salaryMax() == null ? 0 : req.salaryMax());
        job.setJobType(StringUtils.hasText(req.jobType()) ? req.jobType() : "全职");
        job.setEducationReq(StringUtils.hasText(req.educationReq()) ? req.educationReq() : "不限");
        job.setExperienceReq(StringUtils.hasText(req.experienceReq()) ? req.experienceReq() : "不限");
        job.setHeadcount(req.headcount() == null || req.headcount() < 1 ? 1 : req.headcount());
        job.setSkills(req.skills());
        job.setDescription(req.description());
        job.setRequirements(req.requirements());
        // 岗位介绍：HR 手填的和 AI 起草的走同一套整理（去序号、限条数和长度、去重）
        JobDetail.Detail detail = JobDetail.normalize(req.highlights(), req.keywords(), req.lookingFor(), req.responsibilities());
        job.setHighlightsJson(JobDetail.toJson(detail.highlights()));
        job.setKeywordsJson(JobDetail.toJson(detail.keywords()));
        job.setLookingFor(detail.lookingFor().isEmpty() ? null : detail.lookingFor());
        job.setResponsibilitiesJson(JobDetail.toJson(detail.responsibilities()));
        // 来源标记只在有内容、取值也认识时才存：HR 自己写的、或改过模型草稿的，没有来源
        job.setDetailSource(!detail.isEmpty() && AiSource.isValid(req.detailSource()) ? req.detailSource() : null);
    }

    private String normalizeStatus(String status, String defaultStatus) {
        return status != null && JOB_STATUS.contains(status) ? status : defaultStatus;
    }
}
