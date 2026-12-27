package com.recruit.biz.controller;

import com.recruit.biz.service.StatsService;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 招聘统计分析接口
 */
@RestController
@RequestMapping("/biz/stats")
@RequiredArgsConstructor
public class StatsController {

    private final StatsService statsService;

    @GetMapping("/hr/overview")
    @RequireRole("HR")
    public Result<Map<String, Object>> hrOverview() {
        return Result.ok(statsService.hrOverview());
    }

    @GetMapping("/admin/overview")
    @RequireRole("ADMIN")
    public Result<Map<String, Object>> adminOverview() {
        return Result.ok(statsService.adminOverview());
    }
}
