package com.recruit.common.auth;

import com.recruit.common.exception.BusinessException;
import com.recruit.common.util.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthInterceptorTest {

    private static final String SECRET = "unit-test-jwt-secret-key-with-at-least-32-bytes";

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> ops = mock(ValueOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final JwtUtil jwtUtil = new JwtUtil(SECRET, 1);
    private final AuthInterceptor interceptor = new AuthInterceptor(jwtUtil, redis);

    private HandlerMethod seekerOnly;
    private HandlerMethod adminOnly;

    @SuppressWarnings("unused")
    private static class Handlers {
        @RequireRole("SEEKER")
        public void seekerOnly() {
        }

        @RequireRole("ADMIN")
        public void adminOnly() {
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        when(redis.opsForValue()).thenReturn(ops);
        seekerOnly = new HandlerMethod(new Handlers(), Handlers.class.getDeclaredMethod("seekerOnly"));
        adminOnly = new HandlerMethod(new Handlers(), Handlers.class.getDeclaredMethod("adminOnly"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private MockHttpServletRequest bearer(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    @Test
    void validTokenMatchingRedisPassesAndPopulatesUserContext() {
        String token = jwtUtil.generate(1L, "alice", "SEEKER");
        when(ops.get("auth:token:1")).thenReturn(token);

        assertTrue(interceptor.preHandle(bearer(token), new MockHttpServletResponse(), seekerOnly));
        assertEquals(1L, UserContext.userId());
        assertEquals("SEEKER", UserContext.role());
    }

    @Test
    void tokenMissingFromRedisIsRejectedSoLogoutTakesEffectImmediately() {
        String token = jwtUtil.generate(1L, "alice", "SEEKER");
        when(ops.get("auth:token:1")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(bearer(token), new MockHttpServletResponse(), seekerOnly));
        assertEquals(401, ex.getCode());
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = jwtUtil.generate(1L, "alice", "SEEKER");
        when(ops.get("auth:token:1")).thenReturn(token);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(bearer(token.substring(0, token.length() - 2) + "xx"),
                        new MockHttpServletResponse(), seekerOnly));
        assertEquals(401, ex.getCode());
    }

    @Test
    void roleMismatchIsForbiddenAndLeavesNoUserOnTheThread() {
        String token = jwtUtil.generate(1L, "alice", "SEEKER");
        when(ops.get("auth:token:1")).thenReturn(token);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(bearer(token), new MockHttpServletResponse(), adminOnly));
        assertEquals(403, ex.getCode());
        // 角色校验失败时 Spring 不会调用 afterCompletion，拦截器必须自己清理 ThreadLocal
        assertNull(UserContext.get());
    }

    @Test
    void missingHeaderIsRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), seekerOnly));
        assertEquals(401, ex.getCode());
    }
}
