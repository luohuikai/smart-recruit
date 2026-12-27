package com.recruit.biz.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.recruit.biz.dto.StatusRequest;
import com.recruit.biz.service.AdminService;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理员 - 系统数据监管（岗位/企业，以及投递、面试、人才库三个只读列表）
 */
@RestController
@RequestMapping("/biz/admin")
@RequireRole("ADMIN")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/jobs")
    public Result<IPage<Map<String, Object>>> jobs(@RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) String status,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "10") int size) {
        return Result.ok(adminService.jobPage(keyword, status, page, size));
    }

    @PutMapping("/jobs/{id}/status")
    public Result<Void> updateJobStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        adminService.updateJobStatus(id, req.status());
        return Result.ok();
    }

    @GetMapping("/companies")
    public Result<IPage<Map<String, Object>>> companies(@RequestParam(required = false) String keyword,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "10") int size) {
        return Result.ok(adminService.companyPage(keyword, page, size));
    }

    // 首页“平台投递总数 / 平台面试总数 / 人才库记录总数”三张卡片点进去看到的列表，都是只读

    @GetMapping("/applications")
    public Result<IPage<Map<String, Object>>> applications(@RequestParam(required = false) String keyword,
                                                           @RequestParam(required = false) String status,
                                                           @RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "10") int size) {
        return Result.ok(adminService.applicationPage(keyword, status, page, size));
    }

    @GetMapping("/interviews")
    public Result<IPage<Map<String, Object>>> interviews(@RequestParam(required = false) String keyword,
                                                         @RequestParam(required = false) String status,
                                                         @RequestParam(defaultValue = "1") int page,
                                                         @RequestParam(defaultValue = "10") int size) {
        return Result.ok(adminService.interviewPage(keyword, status, page, size));
    }

    @GetMapping("/talents")
    public Result<IPage<Map<String, Object>>> talents(@RequestParam(required = false) String keyword,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "10") int size) {
        return Result.ok(adminService.talentPage(keyword, page, size));
    }
}
