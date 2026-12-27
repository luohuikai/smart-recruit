package com.recruit.common.ratelimit;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 基于 Redis 的固定窗口计数器：每次调用计数加一，首次调用时设置窗口过期时间。
 * INCR 与 EXPIRE 放在同一段 Lua 脚本里保证原子性，避免进程在两步之间退出导致 key 永不过期。
 *
 * 用途：接口限流（AI 接口）、登录失败次数限制。
 */
@Component
@RequiredArgsConstructor
public class RedisWindowCounter {

    private static final RedisScript<Long> INCR_WITH_EXPIRE = RedisScript.of(
            "local c = redis.call('INCR', KEYS[1]) "
                    + "if c == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end "
                    + "return c",
            Long.class);

    private final StringRedisTemplate redisTemplate;

    /** 计数加一，返回窗口内的当前计数 */
    public long increment(String key, Duration window) {
        Long count = redisTemplate.execute(INCR_WITH_EXPIRE, List.of(key), String.valueOf(window.toSeconds()));
        return count == null ? 1 : count;
    }

    /** 当前计数；key 不存在时为 0 */
    public long current(String key) {
        String value = redisTemplate.opsForValue().get(key);
        if (value == null) {
            return 0;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 清零（例如登录成功后清除失败计数） */
    public void reset(String key) {
        redisTemplate.delete(key);
    }
}
