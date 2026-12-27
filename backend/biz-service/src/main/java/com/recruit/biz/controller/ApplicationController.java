package com.recruit.biz.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.recruit.biz.dto.ApplyRequest;
import com.recruit.biz.dto.StatusRequest;
import com.recruit.biz.entity.Application;
import com.recruit.biz.service.AgentTraceService;
import com.recruit.biz.service.ApplicationService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 在线投递接口
 */
@RestController
@RequestMapping("/biz/applications")
@RequiredArgsConstructor
public class ApplicationController {

    private final ApplicationService applicationService;
    private final AgentTraceService agentTraceService;

    /** 求职者投递岗位 */
    @RequireRole("SEEKER")
    @PostMapping("/apply")
    public Result<Application> apply(@Valid @RequestBody ApplyRequest req) {
        return Result.ok(applicationService.apply(req));
    }

    /** 求职者查看我的投递 */
    @RequireRole("SEEKER")
    @GetMapping("/my")
    public Result<List<Map<String, Object>>> myList() {
        return Result.ok(applicationService.myList());
    }

    /** HR 查看收到的投递 */
    @RequireRole("HR")
    @GetMapping("/hr/list")
    public Result<IPage<Map<String, Object>>> hrList(@RequestParam(required = false) Long jobId,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "10") int size) {
        return Result.ok(applicationService.hrPage(jobId, status, page, size));
    }

    /** 投递详情（含候选人信息、简历文本、AI 匹配分） */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/detail/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.ok(applicationService.detail(id));
    }

    /** 这份投递的智能体协作记录：哪些智能体处理过它、每一步的来源、耗时、用量、产出和交给了谁 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/{id}/agents")
    public Result<Map<String, Object>> agents(@PathVariable Long id) {
        return Result.ok(agentTraceService.trace(id));
    }

    /** HR 更新投递状态 */
    @RequireRole("HR")
    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        applicationService.updateStatus(id, req.status());
        return Result.ok();
    }

    /** 求职者撤回投递 */
    @RequireRole("SEEKER")
    @PutMapping("/{id}/withdraw")
    public Result<Void> withdraw(@PathVariable Long id) {
        applicationService.withdraw(id);
        return Result.ok();
    }
}
