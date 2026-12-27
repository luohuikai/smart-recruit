package com.recruit.biz.service;

import com.recruit.common.cache.CacheKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 岗位浏览量的去重：同一个人同一天看同一个岗位，只计一次。
 *
 * 做法是在 Redis 里放一个“某人某天看过某岗位”的标记（SET NX，带过期时间），放得进去才算第一次看。
 * 原来是每打开一次详情就加一，自己反复刷新也能把浏览量刷上去。
 * Redis 不可用时退回原来的做法（每看一次都计），不影响岗位详情本身。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobViewCounter {

    private final StringRedisTemplate redisTemplate;

    /** 这个人今天是不是第一次看这个岗位；是才返回 true，调用方据此把浏览量加一 */
    public boolean firstViewToday(Long jobId, Long userId) {
        String key = CacheKeys.jobViewed(jobId, userId, LocalDate.now());
        try {
            Boolean first = redisTemplate.opsForValue().setIfAbsent(key, "1", CacheKeys.VIEW_MARK_TTL);
            return !Boolean.FALSE.equals(first);
        } catch (RuntimeException e) {
            log.warn("Redis 不可用，岗位 {} 的浏览量这次不去重（每人每天一次），功能照常可用：{}", jobId, e.getMessage());
            return true;
        }
    }
}
