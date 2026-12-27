package com.recruit.biz.controller;

import com.recruit.biz.dto.InterviewChatRequest;
import com.recruit.biz.dto.InterviewChatSendRequest;
import com.recruit.biz.service.InterviewChatService;
import com.recruit.common.result.Result;
import com.recruit.common.auth.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * AI 文字面试接口：候选人和 AI 面试官对话，记录留给面试评价
 */
@RestController
@RequestMapping("/biz/interviews/chat")
@RequiredArgsConstructor
public class InterviewChatController {

    private final InterviewChatService chatService;

    /** 候选人开始（或继续）一次 AI 面试，面试官提出第 1 题 */
    @RequireRole("SEEKER")
    @PostMapping("/start")
    public Result<Map<String, Object>> start(@Valid @RequestBody InterviewChatRequest req) {
        return Result.ok(chatService.start(req.applicationId()));
    }

    /** 候选人作答，返回面试官的回应和最新进度 */
    @RequireRole("SEEKER")
    @PostMapping("/send")
    public Result<Map<String, Object>> send(@Valid @RequestBody InterviewChatSendRequest req) {
        return Result.ok(chatService.send(req.applicationId(), req.content()));
    }

    /** 候选人主动结束面试 */
    @RequireRole("SEEKER")
    @PostMapping("/finish")
    public Result<Map<String, Object>> finish(@Valid @RequestBody InterviewChatRequest req) {
        return Result.ok(chatService.finish(req.applicationId()));
    }

    /** 候选人点“完成面试”：投递进入“面试中”，“我的投递”里的进度条随之更新；HR 收到通知 */
    @RequireRole("SEEKER")
    @PostMapping("/complete")
    public Result<Map<String, Object>> complete(@Valid @RequestBody InterviewChatRequest req) {
        return Result.ok(chatService.complete(req.applicationId()));
    }

    /** 面试官这一轮正在生成的话：发出回答后轮询它，边生成边显示 */
    @RequireRole("SEEKER")
    @GetMapping("/streaming")
    public Result<Map<String, Object>> streaming(@RequestParam Long applicationId) {
        return Result.ok(chatService.streaming(applicationId));
    }

    /** 某条投递的 AI 面试进度和对话（候选人本人、收到这份投递的 HR、管理员） */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/records")
    public Result<Map<String, Object>> records(@RequestParam Long applicationId) {
        return Result.ok(chatService.records(applicationId));
    }

    /** 最近一轮 AI 面试整理成的“问：…答：…”文本，HR 可以直接拿去生成评价 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/transcript")
    public Result<Map<String, Object>> transcript(@RequestParam Long applicationId) {
        return Result.ok(chatService.transcript(applicationId));
    }

    /** 当前求职者每条投递的 AI 面试进度 */
    @RequireRole("SEEKER")
    @GetMapping("/summary")
    public Result<List<Map<String, Object>>> summary() {
        return Result.ok(chatService.summary());
    }
}
