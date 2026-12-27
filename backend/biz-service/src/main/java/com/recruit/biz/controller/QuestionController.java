package com.recruit.biz.controller;

import com.recruit.biz.dto.QuestionGenerateRequest;
import com.recruit.biz.entity.InterviewQuestion;
import com.recruit.biz.service.QuestionService;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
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
 * AI 面试题接口
 */
@RestController
@RequestMapping("/biz/questions")
@RequiredArgsConstructor
public class QuestionController {

    private final QuestionService questionService;

    /** HR 为候选人生成 AI 面试题（重新生成会覆盖） */
    @RequireRole("HR")
    @PostMapping("/generate")
    public Result<List<InterviewQuestion>> generate(@Valid @RequestBody QuestionGenerateRequest req) {
        return Result.ok(questionService.generate(req.applicationId()));
    }

    /** 查看某候选人的面试题（参考答案仅 HR / 管理员可见） */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/list")
    public Result<List<Map<String, Object>>> list(@RequestParam Long applicationId) {
        return Result.ok(questionService.listByApplication(applicationId));
    }
}
