package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.biz.entity.Notification;
import com.recruit.biz.mapper.NotificationMapper;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 消息通知服务
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationMapper notificationMapper;

    public void send(Long userId, String title, String content, String type) {
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setTitle(title);
        notification.setContent(content);
        notification.setType(type);
        notification.setIsRead(0);
        notificationMapper.insert(notification);
    }

    public IPage<Notification> page(int page, int size) {
        return notificationMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, UserContext.userId())
                        .orderByDesc(Notification::getId));
    }

    public long unreadCount() {
        return notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, UserContext.userId())
                .eq(Notification::getIsRead, 0));
    }

    public void read(Long id) {
        Notification notification = notificationMapper.selectById(id);
        if (notification == null) {
            throw new BusinessException(404, "消息不存在");
        }
        if (!notification.getUserId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该消息");
        }
        notification.setIsRead(1);
        notificationMapper.updateById(notification);
    }

    public void readAll() {
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getUserId, UserContext.userId())
                .eq(Notification::getIsRead, 0)
                .set(Notification::getIsRead, 1));
    }
}
