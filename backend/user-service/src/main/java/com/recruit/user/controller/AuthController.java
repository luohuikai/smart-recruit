package com.recruit.user.controller;

import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import com.recruit.user.dto.LoginRequest;
import com.recruit.user.dto.LoginResponse;
import com.recruit.user.dto.RegisterHrRequest;
import com.recruit.user.dto.RegisterSeekerRequest;
import com.recruit.user.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 认证接口: 求职者/HR 注册登录、管理员登录（共用 /login）、登出、当前用户信息
 */
@RestController
@RequestMapping("/user/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /** 求职者注册（注册成功直接返回 token，自动登录） */
    @PostMapping("/register/seeker")
    public Result<LoginResponse> registerSeeker(@Valid @RequestBody RegisterSeekerRequest req) {
        return Result.ok(authService.registerSeeker(req));
    }

    /** 企业HR注册 */
    @PostMapping("/register/hr")
    public Result<LoginResponse> registerHr(@Valid @RequestBody RegisterHrRequest req) {
        return Result.ok(authService.registerHr(req));
    }

    /** 三端统一登录（根据账号角色区分） */
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        return Result.ok(authService.login(req));
    }

    /** 退出登录（三种角色都会退出） */
    @PostMapping("/logout")
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    public Result<Void> logout() {
        authService.logout();
        return Result.ok();
    }

    /** 当前登录用户信息（含求职者档案 / 企业信息） */
    @GetMapping("/info")
    @RequireRole({"SEEKER", "HR", "ADMIN"})
    public Result<Map<String, Object>> info() {
        return Result.ok(authService.info());
    }
}
