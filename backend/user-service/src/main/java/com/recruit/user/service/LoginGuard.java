package com.recruit.user.service;

import com.recruit.common.exception.BusinessException;
import com.recruit.common.ratelimit.RedisWindowCounter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Locale;

/**
 * 登录失败保护：同一账号在 lock-minutes 分钟内密码错误达到 max-failures 次后暂时锁定，
 * 锁定期间即使密码正确也拒绝登录，避免被暴力猜解密码。
 *
 * 计数按用户名归一（忽略大小写、去空格）：数据库的用户名比较本身不区分大小写，
 * 用 Admin / admin 轮流尝试不能绕过限制。
 */
@Component
@RequiredArgsConstructor
public class LoginGuard {

    private static final String KEY_PREFIX = "login:fail:";

    private final RedisWindowCounter counter;

    @Value("${login-guard.max-failures:5}")
    private int maxFailures;

    @Value("${login-guard.lock-minutes:15}")
    private int lockMinutes;

    /** 已达到失败上限时拒绝登录 */
    public void assertNotLocked(String username) {
        if (counter.current(key(username)) >= maxFailures) {
            throw new BusinessException(429, "登录失败次数过多，请 " + lockMinutes + " 分钟后再试");
        }
    }

    public void recordFailure(String username) {
        counter.increment(key(username), Duration.ofMinutes(lockMinutes));
    }

    /** 登录成功或密码正确（账号被禁用等其它原因失败）时清零 */
    public void clear(String username) {
        counter.reset(key(username));
    }

    private String key(String username) {
        return KEY_PREFIX + (StringUtils.hasText(username) ? username.trim() : "").toLowerCase(Locale.ROOT);
    }
}
