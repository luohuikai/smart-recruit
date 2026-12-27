package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.InterviewChatMessage;
import com.recruit.biz.entity.InterviewQuestion;
import com.recruit.biz.entity.Job;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.InterviewChatMessageMapper;
import com.recruit.biz.mapper.InterviewQuestionMapper;
import com.recruit.biz.mapper.JobMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.util.CandidateProfiles;
import com.recruit.common.ai.AiSource;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * AI 文字面试：候选人和 AI 面试官一问一答，对话存下来直接交给面试评价。
 *
 * 为什么要它：面试评价的输入原来要 HR 手抄进文本框，记录由人转写，格式不一、容易漏。
 * 现在面试官按“AI 面试题”逐题提问、按情况追问，记录是完整的。
 *
 * 分工：面试的进度（第几题、追问了几次、是否结束）由这里掌握，每轮把进度告诉 agent-service，
 * 模型只决定这一轮说什么；模型越过了进度（追问次数用完还要追问等）时 agent-service 会改用模板话术。
 * 进度从消息本身推出来，所以不另设会话表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InterviewChatService {

    public static final String STATUS_NONE = "NONE";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_FINISHED = "FINISHED";

    /** 每道题最多追问的次数，超过就进入下一题，免得在一道题上绕不出来 */
    static final int MAX_PROBES = 2;
    /** 一轮里候选人最多发言的次数，防止无限对话 */
    static final int MAX_TURNS = 40;
    /** 发给模型的最近对话条数（含候选人刚说的这句） */
    static final int HISTORY_MESSAGES = 8;
    private static final int REPLY_CHARS = 400;
    /** 开场白最长这么多字 */
    private static final int OPENING_CHARS = 300;
    /** 投递还在进行中才能面试；被拒、撤回、已录用都不再面试 */
    private static final Set<String> CHAT_ALLOWED = Set.of("SUBMITTED", "VIEWED", "INTERVIEWING");
    private static final Set<String> END_ACTIONS = Set.of(InterviewChatMessage.ACTION_WRAP_UP,
            InterviewChatMessage.ACTION_FINISH);
    private static final Set<String> REPLY_ACTIONS = Set.of(InterviewChatMessage.ACTION_PROBE,
            InterviewChatMessage.ACTION_MOVE_ON, InterviewChatMessage.ACTION_WRAP_UP);

    private final InterviewChatMessageMapper chatMapper;
    private final ApplicationMapper applicationMapper;
    private final JobMapper jobMapper;
    private final ResumeMapper resumeMapper;
    private final InterviewQuestionMapper questionMapper;
    private final QuestionService questionService;
    private final NotificationService notificationService;
    private final AgentFeignClient agentFeignClient;
    private final TransactionTemplate transactionTemplate;
    /** 每个投递一把锁：同一个人连点两次“发送”，不能让面试官回两次 */
    private final Object[] locks = Stream.generate(Object::new).limit(16).toArray();

    /**
     * 从消息里推出来的面试进度。source 是这一轮里第一条带来源的面试官回复的来源（MODEL / RULE）；
     * 开场白由面试官生成时也带来源，智能服务没在运行时开场白是这里自己的模板、来源为空
     */
    record Progress(int sessionNo, String status, int current, int questionCount, int probes, int turns,
                    String source, List<InterviewChatMessage> messages) {
    }

    /** 开始一次 AI 文字面试；上一轮还没结束就接着上次，上一轮结束了就开新的一轮 */
    public Map<String, Object> start(Long applicationId) {
        Application application = ownActiveApplication(applicationId);
        synchronized (lockFor(applicationId)) {
            Progress progress = load(applicationId);
            if (STATUS_ACTIVE.equals(progress.status())) {
                return view(progress);
            }
            List<InterviewQuestion> questions = ensureQuestions(application);
            Job job = jobMapper.selectById(application.getJobId());
            InterviewChatMessage opening = message(applicationId, progress.sessionNo() + 1,
                    InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_ASK, 0,
                    openingText(job, questions.get(0)), null);
            // 开场白也由面试官来说（流式，页面边生成边显示）。问不到就保留上面这句模板，面试照样能开始
            askOpening(application, job, questions).ifPresent(turn -> {
                opening.setContent(turn.message());
                opening.setSource(turn.source());
            });
            chatMapper.insert(opening);
            return view(load(applicationId));
        }
    }

    /**
     * 候选人作答，面试官决定追问、进入下一题还是结束。
     * 先等面试官回复，再把一问一答一起存下来：回复没拿到时什么都不存，候选人可以直接重发
     */
    public Map<String, Object> send(Long applicationId, String content) {
        Application application = ownActiveApplication(applicationId);
        String answer = content == null ? "" : content.trim();
        if (answer.isEmpty()) {
            throw new BusinessException(400, "请输入回答");
        }
        if (answer.length() > 1000) {
            throw new BusinessException(400, "回答不能超过 1000 字");
        }
        synchronized (lockFor(applicationId)) {
            Progress progress = load(applicationId);
            if (!STATUS_ACTIVE.equals(progress.status())) {
                throw new BusinessException(400, "面试已结束，请重新开始");
            }
            if (!InterviewChatMessage.ROLE_INTERVIEWER.equals(last(progress).getRole())) {
                throw new BusinessException(400, "面试官正在回复，请稍候再发送");
            }
            List<InterviewQuestion> questions = ensureQuestions(application);
            final int sessionNo = progress.sessionNo();
            final int answered = progress.current() - 1;

            String action;
            String reply;
            String source;
            if (progress.turns() + 1 >= MAX_TURNS) {
                action = InterviewChatMessage.ACTION_WRAP_UP;
                reply = "今天的面试先到这里，感谢你的认真作答，后续结果会由 HR 与你联系。";
                source = null;
            } else {
                Map<String, Object> turn = askInterviewer(application, questions, progress, answer);
                action = String.valueOf(turn.get("action"));
                reply = String.valueOf(turn.get("message"));
                source = (String) turn.get("source");
            }
            int nextQuestion = switch (action) {
                case InterviewChatMessage.ACTION_MOVE_ON -> answered + 1;
                case InterviewChatMessage.ACTION_WRAP_UP -> answered;
                default -> answered;
            };
            final int questionNo = nextQuestion;
            transactionTemplate.executeWithoutResult(status -> {
                chatMapper.insert(message(applicationId, sessionNo, InterviewChatMessage.ROLE_CANDIDATE, null,
                        answered, answer, null));
                chatMapper.insert(message(applicationId, sessionNo, InterviewChatMessage.ROLE_INTERVIEWER, action,
                        questionNo, reply, source));
            });
            return view(load(applicationId));
        }
    }

    /** 候选人主动结束面试 */
    public Map<String, Object> finish(Long applicationId) {
        Application application = ownActiveApplication(applicationId);
        synchronized (lockFor(applicationId)) {
            Progress progress = load(applicationId);
            if (!STATUS_ACTIVE.equals(progress.status())) {
                return view(progress);
            }
            endByCandidate(progress);
            return view(load(applicationId));
        }
    }

    /**
     * 候选人点“完成面试”：这份投递进入“面试中”，并通知 HR 来看问答记录、生成面试评价。
     * 面试还没结束的先替他结束；投递已经是“面试中”的只返回现状，不重复改状态、不重复发通知。
     * “我的投递”里的进度条跟着投递状态走，所以点完以后进度条会走到“面试中”
     */
    public Map<String, Object> complete(Long applicationId) {
        Application application = ownActiveApplication(applicationId);
        synchronized (lockFor(applicationId)) {
            Progress progress = load(applicationId);
            if (STATUS_NONE.equals(progress.status())) {
                throw new BusinessException(400, "还没有开始面试");
            }
            if (STATUS_ACTIVE.equals(progress.status())) {
                endByCandidate(progress);
            }
            boolean changed = false;
            if (!"INTERVIEWING".equals(application.getStatus())) {
                // 和“HR 预约面试”走同一条系统联动：投递进入“面试中”
                application.setStatus("INTERVIEWING");
                applicationMapper.updateById(application);
                Progress latest = load(applicationId);
                Job job = jobMapper.selectById(application.getJobId());
                notificationService.send(application.getHrUserId(), "候选人已完成 AI 文字面试",
                        "「" + (job == null ? "" : job.getTitle()) + "」岗位的候选人已完成 AI 文字面试（共 "
                                + latest.questionCount() + " 题，作答 " + latest.turns() + " 次）。"
                                + "可以查看问答记录，并据此生成面试评价。",
                        "INTERVIEW");
                changed = true;
            }
            Map<String, Object> view = viewWithStatus(load(applicationId), application);
            view.put("changed", changed);
            return view;
        }
    }

    /**
     * 面试官这一轮已经说出来的话。候选人发出回答后，页面在等回复的这段时间里每隔一小会儿来取一次，
     * 边生成边显示。取不到（这一轮不在生成，或者 agent-service 没有回应）就当没有，不影响正常的等待
     */
    public Map<String, Object> streaming(Long applicationId) {
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!application.getSeekerId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该投递记录");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("phase", "none");
        result.put("partial", "");
        try {
            Result<Map<String, Object>> turn = agentFeignClient.streamPartial(applicationId);
            if (turn != null && turn.getCode() == 200 && turn.getData() != null
                    && turn.getData().get("phase") instanceof String phase
                    && turn.getData().get("partial") instanceof String partial) {
                result.put("phase", phase);
                result.put("partial", partial);
            }
        } catch (RuntimeException e) {
            log.debug("读取面试官正在生成的话失败: {}", e.getMessage());
        }
        return result;
    }

    /** 查看某条投递的 AI 文字面试记录（候选人本人、收到这份投递的 HR、管理员）；带上投递状态，页面据此判断“完成面试”点没点过 */
    public Map<String, Object> records(Long applicationId) {
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean allowed = "ADMIN".equals(role)
                || ("SEEKER".equals(role) && userId.equals(application.getSeekerId()))
                || ("HR".equals(role) && userId.equals(application.getHrUserId()));
        if (!allowed) {
            throw new BusinessException(403, "无权查看该投递记录的面试记录");
        }
        return viewWithStatus(load(applicationId), application);
    }

    /** 把最近一轮 AI 文字面试整理成“问：…答：…”的文本，HR 可以直接拿去生成评价 */
    public Map<String, Object> transcript(Long applicationId) {
        Map<String, Object> records = records(applicationId);
        Map<String, Object> transcript = new LinkedHashMap<>();
        transcript.put("status", records.get("status"));
        transcript.put("sessionNo", records.get("sessionNo"));
        transcript.put("current", records.get("current"));
        transcript.put("questionCount", records.get("questionCount"));
        transcript.put("turns", records.get("turns"));
        transcript.put("source", records.get("source"));
        transcript.put("text", transcriptText(records));
        return transcript;
    }

    /** 评价用的对话文本；这条投递还没有面试记录时返回 null。不做权限校验，由评价服务在确认 HR 身份后调用 */
    public String transcriptText(Long applicationId) {
        Map<String, Object> records = view(load(applicationId));
        if (STATUS_NONE.equals(records.get("status"))) {
            return null;
        }
        return transcriptText(records);
    }

    /** 当前求职者每条投递的 AI 面试进度，给“我的投递”列表标进度用 */
    public List<Map<String, Object>> summary() {
        List<Application> applications = applicationMapper.selectList(new LambdaQueryWrapper<Application>()
                .eq(Application::getSeekerId, UserContext.userId()));
        if (applications.isEmpty()) {
            return List.of();
        }
        List<Long> ids = applications.stream().map(Application::getId).toList();
        Map<Long, Long> questionCounts = questionMapper.selectList(new LambdaQueryWrapper<InterviewQuestion>()
                        .in(InterviewQuestion::getApplicationId, ids)).stream()
                .collect(Collectors.groupingBy(InterviewQuestion::getApplicationId, Collectors.counting()));
        Map<Long, List<InterviewChatMessage>> byApplication = chatMapper.selectList(
                        new LambdaQueryWrapper<InterviewChatMessage>().in(InterviewChatMessage::getApplicationId, ids)
                                .orderByAsc(InterviewChatMessage::getId)).stream()
                .collect(Collectors.groupingBy(InterviewChatMessage::getApplicationId, LinkedHashMap::new,
                        Collectors.toList()));
        List<Map<String, Object>> result = new ArrayList<>();
        for (Application application : applications) {
            Progress progress = progress(byApplication.getOrDefault(application.getId(), List.of()),
                    questionCounts.getOrDefault(application.getId(), 0L).intValue());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("applicationId", application.getId());
            item.put("status", progress.status());
            item.put("sessionNo", progress.sessionNo());
            item.put("current", progress.current());
            item.put("questionCount", progress.questionCount());
            item.put("source", progress.source());
            result.add(item);
        }
        return result;
    }

    // ============================================================
    // 内部
    // ============================================================

    private Application ownActiveApplication(Long applicationId) {
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        if (!application.getSeekerId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该投递记录");
        }
        if (!CHAT_ALLOWED.contains(application.getStatus())) {
            throw new BusinessException(400, "投递已结束，无法进行 AI 面试");
        }
        return application;
    }

    private Object lockFor(Long applicationId) {
        return locks[(int) (Math.abs(applicationId) % locks.length)];
    }

    private List<InterviewQuestion> ensureQuestions(Application application) {
        List<InterviewQuestion> questions = plan(application.getId());
        // 还没有面试题（HR 没点过生成）就先按岗位和档案出一套，否则面试官无题可问
        return questions.isEmpty() ? questionService.generateForApplication(application) : questions;
    }

    private List<InterviewQuestion> plan(Long applicationId) {
        return questionMapper.selectList(new LambdaQueryWrapper<InterviewQuestion>()
                .eq(InterviewQuestion::getApplicationId, applicationId)
                .orderByAsc(InterviewQuestion::getSort));
    }

    private Progress load(Long applicationId) {
        List<InterviewChatMessage> messages = chatMapper.selectList(new LambdaQueryWrapper<InterviewChatMessage>()
                .eq(InterviewChatMessage::getApplicationId, applicationId)
                .orderByAsc(InterviewChatMessage::getId));
        return progress(messages, plan(applicationId).size());
    }

    /** 只看最近一轮的消息，从中推出：进行到第几题、追问了几次、是否结束 */
    static Progress progress(List<InterviewChatMessage> all, int questionCount) {
        int sessionNo = all.stream().mapToInt(InterviewChatMessage::getSessionNo).max().orElse(0);
        List<InterviewChatMessage> messages = sessionNo == 0 ? List.of()
                : all.stream().filter(m -> m.getSessionNo() == sessionNo).toList();
        int current = 0;
        int probes = 0;
        int turns = 0;
        for (InterviewChatMessage message : messages) {
            if (InterviewChatMessage.ROLE_CANDIDATE.equals(message.getRole())) {
                turns++;
            }
            if (InterviewChatMessage.ROLE_INTERVIEWER.equals(message.getRole()) && message.getQuestionNo() != null) {
                current = message.getQuestionNo() + 1;
                probes = InterviewChatMessage.ACTION_PROBE.equals(message.getAction()) ? probes + 1 : 0;
            }
        }
        String status = messages.isEmpty() ? STATUS_NONE
                : last(messages).getAction() != null && END_ACTIONS.contains(last(messages).getAction())
                ? STATUS_FINISHED : STATUS_ACTIVE;
        String source = messages.stream().map(InterviewChatMessage::getSource).filter(Objects::nonNull)
                .findFirst().orElse(null);
        return new Progress(sessionNo, status, current, questionCount, probes, turns, source, messages);
    }

    private static InterviewChatMessage last(Progress progress) {
        return last(progress.messages());
    }

    /** 候选人这边主动收尾：记一条系统消息，进度据此变成“已结束” */
    private void endByCandidate(Progress progress) {
        String text = progress.turns() == 0
                ? "候选人主动结束了面试，没有作答。"
                : "候选人主动结束了面试，作答进行到第 " + progress.current() + " / " + progress.questionCount() + " 题。";
        chatMapper.insert(message(progress.messages().get(0).getApplicationId(), progress.sessionNo(),
                InterviewChatMessage.ROLE_SYSTEM, InterviewChatMessage.ACTION_FINISH, progress.current() - 1, text, null));
    }

    private static InterviewChatMessage last(List<InterviewChatMessage> messages) {
        return messages.get(messages.size() - 1);
    }

    /** 面试官的开场白：说的是什么，是模型写的还是模板话术 */
    private record Opening(String message, String source) {
    }

    /**
     * 问 agent-service 的面试官开场白。问不到（智能服务没在运行、回答用不了）就返回空，由调用方用模板开场白：
     * 开始一次面试不能因为智能服务不在而失败
     */
    private Optional<Opening> askOpening(Application application, Job job, List<InterviewQuestion> questions) {
        Resume resume = application.getResumeId() == null ? null : resumeMapper.selectById(application.getResumeId());
        List<Map<String, Object>> plan = new ArrayList<>();
        for (InterviewQuestion question : questions) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", question.getCategory());
            item.put("question", question.getContent());
            item.put("referenceAnswer", question.getReferenceAnswer());
            plan.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobTitle", job == null ? "" : job.getTitle());
        body.put("jobDescription", job == null ? "" : job.getDescription());
        body.put("jobRequirements", job == null ? "" : job.getRequirements());
        body.put("profile", CandidateProfiles.of(resume));
        body.put("questions", plan);
        body.put("refId", application.getId());
        Result<Map<String, Object>> result;
        try {
            result = agentFeignClient.interviewOpen(body);
        } catch (RuntimeException e) {
            log.warn("面试官没能生成开场白，改用模板: {}", e.getMessage());
            return Optional.empty();
        }
        if (result == null || result.getCode() != 200 || result.getData() == null) {
            return Optional.empty();
        }
        Map<String, Object> data = result.getData();
        String message = data.get("message") == null ? "" : String.valueOf(data.get("message")).trim();
        // 开场白必须原样问到第一题，否则后面的进度和题目计划对不上
        if (message.isEmpty() || !asksAsWritten(message, questions.get(0).getContent())) {
            log.warn("面试官的开场白没有原样说出第一题，改用模板: {}", message);
            return Optional.empty();
        }
        Object source = data.get("source");
        return Optional.of(new Opening(message.length() <= OPENING_CHARS ? message : message.substring(0, OPENING_CHARS),
                source instanceof String s && AiSource.isValid(s) ? s : null));
    }

    /** 这段话里是不是原样带着这道题（忽略空白和句末标点） */
    static boolean asksAsWritten(String message, String question) {
        String expected = question == null ? "" : question.replaceAll("\\s+", "").replaceAll("[？?。！!]+$", "");
        return !expected.isEmpty() && message.replaceAll("\\s+", "").contains(expected);
    }

    /** 问 agent-service 的面试官这一轮说什么 */
    private Map<String, Object> askInterviewer(Application application, List<InterviewQuestion> questions,
                                               Progress progress, String answer) {
        Job job = jobMapper.selectById(application.getJobId());
        Resume resume = application.getResumeId() == null ? null : resumeMapper.selectById(application.getResumeId());
        List<Map<String, Object>> plan = new ArrayList<>();
        for (InterviewQuestion question : questions) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", question.getCategory());
            item.put("question", question.getContent());
            item.put("referenceAnswer", question.getReferenceAnswer());
            plan.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobTitle", job == null ? "" : job.getTitle());
        body.put("jobDescription", job == null ? "" : job.getDescription());
        body.put("jobRequirements", job == null ? "" : job.getRequirements());
        // 传候选人档案而不是简历原文
        body.put("profile", CandidateProfiles.of(resume));
        body.put("questions", plan);
        body.put("current", progress.current() - 1);
        body.put("probes", progress.probes());
        body.put("maxProbes", MAX_PROBES);
        body.put("history", history(progress.messages(), answer));
        body.put("refId", application.getId());
        Result<Map<String, Object>> result = agentFeignClient.interviewTurn(body);
        if (result == null || result.getCode() != 200 || result.getData() == null) {
            throw new BusinessException(502, "AI 面试官暂时没有回应，请稍后重试");
        }
        Map<String, Object> data = result.getData();
        String action = data.get("action") == null ? "" : String.valueOf(data.get("action"));
        String message = data.get("message") == null ? "" : String.valueOf(data.get("message")).trim();
        if (!REPLY_ACTIONS.contains(action) || message.isEmpty()) {
            throw new BusinessException(502, "AI 面试官暂时没有回应，请稍后重试");
        }
        Map<String, Object> turn = new LinkedHashMap<>();
        turn.put("action", action);
        turn.put("message", message.length() <= REPLY_CHARS ? message : message.substring(0, REPLY_CHARS));
        // 这句话实际是模型写的还是模板话术，由 agent-service 告诉我们，存下来给页面标来源
        Object source = data.get("source");
        turn.put("source", source instanceof String s && AiSource.isValid(s) ? s : null);
        return turn;
    }

    /** 最近几条一问一答，候选人刚说的这句一定排在最后 */
    static List<Map<String, Object>> history(List<InterviewChatMessage> messages, String answer) {
        int from = Math.max(0, messages.size() - (HISTORY_MESSAGES - 1));
        List<Map<String, Object>> history = new ArrayList<>();
        for (InterviewChatMessage message : messages.subList(from, messages.size())) {
            if (InterviewChatMessage.ROLE_INTERVIEWER.equals(message.getRole())
                    || InterviewChatMessage.ROLE_CANDIDATE.equals(message.getRole())) {
                history.add(Map.of("role", message.getRole(), "content", message.getContent()));
            }
        }
        history.add(Map.of("role", InterviewChatMessage.ROLE_CANDIDATE, "content", answer));
        return history;
    }

    private static String openingText(Job job, InterviewQuestion first) {
        return "你好，我是「" + (job == null ? "" : job.getTitle()) + "」岗位的 AI 面试官。接下来会问你几个问题，"
                + "请结合自己的真实经历作答，回答之后我会根据情况追问。"
                + "第一个问题" + categoryLabel(first) + "：" + first.getContent();
    }

    private static String categoryLabel(InterviewQuestion question) {
        return question.getCategory() == null || question.getCategory().isBlank() ? "" : "（" + question.getCategory() + "）";
    }

    private static InterviewChatMessage message(Long applicationId, int sessionNo, String role, String action,
                                                Integer questionNo, String content, String source) {
        InterviewChatMessage message = new InterviewChatMessage();
        message.setApplicationId(applicationId);
        message.setSessionNo(sessionNo);
        message.setRole(role);
        message.setAction(action);
        message.setQuestionNo(questionNo);
        message.setContent(content);
        message.setSource(source);
        return message;
    }

    private Map<String, Object> view(Progress progress) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("status", progress.status());
        view.put("sessionNo", progress.sessionNo());
        view.put("current", progress.current());
        view.put("questionCount", progress.questionCount());
        view.put("probes", progress.probes());
        view.put("maxProbes", MAX_PROBES);
        view.put("turns", progress.turns());
        view.put("source", progress.source());
        List<Map<String, Object>> messages = new ArrayList<>();
        for (InterviewChatMessage message : progress.messages()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", message.getId());
            item.put("role", message.getRole());
            item.put("action", message.getAction());
            // 给页面看的题号从 1 开始
            item.put("questionNo", message.getQuestionNo() == null ? null : message.getQuestionNo() + 1);
            item.put("content", message.getContent());
            item.put("source", message.getSource());
            item.put("createdAt", message.getCreatedAt());
            messages.add(item);
        }
        view.put("messages", messages);
        return view;
    }

    /** 对话进度加上投递当前的状态：候选人靠它知道“完成面试”能不能点、点过没有 */
    private Map<String, Object> viewWithStatus(Progress progress, Application application) {
        Map<String, Object> view = view(progress);
        view.put("applicationStatus", application.getStatus());
        return view;
    }

    @SuppressWarnings("unchecked")
    private static String transcriptText(Map<String, Object> records) {
        List<Map<String, Object>> messages = (List<Map<String, Object>>) records.get("messages");
        StringBuilder text = new StringBuilder("AI 文字面试记录（第 ").append(records.get("sessionNo")).append(" 轮）：共 ")
                .append(records.get("questionCount")).append(" 题，作答进行到第 ").append(records.get("current"))
                .append(" 题，候选人发言 ").append(records.get("turns")).append(" 次。");
        for (Map<String, Object> message : messages) {
            String role = String.valueOf(message.get("role"));
            String content = String.valueOf(message.get("content"));
            if (InterviewChatMessage.ROLE_INTERVIEWER.equals(role)) {
                text.append("\n问：").append(content);
            } else if (InterviewChatMessage.ROLE_CANDIDATE.equals(role)) {
                text.append("\n答：").append(content);
            } else {
                text.append("\n（").append(content).append("）");
            }
        }
        return text.toString();
    }
}
