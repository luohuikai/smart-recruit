package com.recruit.user.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import com.recruit.user.dto.StatusRequest;
import com.recruit.user.entity.User;
import com.recruit.user.service.AdminUserService;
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
 * 管理员 - 用户管理
 */
@RestController
@RequestMapping("/user/admin")
@RequireRole("ADMIN")
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService adminUserService;

    @GetMapping("/users")
    public Result<IPage<User>> pageUsers(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String role,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "10") int size) {
        return Result.ok(adminUserService.pageUsers(keyword, role, page, size));
    }

    @PutMapping("/users/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        adminUserService.updateStatus(id, req.status());
        return Result.ok();
    }

    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        return Result.ok(adminUserService.stats());
    }
}
