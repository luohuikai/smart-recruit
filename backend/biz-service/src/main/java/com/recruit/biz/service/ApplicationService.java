package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.dto.ApplyRequest;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.entity.SeekerProfile;
import com.recruit.biz.entity.SysUser;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.mapper.SeekerProfileMapper;
import com.recruit.biz.mapper.SysUserMapper;
import com.recruit.biz.statemachine.ApplicationStatus;
import com.recruit.biz.util.CamelMapUtil;
import com.recruit.biz.util.CandidateProfiles;
import com.recruit.common.ai.AiSource;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 在线投递服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApplicationService {

    private final ApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final ResumeMapper resumeMapper;
    private final SeekerProfileMapper seekerProfileMapper;
    private final SysUserMapper sysUserMapper;
    private final NotificationService notificationService;
    private final InterviewService interviewService;
    private final AgentFeignClient agentFeignClient;

    /**
     * 求职者投递岗位（被拒或撤回后可以重新投递）。
     *
     * 匹配分不在请求里算：同步等大模型，最坏要等到 Feign 的 150 秒读超时。投递记录落库后只登记一个异步任务就返回，
     * 分数由 agent-service 算好后回写（见 {@link #applyMatchResult}），前端在列表里看到的是“稍后出现”的分数。
     */
    public Application apply(ApplyRequest req) {
        Long seekerId = UserContext.userId();
        Job job = jobMapper.selectById(req.jobId());
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        if (!"PUBLISHED".equals(job.getStatus())) {
            throw new BusinessException(400, "该岗位已停止招聘");
        }
        Resume resume = resumeMapper.selectById(req.resumeId());
        if (resume == null || !resume.getSeekerId().equals(seekerId)) {
            throw new BusinessException(400, "请选择本人的简历");
        }
        // 岗位 + 求职人只有一条投递记录：进行中的属于重复投递，已结束（被拒 / 撤回）的允许重新投递
        Application existing = findApplication(job.getId(), seekerId);
        if (existing != null && !ApplicationStatus.of(existing.getStatus()).canReapply()) {
            throw new BusinessException(400, "您已投递过该岗位，请勿重复投递");
        }

        // 投递时间精确到秒：它同时是这一轮投递的标识，异步算分回写时靠它认出“这是不是上一轮的结果”
        LocalDateTime appliedAt = LocalDateTime.now().withNano(0);
        boolean reapply = existing != null;
        Application application = reapply ? existing : new Application();
        application.setJobId(job.getId());
        application.setSeekerId(seekerId);
        application.setHrUserId(job.getHrUserId());
        application.setResumeId(resume.getId());
        application.setStatus("SUBMITTED");
        application.setCoverLetter(req.coverLetter());
        if (reapply) {
            // 重新投递复用原记录，并把投递时间刷成现在，让它重新出现在 HR 列表的前面
            application.setCreatedAt(appliedAt);
            applicationMapper.updateById(application);
            // updateById 不写空值，上一轮的匹配分要单独清掉，否则会被当成这一轮的分数
            clearMatch(application.getId());
        } else {
            application.setCreatedAt(appliedAt);
            try {
                applicationMapper.insert(application);
            } catch (DuplicateKeyException e) {
                // 两个请求并发投递同一岗位时，由唯一索引 uk_job_seeker 兜底
                throw new BusinessException(400, "您已投递过该岗位，请勿重复投递");
            }
        }

        enqueueMatch(application, job, resume);

        String content = seekerName(seekerId) + (reapply ? " 重新投递了岗位「" : " 投递了岗位「") + job.getTitle() + "」，请及时查看。";
        notificationService.send(job.getHrUserId(), "收到新投递", content, "APPLICATION");
        return applicationMapper.selectById(application.getId());
    }

    /**
     * 异步算分的结果回写（由 agent-service 通过 /internal/applications/{id}/match 调用，没有用户登录态）。
     *
     * @return false 表示这条结果已经不需要了：投递记录不存在、已撤回或被拒，或者它属于上一轮投递
     */
    public boolean applyMatchResult(Long id, Map<String, Object> body) {
        Application application = applicationMapper.selectById(id);
        if (application == null || !ApplicationStatus.of(application.getStatus()).acceptsMatchScore()) {
            return false;
        }
        if (body.get("appliedAt") != null) {
            LocalDateTime appliedAt;
            try {
                appliedAt = LocalDateTime.parse(String.valueOf(body.get("appliedAt"))).withNano(0);
            } catch (DateTimeParseException e) {
                throw new BusinessException(400, "appliedAt 格式不正确");
            }
            if (application.getCreatedAt() != null && !application.getCreatedAt().withNano(0).equals(appliedAt)) {
                return false;
            }
        }
        if (!(body.get("score") instanceof Number score) || score.intValue() < 0 || score.intValue() > 100) {
            throw new BusinessException(400, "匹配分必须是 0 到 100 的整数");
        }
        String source = body.get("aiMeta") instanceof Map<?, ?> meta && meta.get("source") instanceof String s
                && AiSource.isValid(s) ? s : null;
        // match_summary 列长 1000，截到 900 留出余量
        String summary = body.get("summary") == null ? null : cut(String.valueOf(body.get("summary")), 900);
        applicationMapper.update(null, new LambdaUpdateWrapper<Application>()
                .eq(Application::getId, id)
                .set(Application::getMatchScore, score.intValue())
                .set(Application::getMatchSummary, summary)
                .set(Application::getMatchSource, source));
        return true;
    }

    private void clearMatch(Long applicationId) {
        applicationMapper.update(null, new LambdaUpdateWrapper<Application>()
                .eq(Application::getId, applicationId)
                .set(Application::getMatchScore, null)
                .set(Application::getMatchSummary, null)
                .set(Application::getMatchSource, null));
    }

    /** 硬截到指定长度。不用 Spring 的 truncate：它会在末尾追加 " (truncated)..."，结果比上限还长 */
    private static String cut(String text, int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    /** 登记匹配算分任务。登记失败不影响投递，只是这条投递暂时没有匹配分 */
    private void enqueueMatch(Application application, Job job, Resume resume) {
        Map<String, Object> profile = CandidateProfiles.of(resume);
        if (profile == null) {
            // 简历没解析出档案就算不了匹配分：传的是档案而不是原文，这里不去解析
            log.info("简历 {} 没有解析出档案，投递 {} 不计算匹配分", resume.getId(), application.getId());
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("applicationId", application.getId());
        body.put("userId", application.getSeekerId());
        body.put("appliedAt", application.getCreatedAt());
        body.put("profile", profile);
        body.put("job", jobInfo(job));
        try {
            Result<Map<String, Object>> result = agentFeignClient.enqueueMatchApplication(body);
            if (result == null || result.getCode() != 200) {
                log.warn("登记匹配算分任务失败: {}", result == null ? "无响应" : result.getMessage());
            }
        } catch (Exception e) {
            log.warn("登记匹配算分任务失败: {}", e.getMessage());
        }
    }

    private Map<String, Object> jobInfo(Job job) {
        Map<String, Object> jobInfo = new LinkedHashMap<>();
        jobInfo.put("title", job.getTitle());
        jobInfo.put("city", job.getCity());
        jobInfo.put("educationReq", job.getEducationReq());
        jobInfo.put("experienceReq", job.getExperienceReq());
        jobInfo.put("skills", job.getSkills());
        jobInfo.put("description", job.getDescription());
        jobInfo.put("requirements", job.getRequirements());
        return jobInfo;
    }

    /** 求职者查看自己的投递记录 */
    public List<Map<String, Object>> myList() {
        return CamelMapUtil.camelList(applicationMapper.selectSeekerList(UserContext.userId()));
    }

    /** HR 查看收到的投递 */
    public IPage<Map<String, Object>> hrPage(Long jobId, String status, int page, int size) {
        return CamelMapUtil.camelPage(applicationMapper.selectHrPage(new Page<>(page, size), UserContext.userId(), jobId, status));
    }

    /** 投递详情（求职者/HR/管理员均可查看授权范围内的记录） */
    public Map<String, Object> detail(Long id) {
        Map<String, Object> detail = applicationMapper.selectDetailById(id);
        if (detail == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        Map<String, Object> camel = CamelMapUtil.camel(detail);
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean allowed = "ADMIN".equals(role)
                || ("SEEKER".equals(role) && userId.equals(toLong(camel.get("seekerId"))))
                || ("HR".equals(role) && userId.equals(toLong(camel.get("hrUserId"))));
        if (!allowed) {
            throw new BusinessException(403, "无权查看该投递记录");
        }
        return camel;
    }

    /** HR 更新投递状态（已查看/面试中/录用/不合适），流转规则见 ApplicationStatus */
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long id, String status) {
        ApplicationStatus target = ApplicationStatus.of(status);
        Application application = applicationMapper.selectById(id);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!application.getHrUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该投递记录");
        }
        ApplicationStatus current = ApplicationStatus.of(application.getStatus());
        if (!current.canHrMoveTo(target)) {
            throw new BusinessException(400, current.transitionRejectedMessage(target));
        }
        application.setStatus(status);
        applicationMapper.updateById(application);

        Job job = jobMapper.selectById(application.getJobId());
        String jobTitle = job == null ? "" : job.getTitle();
        String statusText = switch (status) {
            case "VIEWED" -> "已查看";
            case "INTERVIEWING" -> "进入面试阶段";
            case "OFFER" -> "已通过，恭喜获得录用";
            case "REJECTED" -> "暂不合适";
            default -> status;
        };
        String content = "您投递的岗位「" + jobTitle + "」状态更新为：" + statusText + "。";
        if (target == ApplicationStatus.REJECTED) {
            // 已被拒的投递，尚未进行的面试没有意义了：自动取消，并在同一条通知里告知求职者
            interviewService.cancelScheduledOfApplication(id, application.getSeekerId(), content);
        } else {
            notificationService.send(application.getSeekerId(), "投递状态更新", content, "APPLICATION");
        }
    }

    /** 求职者撤回投递；尚未进行的面试会一并取消 */
    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long id) {
        Application application = applicationMapper.selectById(id);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!application.getSeekerId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该投递记录");
        }
        if (!ApplicationStatus.of(application.getStatus()).canWithdraw()) {
            throw new BusinessException(400, "当前状态不可撤回");
        }
        application.setStatus("WITHDRAWN");
        applicationMapper.updateById(application);

        Job job = jobMapper.selectById(application.getJobId());
        String reason = seekerName(application.getSeekerId()) + " 撤回了对岗位「"
                + (job == null ? "" : job.getTitle()) + "」的投递。";
        int cancelled = interviewService.cancelScheduledOfApplication(id, application.getHrUserId(), reason);
        if (cancelled == 0) {
            notificationService.send(application.getHrUserId(), "候选人撤回投递", reason, "APPLICATION");
        }
    }

    private Application findApplication(Long jobId, Long seekerId) {
        return applicationMapper.selectOne(new LambdaQueryWrapper<Application>()
                .eq(Application::getJobId, jobId).eq(Application::getSeekerId, seekerId));
    }

    private String seekerName(Long seekerId) {
        SeekerProfile profile = seekerProfileMapper.selectOne(
                new LambdaQueryWrapper<SeekerProfile>().eq(SeekerProfile::getUserId, seekerId));
        if (profile != null && StringUtils.hasText(profile.getRealName())) {
            return profile.getRealName();
        }
        SysUser user = sysUserMapper.selectById(seekerId);
        if (user == null) {
            return "求职者";
        }
        return StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
    }

    private Long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : null;
    }
}
