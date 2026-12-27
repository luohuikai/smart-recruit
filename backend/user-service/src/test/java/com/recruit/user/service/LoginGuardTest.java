package com.recruit.user.service;

import com.recruit.common.exception.BusinessException;
import com.recruit.common.ratelimit.RedisWindowCounter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoginGuardTest {

    private static final String KEY = "login:fail:alice";

    private final RedisWindowCounter counter = mock(RedisWindowCounter.class);
    private final LoginGuard guard = new LoginGuard(counter);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(guard, "maxFailures", 5);
        ReflectionTestUtils.setField(guard, "lockMinutes", 15);
    }

    @Test
    void loginIsAllowedBelowTheFailureLimit() {
        when(counter.current(KEY)).thenReturn(4L);
        assertDoesNotThrow(() -> guard.assertNotLocked("alice"));
    }

    @Test
    void loginIsLockedAtTheFailureLimit() {
        when(counter.current(KEY)).thenReturn(5L);
        BusinessException ex = assertThrows(BusinessException.class, () -> guard.assertNotLocked("alice"));
        assertEquals(429, ex.getCode());
    }

    @Test
    void failuresAreCountedWithinTheLockWindow() {
        guard.recordFailure("alice");
        verify(counter).increment(KEY, Duration.ofMinutes(15));
    }

    @Test
    void counterKeyIgnoresCaseAndWhitespace() {
        guard.recordFailure("  Alice ");
        guard.assertNotLocked("ALICE");
        // 归一化后两次都落在同一个 key 上，用大小写不同的写法轮流尝试无法绕过限制
        verify(counter).increment(KEY, Duration.ofMinutes(15));
        verify(counter).current(KEY);
        verify(counter, never()).current("login:fail:  Alice ");
        verify(counter, never()).current("login:fail:ALICE");
    }

    @Test
    void successfulLoginClearsFailures() {
        guard.clear("alice");
        verify(counter).reset(KEY);
    }
}
