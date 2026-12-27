package com.recruit.biz.service;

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
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 面试评价的输入：HR 粘贴的对话记录优先；没有粘贴时直接用候选人的 AI 文字面试记录；两者都没有就报错
 */
class EvaluationServiceTest {

    private static final Long HR = 5L;

    private final InterviewEvaluationMapper evaluationMapper = mock(InterviewEvaluationMapper.class);
    private final InterviewMapper interviewMapper = mock(InterviewMapper.class);
    private final JobMapper jobMapper = mock(JobMapper.class);
    private final InterviewQuestionMapper questionMapper = mock(InterviewQuestionMapper.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final AgentFeignClient agentFeignClient = mock(AgentFeignClient.class);
    private final InterviewChatService interviewChatService = mock(InterviewChatService.class);
    private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
    private final ResumeMapper resumeMapper = mock(ResumeMapper.class);
    private final EvaluationService service = new EvaluationService(evaluationMapper, interviewMapper, jobMapper, questionMapper,
            notificationService, agentFeignClient, interviewChatService, applicationMapper, resumeMapper, new ObjectMapper(),
            new TransactionTemplate(mock(PlatformTransactionManager.class)));
    /** 插入时记下的那条评价 */
    private InterviewEvaluation saved;

    @BeforeEach
    void setUp() {
        UserContext.set(new UserContext.LoginUser(HR, "hr", "HR"));
        Interview interview = new Interview();
        interview.setId(10L);
        interview.setApplicationId(1L);
        interview.setJobId(2L);
        interview.setSeekerId(20L);
        interview.setHrUserId(HR);
        interview.setStatus("SCHEDULED");
        when(interviewMapper.selectById(10L)).thenReturn(interview);
        Job job = new Job();
        job.setId(2L);
        job.setTitle("Java 后端");
        when(jobMapper.selectById(2L)).thenReturn(job);
        when(evaluationMapper.insert(any(InterviewEvaluation.class))).thenAnswer(invocation -> {
            saved = invocation.getArgument(0);
            saved.setId(100L);
            return 1;
        });
        when(evaluationMapper.selectById(100L)).thenAnswer(invocation -> saved);
        when(agentFeignClient.evaluate(any())).thenReturn(Result.ok(Map.of(
                "dimensions", Map.of("专业技能", 72), "overallScore", 72, "suggestion", "待定", "summary", "一般")));
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> dialogueSentToEvaluation() {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).evaluate(captor.capture());
        return captor.getValue();
    }

    @Test
    void pastedDialogueIsUsedAsIs() {
        service.generate(new EvaluateRequest(10L, "  问：请自我介绍。答：我是张三。  "));

        assertEquals("问：请自我介绍。答：我是张三。", dialogueSentToEvaluation().get("dialogue"));
        verify(interviewChatService, never()).transcriptText(any());
    }

    @Test
    void withoutPastedDialogueTheAiInterviewTranscriptIsUsed() {
        when(interviewChatService.transcriptText(1L)).thenReturn("AI 文字面试记录（第 1 轮）：共 5 题。\n问：请自我介绍。\n答：我是张三。");

        Map<String, Object> result = service.generate(new EvaluateRequest(10L, "   "));

        assertEquals("AI 文字面试记录（第 1 轮）：共 5 题。\n问：请自我介绍。\n答：我是张三。",
                dialogueSentToEvaluation().get("dialogue"));
        ArgumentCaptor<InterviewEvaluation> saved = ArgumentCaptor.forClass(InterviewEvaluation.class);
        verify(evaluationMapper).insert(saved.capture());
        assertEquals("AI 文字面试记录（第 1 轮）：共 5 题。\n问：请自我介绍。\n答：我是张三。", saved.getValue().getDialogue(),
                "评价里存的就是实际评的那份记录");
        assertEquals(72, result.get("overallScore"));
        assertEquals(List.of("面试评价已生成"), notificationTitles());
    }

    @Test
    void neitherDialogueNorTranscriptIsRejectedBeforeCallingTheModel() {
        BusinessException ex = assertThrows(BusinessException.class, () -> service.generate(new EvaluateRequest(10L, null)));

        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("AI 文字面试"));
        verify(agentFeignClient, never()).evaluate(any());
    }

    private List<String> notificationTitles() {
        ArgumentCaptor<String> titles = ArgumentCaptor.forClass(String.class);
        verify(notificationService).send(any(), titles.capture(), any(), any());
        return titles.getAllValues();
    }

    private static InterviewQuestion question(Long id, String content, String referenceAnswer) {
        InterviewQuestion question = new InterviewQuestion();
        question.setId(id);
        question.setApplicationId(1L);
        question.setCategory("技术基础");
        question.setContent(content);
        question.setReferenceAnswer(referenceAnswer);
        return question;
    }

    @Test
    @SuppressWarnings("unchecked")
    void onlyTheQuestionsActuallyAskedAreSentWithTheirReferenceAnswers() {
        when(agentFeignClient.evaluate(any())).thenReturn(Result.ok(Map.of(
                "dimensions", Map.of("专业技能", 72), "overallScore", 72, "suggestion", "待定", "summary", "一般")));
        when(questionMapper.selectList(any())).thenReturn(List.of(
                question(1L, "请谈谈 Redis 的持久化方式有哪些？", "RDB 和 AOF"),
                question(2L, "说说你最大的优点。", "考察自我认知"),
                question(3L, "介绍一下你最熟悉的项目。", "考察项目深度")));

        // 第 2 题被面试官转述过，题面的前几个字还在；第 3 题没有问到
        service.generate(new EvaluateRequest(10L,
                "问：请谈谈 Redis 的持久化方式有哪些？\n答：RDB 和 AOF。\n问：好的。说说你最大的优点是什么？\n答：认真。"));

        Map<String, Object> body = dialogueSentToEvaluation();
        List<Map<String, Object>> questions = (List<Map<String, Object>>) body.get("questions");
        assertEquals(List.of("请谈谈 Redis 的持久化方式有哪些？", "说说你最大的优点。"),
                questions.stream().map(q -> q.get("question")).toList());
        assertEquals("RDB 和 AOF", questions.get(0).get("referenceAnswer"));
    }

    @Test
    void aDialogueAboutOtherQuestionsSendsNoQuestionPlan() {
        when(questionMapper.selectList(any())).thenReturn(List.of(question(1L, "请谈谈 Redis 的持久化方式有哪些？", "RDB 和 AOF")));

        service.generate(new EvaluateRequest(10L, "问：请自我介绍。\n答：我是张三。"));

        assertEquals(List.of(), dialogueSentToEvaluation().get("questions"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void reasonsAndPerQuestionEvidenceAreStoredAndReturned() throws Exception {
        Map<String, Object> reasons = Map.of("专业技能", "第 1 题讲清了缓存的作用");
        List<Map<String, Object>> evidence = List.of(Map.of("index", 1, "relevance", "on_topic", "flags", List.of(), "comment", "对题"));
        when(agentFeignClient.evaluate(any())).thenReturn(Result.ok(Map.of(
                "dimensions", Map.of("专业技能", 72), "overallScore", 72, "suggestion", "待定", "summary", "一般",
                "reasons", reasons, "evidence", evidence)));

        Map<String, Object> result = service.generate(new EvaluateRequest(10L, "问：请自我介绍。\n答：我是张三。"));

        assertEquals(reasons, result.get("reasons"));
        assertEquals(evidence, result.get("evidence"));
        assertEquals("第 1 题讲清了缓存的作用", new ObjectMapper().readTree(saved.getReasonsJson()).path("专业技能").asText(),
                "依据存进了库");
        assertEquals("对题", new ObjectMapper().readTree(saved.getEvidenceJson()).get(0).path("comment").asText(),
                "逐题核对结果存进了库");
    }

    // ============================================================
    // 面试复核：只提建议，不改分
    // ============================================================
    private static final String REVIEWED_DIALOGUE = "问：请谈谈 Redis 的持久化方式有哪些？\n答：我们用的是 RDB 快照，每天备份一次。";

    /** 先生成一份评价，再复核它 */
    private void generated() {
        when(questionMapper.selectList(any())).thenReturn(List.of(question(1L, "请谈谈 Redis 的持久化方式有哪些？", "RDB 和 AOF")));
        service.generate(new EvaluateRequest(10L, REVIEWED_DIALOGUE));
        when(evaluationMapper.selectOne(any())).thenReturn(saved);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sentToReview() {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).interviewReview(captor.capture());
        return captor.getValue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void reviewSendsTheStoredEvaluationWithTheDialogueItWasBasedOnAndTheResume() {
        generated();
        Application application = new Application();
        application.setId(1L);
        application.setResumeId(7L);
        when(applicationMapper.selectById(1L)).thenReturn(application);
        Resume resume = new Resume();
        resume.setParsedJson("{\"workYears\": \"应届生\", \"skills\": [\"Java\"], \"name\": \"张三\", \"phone\": \"13800000000\"}");
        when(resumeMapper.selectById(7L)).thenReturn(resume);
        Map<String, Object> review = Map.of("verdict", "check", "issues", List.of(), "dropped", 0, "summary", "评价与简历有出入");
        when(agentFeignClient.interviewReview(any())).thenReturn(Result.ok(review));

        assertEquals(review, service.review(10L));

        Map<String, Object> body = sentToReview();
        assertEquals("Java 后端", body.get("jobTitle"));
        assertEquals(REVIEWED_DIALOGUE, body.get("dialogue"), "复核的是这份评价当时依据的那份记录");
        Map<String, Object> evaluation = (Map<String, Object>) body.get("evaluation");
        assertEquals(72, evaluation.get("overallScore"));
        assertEquals("一般", evaluation.get("summary"));
        assertEquals(Map.of("专业技能", 72), evaluation.get("dimensions"));
        assertEquals(List.of("请谈谈 Redis 的持久化方式有哪些？"),
                ((List<Map<String, Object>>) body.get("questions")).stream().map(q -> q.get("question")).toList());
        // 传的是档案里的结构化字段，姓名、电话不发给复核员
        Map<String, Object> profile = (Map<String, Object>) body.get("profile");
        assertEquals("应届生", profile.get("workYears"));
        org.junit.jupiter.api.Assertions.assertFalse(profile.containsKey("name"));
        assertEquals(10L, body.get("refId"));
        // 只提建议：评价本身原样不动
        verify(evaluationMapper, never()).updateById(any(InterviewEvaluation.class));
        assertEquals(72, saved.getOverallScore());
    }

    @Test
    void reviewRunsWithoutAResume() {
        generated();
        when(applicationMapper.selectById(1L)).thenReturn(null);
        Map<String, Object> review = Map.of("verdict", "ok", "issues", List.of(), "dropped", 0, "summary", "一致");
        when(agentFeignClient.interviewReview(any())).thenReturn(Result.ok(review));

        assertEquals(review, service.review(10L));
        assertEquals(null, sentToReview().get("profile"));
        verify(resumeMapper, never()).selectById(any());
    }

    @Test
    void reviewNeedsAnEvaluationAndTheHrInCharge() {
        when(evaluationMapper.selectOne(any())).thenReturn(null);
        BusinessException noEvaluation = assertThrows(BusinessException.class, () -> service.review(10L));
        assertEquals(400, noEvaluation.getCode());

        UserContext.set(new UserContext.LoginUser(6L, "hr02", "HR"));
        assertEquals(403, assertThrows(BusinessException.class, () -> service.review(10L)).getCode());
        assertEquals(404, assertThrows(BusinessException.class, () -> service.review(404L)).getCode());
        verify(agentFeignClient, never()).interviewReview(any());
    }

    @Test
    void anEmptyReviewResultIsReportedNotHidden() {
        generated();
        when(agentFeignClient.interviewReview(any())).thenReturn(Result.fail(502, "复核没有得出结果"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.review(10L));

        assertEquals(502, error.getCode());
    }
}
