package com.recruit.biz.controller;

import com.recruit.biz.dto.EvaluateRequest;
import com.recruit.biz.service.EvaluationService;
import com.recruit.common.result.Result;
import com.recruit.common.auth.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * AI 面试评价接口
 */
@RestController
@RequestMapping("/biz/evaluations")
@RequiredArgsConstructor
public class EvaluationController {

    private final EvaluationService evaluationService;

    /** HR 提交面试问答记录，AI 生成评价 */
    @RequireRole("HR")
    @PostMapping("/generate")
    public Result<Map<String, Object>> generate(@Valid @RequestBody EvaluateRequest req) {
        return Result.ok(evaluationService.generate(req));
    }

    /** 查询某场面试的 AI 评价（无评价返回 data=null） */
    @RequireRole({"HR", "ADMIN"})
    @GetMapping("/by-interview/{interviewId}")
    public Result<Map<String, Object>> getByInterview(@PathVariable Long interviewId) {
        return Result.ok(evaluationService.getByInterview(interviewId));
    }

    /** 面试复核：拿着最新一份评价去核对问答记录和简历，指出对不上的地方。只提建议、不改分，HR 主动点才调 */
    @RequireRole("HR")
    @PostMapping("/{interviewId}/review")
    public Result<Map<String, Object>> review(@PathVariable Long interviewId) {
        return Result.ok(evaluationService.review(interviewId));
    }
}
