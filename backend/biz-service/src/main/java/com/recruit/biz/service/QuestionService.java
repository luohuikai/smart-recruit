package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.InterviewQuestion;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.InterviewQuestionMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.util.AiResults;
import com.recruit.biz.util.CandidateProfiles;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 面试题生成服务
 */
@Service
@RequiredArgsConstructor
public class QuestionService {

    private final InterviewQuestionMapper questionMapper;
    private final ApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final ResumeMapper resumeMapper;
    private final AgentFeignClient agentFeignClient;
    private final TransactionTemplate transactionTemplate;

    /**
     * HR 为某个候选人（投递记录）生成 5 道 AI 面试题，重新生成会覆盖旧题。
     * 大模型调用在事务之外：不能在等待模型返回的几十秒里一直占着数据库连接。
     */
    public List<InterviewQuestion> generate(Long applicationId) {
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!application.getHrUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该投递记录");
        }
        return generateForApplication(application);
    }

    /**
     * 为一条投递生成面试题并保存（覆盖旧题）。不做角色和归属校验，由调用方负责：
     * HR 走上面的 generate，候选人开始 AI 文字面试而还没有面试题时由 InterviewChatService 调用
     */
    @SuppressWarnings("unchecked")
    public List<InterviewQuestion> generateForApplication(Application application) {
        Long applicationId = application.getId();
        Job job = jobMapper.selectById(application.getJobId());
        Resume resume = application.getResumeId() == null ? null : resumeMapper.selectById(application.getResumeId());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobTitle", job == null ? "" : job.getTitle());
        body.put("jobSkills", job == null ? "" : job.getSkills());
        body.put("jobDescription", job == null ? "" : job.getDescription());
        body.put("jobRequirements", job == null ? "" : job.getRequirements());
        // 传候选人档案而不是简历原文；简历没解析出档案时为 null，出题退回到只按岗位出
        body.put("profile", CandidateProfiles.of(resume));
        body.put("count", 5);
        body.put("refId", applicationId);
        Result<Map<String, Object>> result = agentFeignClient.questions(body);
        if (result == null || result.getCode() != 200 || result.getData() == null) {
            throw new BusinessException(500, "AI 出题服务暂不可用");
        }
        List<Map<String, Object>> questions = result.getData().get("questions") instanceof List
                ? (List<Map<String, Object>>) result.getData().get("questions") : List.of();
        // 题目来自大模型还是本地规则，随题目一起存下来，HR 刷新页面后仍然看得出
        String source = AiResults.source(result.getData());

        // 先删后插必须在同一事务里：中途失败时旧题不能丢
        List<InterviewQuestion> saved = transactionTemplate.execute(status -> {
            questionMapper.delete(new LambdaQueryWrapper<InterviewQuestion>()
                    .eq(InterviewQuestion::getApplicationId, applicationId));
            int sort = 1;
            for (Map<String, Object> q : questions) {
                InterviewQuestion question = new InterviewQuestion();
                question.setApplicationId(applicationId);
                question.setCategory(str(q.get("category")));
                question.setContent(str(q.get("question")));
                question.setReferenceAnswer(str(q.get("referenceAnswer")));
                question.setSort(sort++);
                question.setSource(source);
                if (!question.getContent().isEmpty()) {
                    questionMapper.insert(question);
                }
            }
            return questionMapper.selectList(new LambdaQueryWrapper<InterviewQuestion>()
                    .eq(InterviewQuestion::getApplicationId, applicationId)
                    .orderByAsc(InterviewQuestion::getSort));
        });
        return saved == null ? List.of() : saved;
    }

    /**
     * 查看某投递的面试题。
     * 参考答案只对 HR / 管理员返回，不能通过这个接口提前给到候选人。
     */
    public List<Map<String, Object>> listByApplication(Long applicationId) {
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean allowed = "ADMIN".equals(role)
                || ("HR".equals(role) && userId.equals(application.getHrUserId()))
                || ("SEEKER".equals(role) && userId.equals(application.getSeekerId()));
        if (!allowed) {
            throw new BusinessException(403, "无权查看该投递记录的面试题");
        }
        boolean revealAnswer = !"SEEKER".equals(role);
        List<Map<String, Object>> result = new ArrayList<>();
        for (InterviewQuestion q : questionMapper.selectList(new LambdaQueryWrapper<InterviewQuestion>()
                .eq(InterviewQuestion::getApplicationId, applicationId)
                .orderByAsc(InterviewQuestion::getSort))) {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("id", q.getId());
            vo.put("category", q.getCategory());
            vo.put("content", q.getContent());
            vo.put("sort", q.getSort());
            vo.put("source", q.getSource());
            if (revealAnswer) {
                vo.put("referenceAnswer", q.getReferenceAnswer());
            }
            result.add(vo);
        }
        return result;
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
