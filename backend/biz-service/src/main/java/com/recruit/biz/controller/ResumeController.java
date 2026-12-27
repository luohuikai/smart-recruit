package com.recruit.biz.controller;

import com.recruit.biz.entity.Resume;
import com.recruit.biz.service.ResumeService;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 简历接口: 上传与解析、我的简历、设为默认、删除、重新解析
 */
@RestController
@RequestMapping("/biz/resumes")
@RequiredArgsConstructor
public class ResumeController {

    private final ResumeService resumeService;

    /** 上传简历并 AI 解析（multipart/form-data, 字段名 file） */
    @RequireRole("SEEKER")
    @PostMapping("/upload")
    public Result<Resume> upload(@RequestParam("file") MultipartFile file) {
        return Result.ok(resumeService.upload(file));
    }

    /** 求职者查看自己的简历列表 */
    @RequireRole("SEEKER")
    @GetMapping("/my")
    public Result<List<Resume>> myList() {
        return Result.ok(resumeService.myList());
    }

    /** 简历详情 */
    @RequireRole({"SEEKER", "HR"})
    @GetMapping("/detail/{id}")
    public Result<Resume> detail(@PathVariable Long id) {
        return Result.ok(resumeService.detail(id));
    }

    /** 设为默认简历 */
    @RequireRole("SEEKER")
    @PutMapping("/{id}/default")
    public Result<Void> setDefault(@PathVariable Long id) {
        resumeService.setDefault(id);
        return Result.ok();
    }

    /** 删除简历 */
    @RequireRole("SEEKER")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        resumeService.delete(id);
        return Result.ok();
    }

    /** 重新 AI 解析 */
    @RequireRole("SEEKER")
    @PostMapping("/{id}/reparse")
    public Result<Resume> reparse(@PathVariable Long id) {
        return Result.ok(resumeService.reparse(id));
    }
}
