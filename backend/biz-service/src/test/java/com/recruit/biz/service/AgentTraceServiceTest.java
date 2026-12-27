package com.recruit.biz.service;

import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Interview;
import com.recruit.biz.entity.InterviewChatMessage;
import com.recruit.biz.entity.InterviewEvaluation;
import com.recruit.biz.entity.InterviewQuestion;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.InterviewChatMessageMapper;
import com.recruit.biz.mapper.InterviewEvaluationMapper;
import com.recruit.biz.mapper.InterviewMapper;
import com.recruit.biz.mapper.InterviewQuestionMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 一份投递的智能体协作记录：五步按先后排列，每一步的调用次数、来源、用量来自调用日志，产出来自存下来的结果
 */
class AgentTraceServiceTest {

    private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
    private final ResumeMapper resumeMapper = mock(ResumeMapper.class);
    private final InterviewMapper interviewMapper = mock(InterviewMapper.class);
    private final InterviewQuestionMapper questionMapper = mock(InterviewQuestionMapper.class);
    private final InterviewChatMessageMapper chatMapper = mock(InterviewChatMessageMapper.class);
    private final InterviewEvaluationMapper evaluationMapper = mock(InterviewEvaluationMapper.class);
    private final AgentFeignClient agentFeignClient = mock(AgentFeignClient.class);
    private final AgentTraceService service = new AgentTraceService(applicationMapper, resumeMapper, interviewMapper,
            questionMapper, chatMapper, evaluationMapper, agentFeignClient);

    private Application application;

    @BeforeEach
    void setUp() {
        UserContext.set(new UserContext.LoginUser(5L, "hr01", "HR"));
        application = new Application();
        application.setId(12L);
        application.setSeekerId(3L);
        application.setHrUserId(5L);
        application.setResumeId(9L);
        application.setMatchScore(95);
        application.setMatchSummary("Java 后端技能与岗位要求吻合");
        application.setMatchSource("MODEL");
        when(applicationMapper.selectById(12L)).thenReturn(application);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void storedResults() {
        Resume resume = new Resume();
        resume.setId(9L);
        resume.setParseSource("MODEL");
        resume.setParsedJson("{\"skills\":[\"Java\",\"MySQL\",\"Redis\",\"Spring Boot\",\"Vue\",\"K8s\",\"Redis\"]}");
        when(resumeMapper.selectById(9L)).thenReturn(resume);
        Interview interview = new Interview();
        interview.setId(30L);
        when(interviewMapper.selectList(any())).thenReturn(List.of(interview));
        InterviewQuestion first = new InterviewQuestion();
        first.setCategory("技术基础");
        first.setSource("MODEL");
        InterviewQuestion second = new InterviewQuestion();
        second.setCategory("项目经验");
        second.setSource("MODEL");
        when(questionMapper.selectList(any())).thenReturn(List.of(first, second));
        // 三次计数依次是：面试官提问、候选人回答、追问
        when(chatMapper.selectCount(any())).thenReturn(5L, 4L, 1L);
        InterviewChatMessage last = new InterviewChatMessage();
        last.setRole(InterviewChatMessage.ROLE_INTERVIEWER);
        last.setSource("MODEL");
        when(chatMapper.selectOne(any())).thenReturn(last);
        InterviewEvaluation evaluation = new InterviewEvaluation();
        evaluation.setOverallScore(72);
        evaluation.setSuggestion("可以进入下一轮");
        evaluation.setSource("MODEL");
        when(evaluationMapper.selectList(any())).thenReturn(List.of(evaluation));
    }

    private static Map<String, Object> call(String purpose, String source, String reason, int latency, Integer prompt, Integer completion) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("purpose", purpose);
        row.put("name", purpose);
        row.put("source", source);
        row.put("model", "MODEL".equals(source) ? "glm-5.2" : null);
        row.put("latencyMs", latency);
        row.put("promptTokens", prompt);
        row.put("completionTokens", completion);
        row.put("fallbackReason", reason);
        row.put("at", "2026-12-26 12:15:01");
        return row;
    }

    @Test
    @SuppressWarnings("unchecked")
    void theFiveStepsAreListedInOrderWithCallsAndOutputs() {
        storedResults();
        List<Map<String, Object>> calls = new ArrayList<>(List.of(
                call("PARSE_RESUME", "MODEL", null, 1602, 356, 136),
                call("MATCH", "MODEL", null, 2318, 286, 134),
                call("QUESTIONS", "RULE", "NOT_CONFIGURED", 12, null, null),
                call("INTERVIEW_CHAT", "MODEL", null, 1500, 900, 60),
                call("INTERVIEW_CHAT", "MODEL", null, 1700, 910, 70),
                call("INTERVIEW_CHAT", "RULE", "MODEL_ERROR", 2000, null, null),
                call("EVALUATE", "MODEL", null, 4775, 2561, 780),
                call("RECOMMEND", "MODEL", null, 3000, 100, 100)));
        when(agentFeignClient.calls(any())).thenReturn(Result.ok(Map.of("calls", calls)));

        Map<String, Object> trace = service.trace(12L);

        // 日志按简历、投递、每一场面试的 ID 去查
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).calls(body.capture());
        assertEquals(List.of(Map.of("type", "RESUME", "id", 9L), Map.of("type", "APPLICATION", "id", 12L),
                Map.of("type", "INTERVIEW", "id", 30L)), body.getValue().get("refs"));

        List<Map<String, Object>> steps = (List<Map<String, Object>>) trace.get("steps");
        assertEquals(List.of("PARSE_RESUME", "MATCH", "QUESTIONS", "INTERVIEW_CHAT", "EVALUATE"),
                steps.stream().map(step -> step.get("purpose")).toList());

        Map<String, Object> parse = steps.get(0);
        assertEquals("简历解析", parse.get("name"));
        assertEquals(1, parse.get("runs"));
        assertEquals("MODEL", parse.get("source"));
        assertEquals("glm-5.2", parse.get("model"));
        assertEquals(1602, parse.get("latencyMs"));
        assertEquals(356, parse.get("promptTokens"));
        assertEquals("从简历原文里解析出 7 项技能：Java、MySQL、Redis、Spring Boot、Vue、K8s 等", parse.get("output"));
        assertTrue(parse.get("handsTo").toString().contains("人岗匹配"), "档案交给了谁要写清楚");
        assertTrue(parse.get("does").toString().contains("简历原文"));

        assertEquals("匹配分 95：Java 后端技能与岗位要求吻合", steps.get(1).get("output"));
        assertEquals("生成了 2 道题（技术基础 1、项目经验 1）", steps.get(2).get("output"));
        // 出题那一步降级成了本地规则：原因照实带出来
        assertEquals("RULE", steps.get(2).get("source"));
        assertEquals("NOT_CONFIGURED", steps.get(2).get("fallbackReason"));

        // AI 面试官每一轮调用一次：3 次合计，其中 1 次降级，来源和原因取最近一次
        Map<String, Object> chat = steps.get(3);
        assertEquals(3, chat.get("runs"));
        assertEquals(1L, chat.get("ruleRuns"));
        assertEquals("RULE", chat.get("source"));
        assertEquals("MODEL_ERROR", chat.get("fallbackReason"));
        assertEquals(5200, chat.get("latencyMs"));
        assertEquals(1810, chat.get("promptTokens"));
        assertEquals(130, chat.get("completionTokens"));
        assertEquals("面试官提问 5 轮，其中追问 1 次，候选人回答 4 次", chat.get("output"));

        assertEquals("面试评价 72 分：可以进入下一轮", steps.get(4).get("output"));
        assertEquals("MODEL", steps.get(4).get("source"));
    }

    @Test
    void withoutCallLogsTheStepsStillShowWhatWasStored() {
        // 演示数据导入的投递：没有调用日志，也没有关联简历
        application.setResumeId(null);
        application.setMatchScore(null);
        when(interviewMapper.selectList(any())).thenReturn(List.of());
        when(questionMapper.selectList(any())).thenReturn(List.of());
        when(chatMapper.selectCount(any())).thenReturn(0L);
        when(evaluationMapper.selectList(any())).thenReturn(List.of());
        when(agentFeignClient.calls(any())).thenReturn(Result.ok(Map.of("calls", List.of())));

        Map<String, Object> trace = service.trace(12L);

        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).calls(body.capture());
        assertEquals(List.of(Map.of("type", "APPLICATION", "id", 12L)), body.getValue().get("refs"));
        verify(resumeMapper, never()).selectById(any());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> steps = (List<Map<String, Object>>) trace.get("steps");
        assertEquals(5, steps.size());
        assertEquals(List.of("这份投递没有关联简历", "投递后异步算分，还没有结果", "还没有出题",
                "候选人还没有进行 AI 文字面试", "还没有生成面试评价"), steps.stream().map(step -> step.get("output")).toList());
        for (Map<String, Object> step : steps) {
            assertEquals(0, step.get("runs"));
            assertFalse(step.containsKey("latencyMs"));
            assertFalse(step.containsKey("promptTokens"));
        }
        assertNull(steps.get(0).get("source"));
    }

    @Test
    void longSummariesAreCut() {
        application.setMatchSummary("甲".repeat(200));
        when(interviewMapper.selectList(any())).thenReturn(List.of());
        when(questionMapper.selectList(any())).thenReturn(List.of());
        when(chatMapper.selectCount(any())).thenReturn(0L);
        when(evaluationMapper.selectList(any())).thenReturn(List.of());
        when(agentFeignClient.calls(any())).thenReturn(Result.ok(Map.of("calls", List.of())));

        Map<String, Object> trace = service.trace(12L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> steps = (List<Map<String, Object>>) trace.get("steps");
        assertEquals("匹配分 95：" + "甲".repeat(80) + "…", steps.get(1).get("output"));
    }

    @Test
    void onlyThePeopleInvolvedMayReadTheTrace() {
        Map<String, Object> noCalls = Map.of("calls", List.of());
        when(agentFeignClient.calls(any())).thenReturn(Result.ok(noCalls));
        when(interviewMapper.selectList(any())).thenReturn(List.of());

        // 收到这份投递的 HR
        assertEquals(12L, service.trace(12L).get("applicationId"));

        UserContext.set(new UserContext.LoginUser(3L, "seeker", "SEEKER"));
        assertEquals(12L, service.trace(12L).get("applicationId"));

        UserContext.set(new UserContext.LoginUser(99L, "admin", "ADMIN"));
        assertEquals(12L, service.trace(12L).get("applicationId"));

        // 只有收到这份投递的 HR、候选人本人和管理员看过：各一次
        verify(agentFeignClient, times(3)).calls(any());

        UserContext.set(new UserContext.LoginUser(6L, "hr02", "HR"));
        BusinessException otherHr = assertThrows(BusinessException.class, () -> service.trace(12L));
        assertEquals(403, otherHr.getCode());

        UserContext.set(new UserContext.LoginUser(4L, "seeker02", "SEEKER"));
        BusinessException otherSeeker = assertThrows(BusinessException.class, () -> service.trace(12L));
        assertEquals(403, otherSeeker.getCode());

        // 无权查看的不去查调用日志
        verify(agentFeignClient, times(3)).calls(any());

        UserContext.set(new UserContext.LoginUser(5L, "hr01", "HR"));
        BusinessException missing = assertThrows(BusinessException.class, () -> service.trace(404L));
        assertEquals(404, missing.getCode());
    }

    @Test
    void anUnreachableCallLogIsReportedNotHidden() {
        when(interviewMapper.selectList(any())).thenReturn(List.of());
        doThrow(new IllegalStateException("connection refused")).when(agentFeignClient).calls(any());
        BusinessException down = assertThrows(BusinessException.class, () -> service.trace(12L));
        assertEquals(500, down.getCode());
        assertEquals("智能体调用记录暂不可用", down.getMessage());

        doReturn(Result.fail("error")).when(agentFeignClient).calls(any());
        BusinessException empty = assertThrows(BusinessException.class, () -> service.trace(12L));
        assertEquals(500, empty.getCode());
    }
}
