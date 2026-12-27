package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.biz.dto.EvaluateRequest;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Interview;
import com.recruit.biz.entity.InterviewEvaluation;
import com.recruit.biz.entity.InterviewQuestion;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.InterviewEvaluationMapper;
import com.recruit.biz.mapper.InterviewMapper;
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
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 面试评价服务
 */
@Service
@RequiredArgsConstructor
public class EvaluationService {

    private final InterviewEvaluationMapper evaluationMapper;
    private final InterviewMapper interviewMapper;
    private final JobMapper jobMapper;
    private final InterviewQuestionMapper questionMapper;
    private final NotificationService notificationService;
    private final AgentFeignClient agentFeignClient;
    private final InterviewChatService interviewChatService;
    private final ApplicationMapper applicationMapper;
    private final ResumeMapper resumeMapper;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    /** HR 生成面试评价：粘贴对话记录，或者直接用候选人的 AI 文字面试记录 */
    public Map<String, Object> generate(EvaluateRequest req) {
        Interview interview = interviewMapper.selectById(req.interviewId());
        if (interview == null) {
            throw new BusinessException(404, "面试记录不存在");
        }
        if (!interview.getHrUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该面试");
        }
        if ("CANCELLED".equals(interview.getStatus())) {
            throw new BusinessException(400, "面试已取消，无法进行评价");
        }
        // HR 没有粘贴对话记录时，用候选人在系统里做的 AI 文字面试记录
        String dialogue = StringUtils.hasText(req.dialogue()) ? req.dialogue().trim()
                : interviewChatService.transcriptText(interview.getApplicationId());
        if (!StringUtils.hasText(dialogue)) {
            throw new BusinessException(400, "请填写面试问答记录，或先让候选人完成 AI 文字面试");
        }
        Job job = jobMapper.selectById(interview.getJobId());
        // 记录里实际问到的题连同参考答案要点一起交给评价；HR 粘贴的是别的对话时一道也对不上，就不传
        List<InterviewQuestion> asked = askedQuestions(dialogue, questionMapper.selectList(new LambdaQueryWrapper<InterviewQuestion>()
                .eq(InterviewQuestion::getApplicationId, interview.getApplicationId())
                .orderByAsc(InterviewQuestion::getSort)));
        List<Map<String, Object>> questions = new ArrayList<>();
        for (InterviewQuestion question : asked) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", question.getCategory());
            item.put("question", question.getContent());
            item.put("referenceAnswer", question.getReferenceAnswer());
            questions.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobTitle", job == null ? "" : job.getTitle());
        body.put("jobDescription", job == null ? "" : job.getDescription());
        body.put("jobRequirements", job == null ? "" : job.getRequirements());
        body.put("questions", questions);
        body.put("dialogue", dialogue);
        body.put("refId", interview.getId());
        Result<Map<String, Object>> result = agentFeignClient.evaluate(body);
        if (result == null || result.getCode() != 200 || result.getData() == null) {
            throw new BusinessException(500, "AI 面试评价服务暂不可用");
        }
        Map<String, Object> data = result.getData();

        InterviewEvaluation evaluation = new InterviewEvaluation();
        evaluation.setInterviewId(interview.getId());
        evaluation.setApplicationId(interview.getApplicationId());
        evaluation.setDialogue(dialogue);
        evaluation.setDimensionsJson(json(data.get("dimensions"), "{}"));
        evaluation.setOverallScore(data.get("overallScore") instanceof Number n ? n.intValue() : null);
        evaluation.setSuggestion(data.get("suggestion") == null ? "" : String.valueOf(data.get("suggestion")));
        evaluation.setSummary(data.get("summary") == null ? "" : String.valueOf(data.get("summary")));
        // 每个维度的一句话依据、每道题的核对结果：HR 能看到分是怎么来的
        evaluation.setReasonsJson(json(data.get("reasons"), "{}"));
        evaluation.setEvidenceJson(json(data.get("evidence"), "[]"));
        evaluation.setSource(AiResults.source(data));

        // 落库、更新面试状态、发通知必须一起成功；大模型调用已经完成，所以这里的事务只覆盖几次写库
        transactionTemplate.executeWithoutResult(status -> {
            evaluationMapper.insert(evaluation);
            if ("SCHEDULED".equals(interview.getStatus())) {
                interview.setStatus("COMPLETED");
                interviewMapper.updateById(interview);
            }
            notificationService.send(interview.getSeekerId(), "面试评价已生成",
                    "您应聘的岗位「" + (job == null ? "" : job.getTitle()) + "」面试评价已完成，HR 将尽快与您沟通后续安排。",
                    "EVALUATION");
        });

        return view(evaluationMapper.selectById(evaluation.getId()));
    }

    /** 查询某场面试的最新 AI 评价 */
    public Map<String, Object> getByInterview(Long interviewId) {
        Interview interview = interviewMapper.selectById(interviewId);
        if (interview == null) {
            throw new BusinessException(404, "面试记录不存在");
        }
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean allowed = "ADMIN".equals(role)
                || ("HR".equals(role) && userId.equals(interview.getHrUserId()));
        if (!allowed) {
            throw new BusinessException(403, "无权查看面试评价");
        }
        InterviewEvaluation evaluation = latest(interviewId);
        return evaluation == null ? null : view(evaluation);
    }

    /**
     * 面试复核：HR 在评价页上点一下，复核员拿着这份评价去核对问答记录、题目和候选人简历，指出对不上的地方。
     * 只提建议、不改分，也不落库：每次点都是一次实时的大模型调用，结果当场返回给页面
     */
    public Map<String, Object> review(Long interviewId) {
        Interview interview = interviewMapper.selectById(interviewId);
        if (interview == null) {
            throw new BusinessException(404, "面试记录不存在");
        }
        if (!interview.getHrUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该面试");
        }
        InterviewEvaluation evaluation = latest(interviewId);
        if (evaluation == null) {
            throw new BusinessException(400, "还没有面试评价，先生成评价再复核");
        }
        Job job = jobMapper.selectById(interview.getJobId());
        // 复核的是这份评价当时依据的那份问答记录
        List<InterviewQuestion> asked = askedQuestions(evaluation.getDialogue(), questionMapper.selectList(
                new LambdaQueryWrapper<InterviewQuestion>()
                        .eq(InterviewQuestion::getApplicationId, interview.getApplicationId())
                        .orderByAsc(InterviewQuestion::getSort)));
        List<Map<String, Object>> questions = new ArrayList<>();
        for (InterviewQuestion question : asked) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", question.getCategory());
            item.put("question", question.getContent());
            questions.add(item);
        }
        Application application = applicationMapper.selectById(interview.getApplicationId());
        Resume resume = application == null || application.getResumeId() == null ? null
                : resumeMapper.selectById(application.getResumeId());
        // 传候选人档案而不是简历原文
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobTitle", job == null ? "" : job.getTitle());
        body.put("jobRequirements", job == null ? "" : job.getRequirements());
        body.put("questions", questions);
        body.put("dialogue", evaluation.getDialogue());
        body.put("profile", CandidateProfiles.of(resume));
        Map<String, Object> reviewed = new LinkedHashMap<>();
        reviewed.put("dimensions", read(evaluation.getDimensionsJson(), new TypeReference<Map<String, Object>>() { }, new LinkedHashMap<>()));
        reviewed.put("overallScore", evaluation.getOverallScore());
        reviewed.put("suggestion", evaluation.getSuggestion());
        reviewed.put("summary", evaluation.getSummary());
        reviewed.put("reasons", read(evaluation.getReasonsJson(), new TypeReference<Map<String, Object>>() { }, new LinkedHashMap<>()));
        reviewed.put("evidence", read(evaluation.getEvidenceJson(), new TypeReference<List<Map<String, Object>>>() { }, new ArrayList<>()));
        body.put("evaluation", reviewed);
        body.put("refId", interview.getId());
        Result<Map<String, Object>> result = agentFeignClient.interviewReview(body);
        if (result == null || result.getCode() != 200 || result.getData() == null) {
            throw new BusinessException(502, "复核没有得出结果，请稍后重试");
        }
        return result.getData();
    }

    /** 这场面试最新的一份评价 */
    private InterviewEvaluation latest(Long interviewId) {
        return evaluationMapper.selectOne(new LambdaQueryWrapper<InterviewEvaluation>()
                .eq(InterviewEvaluation::getInterviewId, interviewId)
                .orderByDesc(InterviewEvaluation::getId).last("LIMIT 1"));
    }

    private Map<String, Object> view(InterviewEvaluation evaluation) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", evaluation.getId());
        vo.put("interviewId", evaluation.getInterviewId());
        vo.put("applicationId", evaluation.getApplicationId());
        vo.put("dimensions", read(evaluation.getDimensionsJson(), new TypeReference<Map<String, Object>>() { }, new LinkedHashMap<>()));
        vo.put("overallScore", evaluation.getOverallScore());
        vo.put("suggestion", evaluation.getSuggestion());
        vo.put("summary", evaluation.getSummary());
        // 这两项是后来加的，旧数据没有
        vo.put("reasons", read(evaluation.getReasonsJson(), new TypeReference<Map<String, Object>>() { }, new LinkedHashMap<>()));
        vo.put("evidence", read(evaluation.getEvidenceJson(), new TypeReference<List<Map<String, Object>>>() { }, new ArrayList<>()));
        vo.put("source", evaluation.getSource());
        vo.put("createdAt", evaluation.getCreatedAt());
        return vo;
    }

    private String json(Object value, String fallback) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return fallback;
        }
    }

    private <T> T read(String json, TypeReference<T> type, T fallback) {
        if (!StringUtils.hasText(json)) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            return fallback;
        }
    }

    /**
     * 问答记录里实际问到的题：题面前 12 个有效字符（去掉空白和标点）出现在记录里才算问到。
     * 面试没问完、面试官转述了题面、HR 只粘贴了一部分对话时，对不上的题不传，免得把别的题的参考答案安到这道题上
     */
    static List<InterviewQuestion> askedQuestions(String dialogue, List<InterviewQuestion> plan) {
        String text = compact(dialogue);
        List<InterviewQuestion> asked = new ArrayList<>();
        for (InterviewQuestion question : plan) {
            String key = compact(question.getContent());
            if (key.length() >= 8 && text.contains(key.substring(0, Math.min(12, key.length())))) {
                asked.add(question);
            }
        }
        return asked;
    }

    private static String compact(String text) {
        return text == null ? "" : text.replaceAll("[\\s\\p{P}]", "");
    }
}
