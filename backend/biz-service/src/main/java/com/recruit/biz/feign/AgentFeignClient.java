package com.recruit.biz.feign;

import com.recruit.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

/**
 * agent-service 远程调用客户端（Feign）
 */
@FeignClient(name = "agent-service")
public interface AgentFeignClient {

    @PostMapping("/agent/ai/parse-resume")
    Result<Map<String, Object>> parseResume(@RequestBody Map<String, Object> body);

    @PostMapping("/agent/ai/match")
    Result<Map<String, Object>> match(@RequestBody Map<String, Object> body);

    @PostMapping("/agent/ai/recommend")
    Result<Map<String, Object>> recommend(@RequestBody Map<String, Object> body);

    @PostMapping("/agent/ai/questions")
    Result<Map<String, Object>> questions(@RequestBody Map<String, Object> body);

    /** AI 面试官的一轮：候选人作答后，决定追问、进入下一题还是结束 */
    @PostMapping("/agent/ai/interview-turn")
    Result<Map<String, Object>> interviewTurn(@RequestBody Map<String, Object> body);

    /** AI 文字面试的开场白：面试官打个招呼、原样说出第一题。流式生成，页面等的时候取 streaming 接口显示 */
    @PostMapping("/agent/ai/interview-open")
    Result<Map<String, Object>> interviewOpen(@RequestBody Map<String, Object> body);

    @PostMapping("/agent/ai/evaluate")
    Result<Map<String, Object>> evaluate(@RequestBody Map<String, Object> body);

    /** 面试复核：拿着这份评价去核对问答记录和简历，指出对不上的地方。只提建议、不改分 */
    @PostMapping("/agent/ai/interview-review")
    Result<Map<String, Object>> interviewReview(@RequestBody Map<String, Object> body);

    /** 查调用日志：这些业务记录（简历、投递、面试）上各个智能体调用过多少次、来源、耗时和用量。只读 */
    @PostMapping("/agent/ai/calls")
    Result<Map<String, Object>> calls(@RequestBody Map<String, Object> body);

    /** 大模型接入状态：配的是哪个对话模型、哪个向量化模型、配置从哪来。只看配置，不调用大模型 */
    @GetMapping("/agent/ai/status")
    Result<Map<String, Object>> status();

    /** 连通性测试：真的各请求一次对话模型和向量化模型，返回耗时、回复和维度 */
    @PostMapping("/agent/ai/test")
    Result<Map<String, Object>> test();

    /** 把岗位内容整理成岗位介绍（职位亮点、关键词、“我们在找谁？”、关键职责）。只返回草稿，不落库 */
    @PostMapping("/agent/ai/job-detail")
    Result<Map<String, Object>> jobDetail(@RequestBody Map<String, Object> body);

    /**
     * 登记投递后的匹配算分任务，agent-service 立即返回任务 ID，分数算好后通过 biz-service 的 /internal 接口回写。
     * 这是服务间的内部调用：请求线程里有没有用户登录态都可以
     */
    @PostMapping("/internal/tasks/match-application")
    Result<Map<String, Object>> enqueueMatchApplication(@RequestBody Map<String, Object> body);

    /**
     * 读 AI 面试官这一轮正在生成的话（只读，不调用大模型，也不占限流次数）。
     * 页面在等面试官回复的时候轮询它，把已经生成出来的部分先显示出来
     */
    @GetMapping("/internal/streams/{applicationId}")
    Result<Map<String, Object>> streamPartial(@PathVariable("applicationId") Long applicationId);

    /**
     * 智能助手的第一步：判断回答用户这句话需不需要查平台里的数据、用哪个查询。
     * 模型只能在请求里给的清单（按角色）里选；refId 为对话 ID
     */
    @PostMapping("/agent/ai/assistant-route")
    Result<Map<String, Object>> assistantRoute(@RequestBody Map<String, Object> body);

    /** 智能助手的回答：有数据按数据回答，没数据按常识回答。流式生成，页面在等的时候取 assistantStreamPartial */
    @PostMapping("/agent/ai/assistant-answer")
    Result<Map<String, Object>> assistantAnswer(@RequestBody Map<String, Object> body);

    /** 智能助手这一句回答已经说出来的部分（只读，不调用大模型） */
    @GetMapping("/internal/streams/assistant/{conversationId}")
    Result<Map<String, Object>> assistantStreamPartial(@PathVariable("conversationId") Long conversationId);
}
