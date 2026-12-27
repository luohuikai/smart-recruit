package com.recruit.biz.service;

import com.recruit.common.cache.CacheKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * “某人某天看过某岗位”的标记：放得进去（SET NX 成功）才算第一次看；Redis 不可用时不去做重，每次都计
 */
class JobViewCounterTest {

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final JobViewCounter counter = new JobViewCounter(redis);

    @BeforeEach
    void wiring() {
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test
    void theFirstVisitOfTheDayIsMarkedWithADatedKeyThatExpires() {
        when(values.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);

        assertTrue(counter.firstViewToday(7L, 5L));

        verify(values).setIfAbsent(eq(CacheKeys.jobViewed(7L, 5L, LocalDate.now())), eq("1"), eq(CacheKeys.VIEW_MARK_TTL));
    }

    @Test
    void aLaterVisitTheSameDayIsNotCounted() {
        when(values.setIfAbsent(anyString(), anyString(), any())).thenReturn(false);

        assertFalse(counter.firstViewToday(7L, 5L));
    }

    @Test
    void withoutRedisEveryViewIsCountedLikeBefore() {
        when(values.setIfAbsent(anyString(), anyString(), any())).thenThrow(new RedisConnectionFailureException("down"));

        assertTrue(counter.firstViewToday(7L, 5L));
    }

    @Test
    void theKeyTellsJobUserAndDayApart() {
        assertEquals("job:viewed:7:5:20261227", CacheKeys.jobViewed(7L, 5L, LocalDate.of(2026, 12, 27)));
    }
}
