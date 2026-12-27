package com.recruit.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.common.auth.AuthInterceptor;
import com.recruit.common.exception.BusinessException;
import com.recruit.user.entity.User;
import com.recruit.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理员用户管理服务
 */
@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserMapper userMapper;
    private final StringRedisTemplate redisTemplate;

    public IPage<User> pageUsers(String keyword, String role, int page, int size) {
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(User::getUsername, keyword)
                    .or().like(User::getNickname, keyword)
                    .or().like(User::getPhone, keyword));
        }
        if (StringUtils.hasText(role)) {
            wrapper.eq(User::getRole, role);
        }
        wrapper.orderByDesc(User::getId);
        return userMapper.selectPage(new Page<>(page, size), wrapper);
    }

    public void updateStatus(Long userId, Integer status) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        if ("ADMIN".equals(user.getRole())) {
            throw new BusinessException(400, "不能修改管理员账号状态");
        }
        user.setStatus(status);
        userMapper.updateById(user);
        if (status != null && status == 0) {
            // 禁用后使登录凭证立即失效
            redisTemplate.delete(AuthInterceptor.TOKEN_REDIS_PREFIX + userId);
        }
    }

    public Map<String, Object> stats() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalUsers", userMapper.selectCount(null));
        result.put("seekerCount", userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getRole, "SEEKER")));
        result.put("hrCount", userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getRole, "HR")));
        result.put("adminCount", userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getRole, "ADMIN")));
        result.put("activeCount", userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getStatus, 1)));
        return result;
    }
}
