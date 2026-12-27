package com.recruit.user.controller;

import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import com.recruit.user.dto.ChangePasswordRequest;
import com.recruit.user.dto.CompanyRequest;
import com.recruit.user.dto.SeekerProfileRequest;
import com.recruit.user.entity.Company;
import com.recruit.user.entity.SeekerProfile;
import com.recruit.user.service.ProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 个人中心接口: 求职者档案 / 企业信息 / 修改密码。
 * 谁能调写在 @RequireRole 上，由 AuthInterceptor 统一校验；服务里不再判断角色
 */
@RestController
@RequestMapping("/user/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService;

    @GetMapping("/seeker")
    @RequireRole("SEEKER")
    public Result<SeekerProfile> getSeekerProfile() {
        return Result.ok(profileService.getSeekerProfile());
    }

    @PutMapping("/seeker")
    @RequireRole("SEEKER")
    public Result<SeekerProfile> updateSeekerProfile(@RequestBody SeekerProfileRequest req) {
        return Result.ok(profileService.updateSeekerProfile(req));
    }

    /** 上传简历后，用解析出来的信息补全档案里空着的项（本人填过的保留）。body 是简历的解析结果 */
    @PostMapping("/seeker/fill")
    @RequireRole("SEEKER")
    public Result<Map<String, Object>> fillSeekerProfile(@RequestBody Map<String, Object> parsed) {
        return Result.ok(profileService.fillSeekerProfile(parsed));
    }

    @GetMapping("/company")
    @RequireRole("HR")
    public Result<Company> getCompany() {
        return Result.ok(profileService.getCompany());
    }

    @PutMapping("/company")
    @RequireRole("HR")
    public Result<Company> updateCompany(@Valid @RequestBody CompanyRequest req) {
        return Result.ok(profileService.updateCompany(req));
    }

    @PutMapping("/password")
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req) {
        profileService.changePassword(req);
        return Result.ok();
    }
}
