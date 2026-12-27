package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import com.recruit.biz.util.CandidateProfiles;
import com.recruit.common.ai.AiSource;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 一份投递上的智能体协作记录。
 *
 * <p>七个智能体里有五个先后处理同一份投递：简历解析 → 人岗匹配 → 面试出题 → AI 面试官 → 面试评价。
 * 智能体之间不直接对话，上一步的结果由 biz-service 存下来，作为下一步的输入。
 * 各页面上只看得到自己那一步的结果，看不出这份投递经过了几步、哪一步是大模型做的、
 * 哪一步降级成了本地规则、每一步花了多久、结果交给了谁。这里把它们拼成一条时间线：
 * 调用来自 agent-service 的调用日志（按简历、投递、面试的 ID 关联），产出来自各环节存下的结果。
 * 只读，不调用大模型。
 */
@Service
@RequiredArgsConstructor
public class AgentTraceService {

    /** 协作链上的五步，按先后顺序 */
    private enum Step {
        PARSE_RESUME("简历解析", "读简历原文，整理成只有事实的候选人档案", "档案交给 人岗匹配、面试出题、AI 面试官"),
        MATCH("人岗匹配", "读档案和岗位要求，给出匹配分、优势和差距", "匹配分回写到投递，HR 按它排序"),
        QUESTIONS("面试出题", "读档案和岗位要求，定下面试的题目计划和参考答案", "题目计划交给 AI 面试官和面试评价"),
        INTERVIEW_CHAT("AI 面试官", "按题目计划逐题提问，看回答决定追问还是下一题", "每一轮的问答都存下来，交给面试评价"),
        EVALUATE("面试评价", "逐题对照参考答案核对问答记录，按固定权重算总分", "分数和逐条依据存进面试评价");

        final String label;
        final String does;
        final String handsTo;

        Step(String label, String does, String handsTo) {
            this.label = label;
            this.does = does;
            this.handsTo = handsTo;
        }
    }

    private final ApplicationMapper applicationMapper;
    private final ResumeMapper resumeMapper;
    private final InterviewMapper interviewMapper;
    private final InterviewQuestionMapper questionMapper;
    private final InterviewChatMessageMapper chatMapper;
    private final InterviewEvaluationMapper evaluationMapper;
    private final AgentFeignClient agentFeignClient;

    public Map<String, Object> trace(Long applicationId) {
        Application application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(404, "投递记录不存在");
        }
        // 和查看文字面试记录同一个口径：候选人本人、收到这份投递的 HR、管理员
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean allowed = "ADMIN".equals(role)
                || ("SEEKER".equals(role) && userId.equals(application.getSeekerId()))
                || ("HR".equals(role) && userId.equals(application.getHrUserId()));
        if (!allowed) {
            throw new BusinessException(403, "无权查看该投递的处理过程");
        }

        Resume resume = application.getResumeId() == null ? null : resumeMapper.selectById(application.getResumeId());
        List<Interview> interviews = interviewMapper.selectList(new LambdaQueryWrapper<Interview>()
                .eq(Interview::getApplicationId, applicationId).orderByAsc(Interview::getId));
        List<InterviewQuestion> questions = questionMapper.selectList(new LambdaQueryWrapper<InterviewQuestion>()
                .eq(InterviewQuestion::getApplicationId, applicationId).orderByAsc(InterviewQuestion::getId));
        List<InterviewEvaluation> evaluations = evaluationMapper.selectList(new LambdaQueryWrapper<InterviewEvaluation>()
                .eq(InterviewEvaluation::getApplicationId, applicationId).orderByDesc(InterviewEvaluation::getId));
        long asked = countChat(applicationId, InterviewChatMessage.ROLE_INTERVIEWER, null);
        long answered = countChat(applicationId, InterviewChatMessage.ROLE_CANDIDATE, null);
        long probed = countChat(applicationId, InterviewChatMessage.ROLE_INTERVIEWER, InterviewChatMessage.ACTION_PROBE);

        Map<String, List<Map<String, Object>>> calls = callsOf(resume, applicationId, interviews);
        InterviewEvaluation latestEvaluation = evaluations.isEmpty() ? null : evaluations.get(0);
        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step(Step.PARSE_RESUME, calls, parseOutput(resume), resume == null ? null : resume.getParseSource()));
        steps.add(step(Step.MATCH, calls, matchOutput(application), application.getMatchSource()));
        steps.add(step(Step.QUESTIONS, calls, questionsOutput(questions),
                questions.isEmpty() ? null : questions.get(0).getSource()));
        steps.add(step(Step.INTERVIEW_CHAT, calls, chatOutput(asked, probed, answered), asked == 0 ? null : lastChatSource(applicationId)));
        steps.add(step(Step.EVALUATE, calls, evaluationOutput(evaluations),
                latestEvaluation == null ? null : latestEvaluation.getSource()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("applicationId", applicationId);
        out.put("steps", steps);
        return out;
    }

    private long countChat(Long applicationId, String role, String action) {
        Long count = chatMapper.selectCount(new LambdaQueryWrapper<InterviewChatMessage>()
                .eq(InterviewChatMessage::getApplicationId, applicationId)
                .eq(InterviewChatMessage::getRole, role)
                .eq(action != null, InterviewChatMessage::getAction, action));
        return count == null ? 0 : count;
    }

    /** 最近一句面试官的话是模型说的还是模板话术 */
    private String lastChatSource(Long applicationId) {
        InterviewChatMessage last = chatMapper.selectOne(new LambdaQueryWrapper<InterviewChatMessage>()
                .eq(InterviewChatMessage::getApplicationId, applicationId)
                .eq(InterviewChatMessage::getRole, InterviewChatMessage.ROLE_INTERVIEWER)
                .orderByDesc(InterviewChatMessage::getId).last("LIMIT 1"));
        return last == null ? null : last.getSource();
    }

    /**
     * 调用日志在 agent-service：按简历、投递和每一场面试的 ID 去查，再按用途归组。
     * 这一步只是读日志，拿不到时明确报错，不给一份看起来完整、其实缺了调用记录的时间线
     */
    @SuppressWarnings("unchecked")
    private Map<String, List<Map<String, Object>>> callsOf(Resume resume, Long applicationId, List<Interview> interviews) {
        List<Map<String, Object>> refs = new ArrayList<>();
        if (resume != null) {
            refs.add(Map.of("type", "RESUME", "id", resume.getId()));
        }
        refs.add(Map.of("type", "APPLICATION", "id", applicationId));
        for (Interview interview : interviews) {
            refs.add(Map.of("type", "INTERVIEW", "id", interview.getId()));
        }
        Result<Map<String, Object>> result;
        try {
            result = agentFeignClient.calls(Map.of("refs", refs));
        } catch (RuntimeException e) {
            throw new BusinessException(500, "智能体调用记录暂不可用");
        }
        if (result == null || result.getCode() != 200 || !(result.getData() instanceof Map<?, ?> data)
                || !(data.get("calls") instanceof List<?> rows)) {
            throw new BusinessException(500, "智能体调用记录暂不可用");
        }
        Map<String, List<Map<String, Object>>> calls = new HashMap<>();
        for (Object row : rows) {
            if (row instanceof Map<?, ?> map && map.get("purpose") instanceof String purpose) {
                calls.computeIfAbsent(purpose, key -> new ArrayList<>()).add((Map<String, Object>) map);
            }
        }
        return calls;
    }

    /**
     * 一步的记录。runs 是这一步的调用次数（AI 面试官每轮一次，所以可能很多次）；
     * 来源和模型取最近一次的，降级成规则的次数单独记。没有调用日志的（比如演示数据导入的投递），
     * 来源用存下来的结果上的来源标记
     */
    private static Map<String, Object> step(Step step, Map<String, List<Map<String, Object>>> calls, String output,
                                            String storedSource) {
        List<Map<String, Object>> runs = calls.getOrDefault(step.name(), List.of());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("purpose", step.name());
        out.put("name", step.label);
        out.put("does", step.does);
        out.put("handsTo", step.handsTo);
        out.put("output", output);
        out.put("runs", runs.size());
        if (runs.isEmpty()) {
            out.put("source", storedSource);
            return out;
        }
        Map<String, Object> latest = runs.get(runs.size() - 1);
        out.put("source", latest.get("source"));
        out.put("model", latest.get("model"));
        out.put("fallbackReason", latest.get("fallbackReason"));
        out.put("ruleRuns", runs.stream().filter(run -> AiSource.RULE.equals(run.get("source"))).count());
        out.put("latencyMs", total(runs, "latencyMs"));
        out.put("promptTokens", total(runs, "promptTokens"));
        out.put("completionTokens", total(runs, "completionTokens"));
        out.put("at", runs.get(0).get("at"));
        return out;
    }

    /** 各次调用的合计；一次都没记到用时为 null */
    private static Integer total(List<Map<String, Object>> runs, String key) {
        int sum = 0;
        boolean any = false;
        for (Map<String, Object> run : runs) {
            if (run.get(key) instanceof Number number) {
                sum += number.intValue();
                any = true;
            }
        }
        return any ? sum : null;
    }

    private static String parseOutput(Resume resume) {
        if (resume == null) {
            return "这份投递没有关联简历";
        }
        Map<String, Object> profile = CandidateProfiles.parse(resume.getParsedJson());
        if (profile == null) {
            return "简历还没有解析";
        }
        List<String> skills = profile.get("skills") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList() : List.of();
        if (skills.isEmpty()) {
            return "简历里没有解析出技能";
        }
        return "从简历原文里解析出 " + skills.size() + " 项技能："
                + String.join("、", skills.subList(0, Math.min(6, skills.size()))) + (skills.size() > 6 ? " 等" : "");
    }

    private static String matchOutput(Application application) {
        Integer score = application.getMatchScore();
        if (score == null) {
            return "投递后异步算分，还没有结果";
        }
        String summary = application.getMatchSummary();
        return "匹配分 " + score + (summary == null || summary.isBlank() ? "" : "：" + cut(summary, 80));
    }

    private static String questionsOutput(List<InterviewQuestion> questions) {
        if (questions.isEmpty()) {
            return "还没有出题";
        }
        Map<String, Long> byCategory = questions.stream().collect(Collectors.groupingBy(
                question -> question.getCategory() == null ? "未分类" : question.getCategory(), LinkedHashMap::new, Collectors.counting()));
        return "生成了 " + questions.size() + " 道题（" + byCategory.entrySet().stream()
                .map(entry -> entry.getKey() + " " + entry.getValue()).collect(Collectors.joining("、")) + "）";
    }

    private static String chatOutput(long asked, long probed, long answered) {
        if (asked == 0) {
            return "候选人还没有进行 AI 文字面试";
        }
        return "面试官提问 " + asked + " 轮" + (probed > 0 ? "，其中追问 " + probed + " 次" : "")
                + "，候选人回答 " + answered + " 次";
    }

    private static String evaluationOutput(List<InterviewEvaluation> evaluations) {
        if (evaluations.isEmpty()) {
            return "还没有生成面试评价";
        }
        InterviewEvaluation latest = evaluations.get(0);
        String suggestion = latest.getSuggestion();
        return "面试评价 " + (latest.getOverallScore() == null ? "没有总分" : latest.getOverallScore() + " 分")
                + (suggestion == null || suggestion.isBlank() ? "" : "：" + cut(suggestion, 60))
                + (evaluations.size() > 1 ? "（生成过 " + evaluations.size() + " 次，这里是最近一次）" : "");
    }

    private static String cut(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length) + "…";
    }
}
