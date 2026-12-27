package com.recruit.biz.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.recruit.biz.entity.Notification;
import com.recruit.biz.service.NotificationService;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 消息通知接口（三端通用）
 */
@RestController
@RequestMapping("/biz/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/list")
    public Result<IPage<Notification>> list(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(notificationService.page(page, size));
    }

    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @GetMapping("/unread-count")
    public Result<Map<String, Object>> unreadCount() {
        return Result.ok(Map.of("count", notificationService.unreadCount()));
    }

    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @PutMapping("/{id}/read")
    public Result<Void> read(@PathVariable Long id) {
        notificationService.read(id);
        return Result.ok();
    }

    @RequireRole({"SEEKER", "HR", "ADMIN"})
    @PutMapping("/read-all")
    public Result<Void> readAll() {
        notificationService.readAll();
        return Result.ok();
    }
}
