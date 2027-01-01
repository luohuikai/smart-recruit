package com.recruit.biz.controller;

import com.recruit.biz.service.AssistantService;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 智能助手：每个登录后的页面右下角的悬浮入口。三种角色都能用；
 * 对话只属于本人（归属在服务里判断），能查哪些数据由角色决定（见 AssistantTools）
 */
@RestController
@RequestMapping("/biz/assistant")
@RequiredArgsConstructor
public class AssistantController {

    private final AssistantService assistantService;

    /** 会话列表，最近的在前 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/conversations")
    public Result<List<Map<String, Object>>> conversations() {
        return Result.ok(assistantService.conversations());
    }

    /** 打开助手：接着最近的一个对话；一个都没有时是空的 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/open")
    public Result<Map<String, Object>> open() {
        return Result.ok(assistantService.open());
    }

    /** 新对话 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @PostMapping("/conversations")
    public Result<Map<String, Object>> create() {
        return Result.ok(assistantService.create());
    }

    /** 某个对话的全部消息 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/conversations/{id}")
    public Result<Map<String, Object>> messages(@PathVariable Long id) {
        return Result.ok(assistantService.messages(id));
    }

    /** 发一句话。请求体 {conversationId, content}，conversationId 为空表示开一个新对话 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @PostMapping("/send")
    public Result<Map<String, Object>> send(@RequestBody Map<String, Object> body) {
        Long conversationId = body.get("conversationId") instanceof Number number ? number.longValue() : null;
        return Result.ok(assistantService.send(conversationId, body.get("content") == null ? "" : String.valueOf(body.get("content"))));
    }

    /** 这一句回答已经说出来的部分；页面在等回答时轮询，边生成边显示 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/conversations/{id}/stream")
    public Result<Map<String, Object>> streaming(@PathVariable Long id) {
        return Result.ok(assistantService.streaming(id));
    }
}
