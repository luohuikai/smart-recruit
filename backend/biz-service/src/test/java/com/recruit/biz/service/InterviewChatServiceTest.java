package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.InterviewChatMessage;
import com.recruit.biz.entity.InterviewQuestion;
import com.recruit.biz.entity.Job;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.InterviewChatMessageMapper;
import com.recruit.biz.mapper.InterviewQuestionMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 文字面试：进度由服务端掌握，消息按一问一答存下来，记录能直接交给面试评价。
 * Mapper 用 Mockito 模拟，消息表用内存里的列表代替
 */
class InterviewChatServiceTest {

    private static final Long SEEKER = 10L;
    private static final Long HR = 5L;
    private static final Long APPLICATION = 1L;

    private final InterviewChatMessageMapper chatMapper = mock(InterviewChatMessageMapper.class);
    private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
    private final JobMapper jobMapper = mock(JobMapper.class);
    private final ResumeMapper resumeMapper = mock(ResumeMapper.class);
    private final InterviewQuestionMapper questionMapper = mock(InterviewQuestionMapper.class);
    private final QuestionService questionService = mock(QuestionService.class);
    private final AgentFeignClient agentFeignClient = mock(AgentFeignClient.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final InterviewChatService service = new InterviewChatService(chatMapper, applicationMapper, jobMapper,
            resumeMapper, questionMapper, questionService, notificationService, agentFeignClient,
            new TransactionTemplate(mock(PlatformTransactionManager.class)));

    /** 内存里的消息表，按插入顺序 */
    private final List<InterviewChatMessage> store = new ArrayList<>();
    private Application application;
    private List<InterviewQuestion> plan = plan();

    @BeforeAll
    static void initTableInfo() {
        // Lambda wrapper 要靠实体的表信息把方法引用翻译成列名，平时由 MyBatis-Plus 在启动时初始化
        for (Class<?> entity : List.of(InterviewChatMessage.class, Application.class, InterviewQuestion.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), entity);
        }
    }

    @BeforeEach
    void setUp() {
        UserContext.set(new UserContext.LoginUser(SEEKER, "seeker", "SEEKER"));
        application = new Application();
        application.setId(APPLICATION);
        application.setJobId(2L);
        application.setSeekerId(SEEKER);
        application.setHrUserId(HR);
        application.setStatus("SUBMITTED");
        when(applicationMapper.selectById(APPLICATION)).thenReturn(application);
        when(applicationMapper.selectList(any())).thenReturn(List.of(application));
        Job job = new Job();
        job.setId(2L);
        job.setTitle("Java 后端");
        when(jobMapper.selectById(2L)).thenReturn(job);
        when(questionMapper.selectList(any())).thenAnswer(invocation -> plan);
        when(chatMapper.selectList(any())).thenAnswer(invocation -> new ArrayList<>(store));
        when(chatMapper.insert(any(InterviewChatMessage.class))).thenAnswer(invocation -> {
            InterviewChatMessage message = invocation.getArgument(0);
            message.setId((long) (store.size() + 1));
            store.add(message);
            return 1;
        });
        interviewerAnswers("probe", "你提到用了缓存，具体解决了什么问题？");
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    private static List<InterviewQuestion> plan() {
        return List.of(question(1, "项目经验", "请介绍你最有代表性的项目。"),
                question(2, "技术基础", "Redis 的持久化方式有哪些？"),
                question(3, "情景应对", "上线后出现性能瓶颈怎么排查？"));
    }

    private static InterviewQuestion question(int sort, String category, String content) {
        InterviewQuestion question = new InterviewQuestion();
        question.setId((long) sort);
        question.setApplicationId(APPLICATION);
        question.setSort(sort);
        question.setCategory(category);
        question.setContent(content);
        question.setReferenceAnswer("参考要点 " + sort);
        return question;
    }

    private void interviewerAnswers(String action, String message) {
        when(agentFeignClient.interviewTurn(any())).thenReturn(Result.ok(
                Map.of("action", action, "message", message, "source", "MODEL")));
    }

    private static List<InterviewChatMessage> prefill(int candidateTurns) {
        List<InterviewChatMessage> messages = new ArrayList<>();
        messages.add(stored(1L, InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_ASK, 0, "第一个问题"));
        long id = 2;
        for (int i = 0; i < candidateTurns; i++) {
            messages.add(stored(id++, InterviewChatMessage.ROLE_CANDIDATE, null, 0, "回答 " + i));
            messages.add(stored(id++, InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_PROBE, 0, "再说说？"));
        }
        return messages;
    }

    private static InterviewChatMessage stored(Long id, String role, String action, Integer questionNo, String content) {
        InterviewChatMessage message = new InterviewChatMessage();
        message.setId(id);
        message.setApplicationId(APPLICATION);
        message.setSessionNo(1);
        message.setRole(role);
        message.setAction(action);
        message.setQuestionNo(questionNo);
        message.setContent(content);
        return message;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sentToInterviewer() {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).interviewTurn(captor.capture());
        return captor.getValue();
    }

    @Test
    void startAsksTheFirstQuestionOfThePlan() {
        Map<String, Object> view = service.start(APPLICATION);

        assertEquals("ACTIVE", view.get("status"));
        assertEquals(1, view.get("sessionNo"));
        assertEquals(1, view.get("current"));
        assertEquals(3, view.get("questionCount"));
        List<Map<String, Object>> messages = (List<Map<String, Object>>) view.get("messages");
        assertEquals(1, messages.size());
        assertEquals("INTERVIEWER", messages.get(0).get("role"));
        assertEquals("ask", messages.get(0).get("action"));
        assertEquals(1, messages.get(0).get("questionNo"), "页面上的题号从 1 开始");
        assertTrue(messages.get(0).get("content").toString().contains("「Java 后端」岗位的 AI 面试官"));
        assertTrue(messages.get(0).get("content").toString().contains("第一个问题（项目经验）：请介绍你最有代表性的项目。"));
        // 智能服务没有应答时开场白是这里的模板：不冒充模型
        assertNull(messages.get(0).get("source"));
        assertNull(view.get("source"), "只有模板开场白，还不知道这一轮是谁在主持");
        verify(agentFeignClient, never()).interviewTurn(any());
    }

    /** 开场白由面试官生成（流式）：它说什么就存什么，来源跟着记 */
    @Test
    @SuppressWarnings("unchecked")
    void startUsesTheInterviewersOpeningWhenItAsksTheFirstQuestionAsWritten() {
        String opening = "你好，欢迎参加面试，一共 3 题，回答之后我会根据情况追问。第一个问题（项目经验）：请介绍你最有代表性的项目。";
        when(agentFeignClient.interviewOpen(any())).thenReturn(Result.ok(Map.of("message", opening, "source", "MODEL")));

        Map<String, Object> view = service.start(APPLICATION);

        List<Map<String, Object>> messages = (List<Map<String, Object>>) view.get("messages");
        assertEquals(opening, messages.get(0).get("content"));
        assertEquals("MODEL", messages.get(0).get("source"));
        assertEquals("MODEL", view.get("source"));
        verify(agentFeignClient, never()).interviewTurn(any());
        // 岗位、档案和题目计划都给它；refId 是投递 ID，页面按它取流式输出
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentFeignClient).interviewOpen(captor.capture());
        Map<String, Object> body = captor.getValue();
        assertEquals("Java 后端", body.get("jobTitle"));
        assertEquals(APPLICATION, body.get("refId"));
        assertEquals(3, ((List<Object>) body.get("questions")).size());
        assertNull(body.get("history"), "刚开始，还没有对话");
    }

    /** 第一题被改了词就对不上题目计划：用模板开场白。模型没配置时智能服务自己给的就是模板，来源记成规则 */
    @Test
    @SuppressWarnings("unchecked")
    void anOpeningThatRewritesTheFirstQuestionIsReplacedByTheTemplate() {
        when(agentFeignClient.interviewOpen(any())).thenReturn(Result.ok(
                Map.of("message", "你好，欢迎！第一个问题：介绍一下你自己吧。", "source", "MODEL")));

        List<Map<String, Object>> messages = (List<Map<String, Object>>) service.start(APPLICATION).get("messages");

        assertTrue(messages.get(0).get("content").toString().contains("「Java 后端」岗位的 AI 面试官"));
        assertNull(messages.get(0).get("source"));

        store.clear();
        when(agentFeignClient.interviewOpen(any())).thenReturn(Result.ok(Map.of(
                "message", "你好，我是「Java 后端」岗位的 AI 面试官。第一个问题（项目经验）：请介绍你最有代表性的项目。",
                "source", "RULE")));
        messages = (List<Map<String, Object>>) service.start(APPLICATION).get("messages");
        assertEquals("RULE", messages.get(0).get("source"));
    }

    /** 智能服务没在运行、或者答非所问：面试照样能开始，开场白用模板 */
    @Test
    void theInterviewStillStartsWhenTheAIServiceIsDown() {
        // 已经设成抛异常以后，再用 when(...) 重新设会在设的时候先抛，所以这里都用 do 风格
        doThrow(new IllegalStateException("[POST] to [agent-service] connection refused")).when(agentFeignClient).interviewOpen(any());

        Map<String, Object> view = service.start(APPLICATION);

        assertEquals("ACTIVE", view.get("status"));
        assertTrue(store.get(0).getContent().contains("请介绍你最有代表性的项目。"));

        store.clear();
        doReturn(Result.fail(503, "智能服务没有在运行")).when(agentFeignClient).interviewOpen(any());
        assertEquals("ACTIVE", service.start(APPLICATION).get("status"));

        store.clear();
        doReturn(Result.ok(Map.of("message", " ", "source", "MODEL"))).when(agentFeignClient).interviewOpen(any());
        assertTrue(service.start(APPLICATION).get("messages").toString().contains("AI 面试官"));
    }

    /** 引号、换行、句末标点不算改题 */
    @Test
    void onlyRealChangesToTheQuestionCountAsRewritingIt() {
        assertTrue(InterviewChatService.asksAsWritten("第一个问题：\n「请介绍你最有代表性的项目。」", "请介绍你最有代表性的项目。"));
        assertFalse(InterviewChatService.asksAsWritten("请介绍一下你最有代表性的项目", "请介绍你最有代表性的项目。"));
        assertFalse(InterviewChatService.asksAsWritten("任何话", " "));
    }

    @Test
    void theSourceOfTheSessionIsTheFirstTaggedInterviewerReply() {
        InterviewChatMessage reply = stored(3L, InterviewChatMessage.ROLE_INTERVIEWER,
                InterviewChatMessage.ACTION_MOVE_ON, 0, "下一个问题");
        reply.setSource("RULE");
        store.addAll(prefill(0));
        store.add(stored(2L, InterviewChatMessage.ROLE_CANDIDATE, null, 0, "答"));
        store.add(reply);

        // 页面标题和“我的投递”里的进度都靠它区分是大模型在主持还是模板在主持
        assertEquals("RULE", service.records(APPLICATION).get("source"));
        assertEquals("RULE", service.summary().get(0).get("source"));
    }

    @Test
    void startGeneratesQuestionsWhenThereAreNone() {
        plan = List.of();
        when(questionService.generateForApplication(application)).thenAnswer(invocation -> {
            plan = plan(); // 生成后会存库，之后查题面就能查到
            return plan;
        });

        Map<String, Object> view = service.start(APPLICATION);

        verify(questionService).generateForApplication(application);
        assertEquals(3, view.get("questionCount"));
    }

    @Test
    void startResumesAnUnfinishedSessionInsteadOfStartingOver() {
        service.start(APPLICATION);

        Map<String, Object> again = service.start(APPLICATION);

        assertEquals(1, again.get("sessionNo"));
        assertEquals(1, ((List<?>) again.get("messages")).size());
    }

    @Test
    void sendStoresTheAnswerAndTheInterviewersReplyTogether() {
        service.start(APPLICATION);

        Map<String, Object> view = service.send(APPLICATION, "  我做过一个订单系统  ");

        List<Map<String, Object>> messages = (List<Map<String, Object>>) view.get("messages");
        assertEquals(3, messages.size());
        assertEquals("CANDIDATE", messages.get(1).get("role"));
        assertEquals("我做过一个订单系统", messages.get(1).get("content"), "首尾空白去掉");
        assertEquals(1, messages.get(1).get("questionNo"));
        assertEquals("INTERVIEWER", messages.get(2).get("role"));
        assertEquals("probe", messages.get(2).get("action"));
        assertEquals("MODEL", messages.get(2).get("source"));
        assertEquals(1, view.get("current"));
        assertEquals(1, view.get("probes"));
        assertEquals(1, view.get("turns"));
        assertEquals("ACTIVE", view.get("status"));

        // 面试官拿到的是进度、题面和刚说的这句，不是简历原文
        Map<String, Object> body = sentToInterviewer();
        assertEquals(0, body.get("current"));
        assertEquals(0, body.get("probes"));
        assertEquals(2, body.get("maxProbes"));
        assertEquals(3, ((List<?>) body.get("questions")).size());
        assertNull(body.get("profile"), "这份投递没有简历解析结果");
        List<Map<String, Object>> history = (List<Map<String, Object>>) body.get("history");
        assertEquals("CANDIDATE", history.get(history.size() - 1).get("role"));
        assertEquals("我做过一个订单系统", history.get(history.size() - 1).get("content"));
    }

    @Test
    void movingOnAdvancesTheQuestionAndWrappingUpEndsTheSession() {
        service.start(APPLICATION);
        interviewerAnswers("move_on", "好的，谢谢。下一个问题：Redis 的持久化方式有哪些？");

        Map<String, Object> second = service.send(APPLICATION, "做过订单系统");
        assertEquals(2, second.get("current"));
        assertEquals(0, second.get("probes"), "换了题，追问次数从头算");

        interviewerAnswers("wrap_up", "今天的面试就到这里，感谢你的作答。");
        Map<String, Object> end = service.send(APPLICATION, "RDB 和 AOF");

        assertEquals("FINISHED", end.get("status"));
        assertEquals("wrap_up", last(end).get("action"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.send(APPLICATION, "还有话要说"));
        assertEquals(400, ex.getCode());
    }

    @Test
    void whenTheInterviewerDoesNotAnswerNothingIsSaved() {
        service.start(APPLICATION);
        when(agentFeignClient.interviewTurn(any())).thenReturn(Result.fail(500, "agent 不可用"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.send(APPLICATION, "我的回答"));

        assertEquals(502, ex.getCode());
        assertEquals(1, store.size(), "候选人的回答和面试官的回应一起存，回应没拿到就都不存，候选人可以直接重发");
    }

    @Test
    void answersAreValidated() {
        service.start(APPLICATION);

        assertEquals(400, assertThrows(BusinessException.class, () -> service.send(APPLICATION, "   ")).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.send(APPLICATION, "长".repeat(1001))).getCode());
        verify(agentFeignClient, never()).interviewTurn(any());
    }

    @Test
    void onlyTheOwnerCanInterviewAndOnlyWhileTheApplicationIsActive() {
        UserContext.set(new UserContext.LoginUser(999L, "other", "SEEKER"));
        assertEquals(403, assertThrows(BusinessException.class, () -> service.start(APPLICATION)).getCode());

        UserContext.set(new UserContext.LoginUser(HR, "hr", "HR"));
        assertEquals(403, assertThrows(BusinessException.class, () -> service.start(APPLICATION)).getCode());

        UserContext.set(new UserContext.LoginUser(SEEKER, "seeker", "SEEKER"));
        application.setStatus("REJECTED");
        assertEquals(400, assertThrows(BusinessException.class, () -> service.start(APPLICATION)).getCode());
        assertEquals(404, assertThrows(BusinessException.class, () -> service.start(404L)).getCode());
        verify(chatMapper, never()).insert(any(InterviewChatMessage.class));
    }

    @Test
    void finishingEarlyEndsTheSessionAndStartOpensANewRound() {
        service.start(APPLICATION);
        service.send(APPLICATION, "做过订单系统");

        Map<String, Object> finished = service.finish(APPLICATION);

        assertEquals("FINISHED", finished.get("status"));
        assertEquals("SYSTEM", last(finished).get("role"));
        assertTrue(last(finished).get("content").toString().contains("作答进行到第 1 / 3 题"));

        Map<String, Object> next = service.start(APPLICATION);

        assertEquals(2, next.get("sessionNo"));
        assertEquals("ACTIVE", next.get("status"));
        assertEquals(1, ((List<?>) next.get("messages")).size(), "新一轮从头开始，不看上一轮的消息");
        assertEquals(0, next.get("turns"));
    }

    @Test
    void finishingWithoutAnsweringSaysSo() {
        service.start(APPLICATION);

        Map<String, Object> finished = service.finish(APPLICATION);

        assertTrue(last(finished).get("content").toString().contains("没有作答"));
    }

    @Test
    void completingMovesTheApplicationToInterviewingAndTellsTheHr() {
        service.start(APPLICATION);
        interviewerAnswers("wrap_up", "今天就到这里。");
        service.send(APPLICATION, "答完了");

        Map<String, Object> done = service.complete(APPLICATION);

        // “我的投递”里的进度条跟着投递状态走：已投递 → 面试中
        assertEquals(true, done.get("changed"));
        assertEquals("INTERVIEWING", done.get("applicationStatus"));
        assertEquals("FINISHED", done.get("status"));
        assertEquals("INTERVIEWING", application.getStatus());
        verify(applicationMapper).updateById(application);
        verify(notificationService).send(eq(HR), eq("候选人已完成 AI 文字面试"), contains("Java 后端"), eq("INTERVIEW"));
    }

    @Test
    void completingAnUnfinishedInterviewEndsItFirst() {
        service.start(APPLICATION);

        Map<String, Object> done = service.complete(APPLICATION);

        assertEquals("FINISHED", done.get("status"));
        assertEquals("SYSTEM", last(done).get("role"));
        assertEquals("INTERVIEWING", application.getStatus());
    }

    @Test
    void completingTwiceDoesNotRepeatTheChangeOrTheNotification() {
        service.start(APPLICATION);
        application.setStatus("INTERVIEWING");

        Map<String, Object> done = service.complete(APPLICATION);

        assertEquals(false, done.get("changed"));
        verify(applicationMapper, never()).updateById(ArgumentMatchers.<Application>any());
        verify(notificationService, never()).send(any(), any(), any(), any());
    }

    @Test
    void completingBeforeStartingIsRejected() {
        assertEquals(400, assertThrows(BusinessException.class, () -> service.complete(APPLICATION)).getCode());
    }

    @Test
    void recordsCarryTheApplicationStatusSoThePageKnowsWhetherItWasCompleted() {
        service.start(APPLICATION);

        assertEquals("SUBMITTED", service.records(APPLICATION).get("applicationStatus"));
    }

    @Test
    void streamingRelaysWhatTheInterviewerHasSaidSoFar() {
        when(agentFeignClient.streamPartial(APPLICATION))
                .thenReturn(Result.ok(Map.of("phase", "speaking", "partial", "好的，那你")));

        Map<String, Object> stream = service.streaming(APPLICATION);

        assertEquals("speaking", stream.get("phase"));
        assertEquals("好的，那你", stream.get("partial"));
    }

    @Test
    void streamingIsEmptyWhenNothingIsBeingGeneratedOrTheAIServiceIsSilent() {
        // agent-service 没有在生成：返回空，页面照常等
        assertEquals("none", service.streaming(APPLICATION).get("phase"));
        // agent-service 没有回应：不报错，也返回空
        when(agentFeignClient.streamPartial(APPLICATION)).thenThrow(new RuntimeException("服务暂不可用"));

        assertEquals("", service.streaming(APPLICATION).get("partial"));
        verify(agentFeignClient, times(2)).streamPartial(APPLICATION);
    }

    @Test
    void onlyTheOwnerCanReadTheStream() {
        UserContext.set(new UserContext.LoginUser(99L, "someone", "SEEKER"));

        assertEquals(403, assertThrows(BusinessException.class, () -> service.streaming(APPLICATION)).getCode());
    }

    @Test
    void theTurnLimitEndsTheInterviewWithoutAskingTheModel() {
        store.addAll(prefill(39));

        Map<String, Object> view = service.send(APPLICATION, "第 40 次发言");

        assertEquals("FINISHED", view.get("status"));
        assertEquals("wrap_up", last(view).get("action"));
        assertEquals(40, view.get("turns"));
        verify(agentFeignClient, never()).interviewTurn(any());
    }

    @Test
    void transcriptIsQuestionAnswerPairs() {
        service.start(APPLICATION);
        service.send(APPLICATION, "做过订单系统");
        service.finish(APPLICATION);

        String text = service.transcriptText(APPLICATION);

        assertTrue(text.startsWith("AI 文字面试记录（第 1 轮）：共 3 题，作答进行到第 1 题，候选人发言 1 次。"), text);
        assertTrue(text.contains("\n问：") && text.contains("\n答：做过订单系统") && text.endsWith("。）"), text);
    }

    @Test
    void transcriptOfAnApplicationWithoutAnInterviewIsNull() {
        assertNull(service.transcriptText(APPLICATION));
    }

    @Test
    void recordsAreVisibleToTheHrWhoReceivedTheApplication() {
        service.start(APPLICATION);

        UserContext.set(new UserContext.LoginUser(HR, "hr", "HR"));
        assertEquals("ACTIVE", service.records(APPLICATION).get("status"));
        assertEquals("ACTIVE", service.transcript(APPLICATION).get("status"));

        UserContext.set(new UserContext.LoginUser(55L, "other-hr", "HR"));
        assertEquals(403, assertThrows(BusinessException.class, () -> service.records(APPLICATION)).getCode());

        UserContext.set(new UserContext.LoginUser(1L, "admin", "ADMIN"));
        assertEquals("ACTIVE", service.records(APPLICATION).get("status"));
    }

    @Test
    void summaryGivesTheProgressOfEachApplicationOfTheSeeker() {
        store.addAll(prefill(2));
        Application untouched = new Application();
        untouched.setId(2L);
        untouched.setSeekerId(SEEKER);
        when(applicationMapper.selectList(any())).thenReturn(List.of(application, untouched));

        List<Map<String, Object>> summary = service.summary();

        assertEquals(2, summary.size());
        assertEquals("ACTIVE", summary.get(0).get("status"));
        assertEquals(1, summary.get(0).get("current"));
        assertEquals("NONE", summary.get(1).get("status"));
    }

    @Test
    void progressIsReadFromTheMessagesOfTheLatestSession() {
        List<InterviewChatMessage> all = new ArrayList<>();
        // 第一轮：问了两题就结束了
        InterviewChatMessage round1 = stored(1L, InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_ASK, 0, "一");
        round1.setSessionNo(1);
        all.add(round1);
        all.add(stored(2L, InterviewChatMessage.ROLE_SYSTEM, InterviewChatMessage.ACTION_FINISH, 0, "结束"));
        // 第二轮：第 2 题追问了一次，还没结束
        for (InterviewChatMessage message : List.of(
                stored(3L, InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_ASK, 0, "二"),
                stored(4L, InterviewChatMessage.ROLE_CANDIDATE, null, 0, "答"),
                stored(5L, InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_MOVE_ON, 1, "三"),
                stored(6L, InterviewChatMessage.ROLE_CANDIDATE, null, 1, "答"),
                stored(7L, InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_PROBE, 1, "四"))) {
            message.setSessionNo(2);
            all.add(message);
        }

        InterviewChatService.Progress progress = InterviewChatService.progress(all, 5);

        assertEquals(2, progress.sessionNo());
        assertEquals("ACTIVE", progress.status());
        assertEquals(2, progress.current());
        assertEquals(1, progress.probes());
        assertEquals(2, progress.turns());
        assertEquals(5, progress.messages().size(), "上一轮的消息不掺进来");

        assertEquals("NONE", InterviewChatService.progress(List.of(), 5).status());
    }

    @Test
    void onlyTheLastFewTurnsGoToTheModelAndTheNewAnswerComesLast() {
        List<InterviewChatMessage> messages = prefill(6);

        List<Map<String, Object>> history = InterviewChatService.history(messages, "最新的回答");

        assertEquals(8, history.size());
        assertEquals("最新的回答", history.get(7).get("content"));
        assertEquals("CANDIDATE", history.get(7).get("role"));
        assertEquals("INTERVIEWER", history.get(6).get("role"), "往前数正好是面试官的上一句话");
    }

    private static Map<String, Object> last(Map<String, Object> view) {
        List<Map<String, Object>> messages = (List<Map<String, Object>>) view.get("messages");
        return messages.get(messages.size() - 1);
    }
}
