package com.recruit.agent.controller;

import com.recruit.agent.client.AiPurpose;
import com.recruit.agent.service.AiCall;
import com.recruit.agent.service.AiCallRecorder;
import com.recruit.agent.service.AiService;
import com.recruit.agent.service.AiStatusService;
import com.recruit.agent.service.AssistantService;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * AI 能力接口（由 biz-service 通过 Feign 远程调用，只允许服务间调用）
 *
 * 请求体里可以带 refId：这条 AI 结果关联的业务记录（简历、投递、面试等），只用于调用日志的追溯。
 * 每个接口的返回里都带 aiMeta：结果来自大模型还是本地规则、模型名、耗时、token 用量。
 */
@RestController
@RequestMapping("/agent/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiService aiService;
    private final AiCallRecorder recorder;
    private final AiStatusService statusService;
    private final AssistantService assistantService;

    /**
     * 大模型接入的状态：现在配的是哪个对话模型、哪个向量化模型、配置从哪来。只看配置，不调用大模型，
     * 首页顶部的状态胶囊每次打开都调它
     */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(statusService.status());
    }

    /** 连通性测试：真的各请求一次对话模型和向量化模型，返回耗时、回复和维度；管理员点“测试连接”时才调 */
    @PostMapping("/test")
    public Result<Map<String, Object>> test() {
        return Result.ok(statusService.test());
    }

    /** 简历解析；refId 为简历 ID */
    @PostMapping("/parse-resume")
    public Result<Map<String, Object>> parseResume(@RequestBody Map<String, Object> body) {
        return Result.ok(aiService.parseResume(str(body.get("text")), AiCall.of(AiPurpose.PARSE_RESUME, "RESUME", ref(body))));
    }

    /**
     * 简历与岗位匹配；refId 为岗位 ID。
     * 下游接口收的都是候选人档案（profile），不收简历原文：原文只进上面的解析接口
     */
    @SuppressWarnings("unchecked")
    @PostMapping("/match")
    public Result<Map<String, Object>> match(@RequestBody Map<String, Object> body) {
        Map<String, Object> job = body.get("job") instanceof Map ? (Map<String, Object>) body.get("job") : null;
        return Result.ok(aiService.match(profile(body), job,
                AiCall.of(AiPurpose.MATCH, "JOB", ref(body))));
    }

    /** 岗位智能推荐 */
    @PostMapping("/recommend")
    public Result<Map<String, Object>> recommend(@RequestBody Map<String, Object> body) {
        List<Map<String, Object>> jobs = body.get("jobs") instanceof List
                ? (List<Map<String, Object>>) body.get("jobs") : List.of();
        return Result.ok(aiService.recommend(profile(body), jobs, AiCall.of(AiPurpose.RECOMMEND)));
    }

    /** AI 面试题生成；refId 为投递记录 ID */
    @PostMapping("/questions")
    public Result<Map<String, Object>> questions(@RequestBody Map<String, Object> body) {
        return Result.ok(aiService.generateQuestions(
                str(body.get("jobTitle")),
                str(body.get("jobSkills")),
                str(body.get("jobDescription")),
                str(body.get("jobRequirements")),
                profile(body),
                body.get("count") instanceof Number n ? n.intValue() : 5,
                AiCall.of(AiPurpose.QUESTIONS, "APPLICATION", ref(body))));
    }

    /** AI 面试评价；refId 为面试 ID。questions 是面试题计划（含参考答案要点），问答记录不是按它问的时可以不传 */
    @PostMapping("/evaluate")
    public Result<Map<String, Object>> evaluate(@RequestBody Map<String, Object> body) {
        return Result.ok(aiService.evaluate(
                str(body.get("jobTitle")),
                str(body.get("jobDescription")),
                str(body.get("jobRequirements")),
                maps(body.get("questions")),
                str(body.get("dialogue")),
                AiCall.of(AiPurpose.EVALUATE, "INTERVIEW", ref(body))));
    }

    /**
     * 面试复核：拿着这份面试评价去核对问答记录和简历，指出对不上的地方。只提建议、不改分，HR 在评价页上主动点才调。
     * refId 为面试 ID
     */
    @PostMapping("/interview-review")
    public Result<Map<String, Object>> interviewReview(@RequestBody Map<String, Object> body) {
        return Result.ok(aiService.interviewReview(
                str(body.get("jobTitle")),
                str(body.get("jobRequirements")),
                maps(body.get("questions")),
                str(body.get("dialogue")),
                profile(body),
                body.get("evaluation") instanceof Map ? castMap(body.get("evaluation")) : Map.of(),
                AiCall.of(AiPurpose.INTERVIEW_REVIEW, "INTERVIEW", ref(body))));
    }

    /** AI 面试官的一轮；refId 为投递记录 ID */
    @PostMapping("/interview-turn")
    public Result<Map<String, Object>> interviewTurn(@RequestBody Map<String, Object> body) {
        return Result.ok(aiService.interviewTurn(
                str(body.get("jobTitle")),
                str(body.get("jobDescription")),
                str(body.get("jobRequirements")),
                profile(body),
                maps(body.get("questions")),
                number(body.get("current")),
                number(body.get("probes")),
                number(body.get("maxProbes")),
                maps(body.get("history")),
                AiCall.of(AiPurpose.INTERVIEW_CHAT, "APPLICATION", ref(body))));
    }

    /** AI 文字面试的开场白；refId 为投递记录 ID。流式生成，页面等的时候用 streaming 接口取已经说出来的部分 */
    @PostMapping("/interview-open")
    public Result<Map<String, Object>> interviewOpen(@RequestBody Map<String, Object> body) {
        return Result.ok(aiService.interviewOpening(
                str(body.get("jobTitle")),
                str(body.get("jobDescription")),
                str(body.get("jobRequirements")),
                profile(body),
                maps(body.get("questions")),
                AiCall.of(AiPurpose.INTERVIEW_CHAT, "APPLICATION", ref(body))));
    }

    /**
     * 把岗位内容整理成岗位介绍（职位亮点、关键词、“我们在找谁？”、关键职责）。
     * 只返回草稿，不落库：HR 核对、修改后随岗位一起保存。refId 为岗位 ID，还没保存的岗位可以不传
     */
    @SuppressWarnings("unchecked")
    @PostMapping("/job-detail")
    public Result<Map<String, Object>> jobDetail(@RequestBody Map<String, Object> body) {
        Map<String, Object> job = body.get("job") instanceof Map ? (Map<String, Object>) body.get("job") : Map.of();
        return Result.ok(aiService.jobDetail(job, AiCall.of(AiPurpose.JOB_DETAIL, "JOB", ref(body))));
    }

    /**
     * 智能助手的第一步：判断回答用户这句话需不需要查平台里的数据、用哪个查询。tools 是当前用户能用的工具清单
     * （biz-service 按角色给的），模型只能在清单里选。refId 为对话 ID
     */
    @PostMapping("/assistant-route")
    public Result<Map<String, Object>> assistantRoute(@RequestBody Map<String, Object> body) {
        return Result.ok(assistantService.route(
                str(body.get("question")),
                str(body.get("role")),
                maps(body.get("history")),
                maps(body.get("tools")),
                ref(body),
                AiCall.of(AiPurpose.ASSISTANT_ROUTE, "CONVERSATION", ref(body))));
    }

    /**
     * 智能助手的回答：data 不为空表示查到了数据、按数据回答，为空表示按常识回答。流式生成，
     * 页面在等的时候取 /internal/streams/assistant/{对话ID}。refId 为对话 ID
     */
    @PostMapping("/assistant-answer")
    public Result<Map<String, Object>> assistantAnswer(@RequestBody Map<String, Object> body) {
        return Result.ok(assistantService.answer(
                str(body.get("question")),
                str(body.get("role")),
                maps(body.get("history")),
                str(body.get("toolLabel")),
                str(body.get("data")),
                ref(body),
                AiCall.of(AiPurpose.ASSISTANT_ANSWER, "CONVERSATION", ref(body))));
    }

    /**
     * 查调用日志（只读，不调用大模型）。refs 是业务记录的列表 [{type, id}]，例如一份投递关联的简历、
     * 投递本身和它的面试；返回这些记录上各个智能体的调用，按先后排列
     */
    @PostMapping("/calls")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> calls(@RequestBody Map<String, Object> body) {
        List<Map<String, Object>> refs = body.get("refs") instanceof List ? (List<Map<String, Object>>) body.get("refs") : List.of();
        List<AiCallRecorder.Ref> list = refs.stream()
                .filter(ref -> ref.get("type") instanceof String type && !type.isBlank() && ref.get("id") instanceof Number)
                .map(ref -> new AiCallRecorder.Ref(String.valueOf(ref.get("type")), ((Number) ref.get("id")).longValue()))
                .toList();
        return Result.ok(Map.of("calls", recorder.callsOf(list)));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        return value instanceof List ? (List<Map<String, Object>>) value : List.of();
    }

    private static int number(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> profile(Map<String, Object> body) {
        return body.get("profile") instanceof Map ? (Map<String, Object>) body.get("profile") : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private Long ref(Map<String, Object> body) {
        return body.get("refId") instanceof Number n ? n.longValue() : null;
    }
}
