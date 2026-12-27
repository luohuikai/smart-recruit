package com.recruit.biz.controller;

import com.recruit.biz.dto.InterviewRequest;
import com.recruit.biz.dto.StatusRequest;
import com.recruit.biz.entity.Interview;
import com.recruit.biz.service.InterviewService;
import com.recruit.common.result.Result;
import com.recruit.common.auth.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 面试预约接口
 */
@RestController
@RequestMapping("/biz/interviews")
@RequiredArgsConstructor
public class InterviewController {

    private final InterviewService interviewService;

    /** HR 预约面试 */
    @RequireRole("HR")
    @PostMapping
    public Result<Interview> create(@Valid @RequestBody InterviewRequest req) {
        return Result.ok(interviewService.create(req));
    }

    /** 求职者查看我的面试 */
    @RequireRole("SEEKER")
    @GetMapping("/my")
    public Result<List<Map<String, Object>>> myList() {
        return Result.ok(interviewService.myList());
    }

    /** HR 查看我安排的面试 */
    @RequireRole("HR")
    @GetMapping("/hr")
    public Result<List<Map<String, Object>>> hrList() {
        return Result.ok(interviewService.hrList());
    }

    /** 面试详情 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/detail/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.ok(interviewService.detail(id));
    }

    /** 更新面试状态: COMPLETED / CANCELLED */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        interviewService.updateStatus(id, req.status());
        return Result.ok();
    }
}
