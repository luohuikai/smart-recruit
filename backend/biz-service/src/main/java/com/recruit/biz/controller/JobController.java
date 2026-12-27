package com.recruit.biz.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.recruit.biz.dto.JobRequest;
import com.recruit.biz.dto.StatusRequest;
import com.recruit.biz.entity.Job;
import com.recruit.biz.service.JobFilters;
import com.recruit.biz.service.JobService;
import com.recruit.biz.service.RecommendationService;
import com.recruit.common.category.JobCategories;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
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
 * 岗位接口: 岗位列表/详情、HR 岗位发布管理、智能推荐、智能匹配
 */
@RestController
@RequestMapping("/biz/jobs")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;
    private final RecommendationService recommendationService;

    /**
     * 已发布岗位列表：搜索 / 城市 / 职位类别，加上筛选面板里的四个条件（学历 education、工作年限 experience、
     * 薪资 salary、公司性质 nature，取值见 GET /biz/jobs/filters），分页
     */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/list")
    public Result<IPage<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) String city,
                                                   @RequestParam(required = false) String category,
                                                   @RequestParam(required = false) String education,
                                                   @RequestParam(required = false) String experience,
                                                   @RequestParam(required = false) String salary,
                                                   @RequestParam(required = false) String nature,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "10") int size) {
        return Result.ok(jobService.publicPage(keyword, city, category,
                JobFilters.Selection.of(education, experience, salary, nature), page, size));
    }

    /** 筛选面板：学历 / 工作年限 / 薪资 / 公司性质各有哪些选项、每个选项下有多少在招岗位（跟着当前的城市、类别变） */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/filters")
    public Result<Map<String, Object>> filters(@RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) String city,
                                               @RequestParam(required = false) String category) {
        return Result.ok(jobService.filterPanel(keyword, city, category));
    }

    /** 职位类别列表：HR 发布岗位时从中选择，也是推荐召回按方向筛岗位用的类别 */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/categories")
    public Result<List<String>> categories() {
        return Result.ok(JobCategories.ALL);
    }

    /** 岗位详情（带发布这份岗位的 HR 和投递数） */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/detail/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.ok(jobService.detail(id));
    }

    /** 相似岗位：详情页底部的“为你推荐” */
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/{id}/similar")
    public Result<List<Map<String, Object>>> similar(@PathVariable Long id) {
        return Result.ok(jobService.similar(id));
    }

    /** 岗位智能推荐（求职者）。30 分钟内重复请求直接取上一次的结果；refresh=true 是页面上的“换一批”，重新算 */
    @RequireRole("SEEKER")
    @GetMapping("/recommend")
    public Result<Map<String, Object>> recommend(@RequestParam(defaultValue = "false") boolean refresh) {
        return Result.ok(recommendationService.recommend(refresh));
    }

    /** 简历与岗位智能匹配（求职者） */
    @RequireRole("SEEKER")
    @GetMapping("/{id}/match")
    public Result<Map<String, Object>> match(@PathVariable Long id, @RequestParam Long resumeId) {
        return Result.ok(recommendationService.match(id, resumeId));
    }

    /** HR 查看自己的岗位列表 */
    @RequireRole("HR")
    @GetMapping("/my")
    public Result<IPage<Job>> myJobs(@RequestParam(required = false) String status,
                                     @RequestParam(required = false) String keyword,
                                     @RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "10") int size) {
        return Result.ok(jobService.hrPage(status, keyword, page, size));
    }

    /** HR 发布岗位 */
    @RequireRole("HR")
    @PostMapping
    public Result<Job> create(@Valid @RequestBody JobRequest req) {
        return Result.ok(jobService.create(req));
    }

    /** HR 修改岗位 */
    @RequireRole("HR")
    @PutMapping("/{id}")
    public Result<Job> update(@PathVariable Long id, @Valid @RequestBody JobRequest req) {
        return Result.ok(jobService.update(id, req));
    }

    /** 修改岗位状态（上架/下架/草稿） */
    @RequireRole({"HR", "ADMIN"})
    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        jobService.updateStatus(id, req.status());
        return Result.ok();
    }

    /** HR 用 AI 把岗位内容整理成岗位介绍：只返回草稿，HR 核对后随岗位一起保存 */
    @RequireRole("HR")
    @PostMapping("/detail/ai")
    public Result<Map<String, Object>> generateDetail(@Valid @RequestBody JobRequest req) {
        return Result.ok(jobService.generateDetail(req));
    }
}
