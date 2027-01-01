package com.recruit.agent.controller;

import com.recruit.agent.service.TurnStreams;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 服务间读取“AI 面试官这一轮已经说了多少”（/internal/**）：不走用户登录态，由 common 的 ServiceTokenInterceptor
 * 校验 X-Service-Token，网关不路由这个前缀。biz-service 每隔几百毫秒轮询一次，转给候选人页面做流式显示。
 * 谁能看由 biz-service 判断（只有这份投递的候选人本人），这里只负责读。
 */
@RestController
@RequestMapping("/internal/streams")
@RequiredArgsConstructor
public class InternalStreamController {

    private final TurnStreams streams;

    @GetMapping("/{applicationId}")
    public Result<Map<String, Object>> stream(@PathVariable Long applicationId) {
        TurnStreams.Turn turn = streams.turn(applicationId);
        // 这份投递当前没有在生成的回复
        if (turn == null) {
            return Result.ok(Map.of("phase", "none", "partial", ""));
        }
        return Result.ok(turn.toMap());
    }

    /** 智能助手这一句回答已经说出来的部分；谁能看由 biz-service 判断（只有对话的所有者），这里只负责读 */
    @GetMapping("/assistant/{conversationId}")
    public Result<Map<String, Object>> assistantStream(@PathVariable Long conversationId) {
        TurnStreams.Turn turn = streams.turn(TurnStreams.ASSISTANT, conversationId);
        if (turn == null) {
            return Result.ok(Map.of("phase", "none", "partial", ""));
        }
        return Result.ok(turn.toMap());
    }
}
