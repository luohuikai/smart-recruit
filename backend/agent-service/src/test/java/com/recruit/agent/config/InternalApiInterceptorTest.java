package com.recruit.agent.config;

import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.ratelimit.RedisWindowCounter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.method.HandlerMethod;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InternalApiInterceptorTest {

    private static final String TOKEN = "service-secret";

    private final RedisWindowCounter counter = mock(RedisWindowCounter.class);
    private final InternalApiInterceptor interceptor = new InternalApiInterceptor(counter);
    private HandlerMethod handler;

    @SuppressWarnings("unused")
    private static class DummyController {
        public void ping() {
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        ReflectionTestUtils.setField(interceptor, "serviceToken", TOKEN);
        handler = new HandlerMethod(new DummyController(), DummyController.class.getDeclaredMethod("ping"));
        UserContext.set(new UserContext.LoginUser(7L, "alice", "SEEKER"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private MockHttpServletRequest requestWith(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (token != null) {
            request.addHeader(InternalApiInterceptor.SERVICE_TOKEN_HEADER, token);
        }
        return request;
    }

    @Test
    void missingServiceTokenIsForbiddenWithoutTouchingTheCounter() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(requestWith(null), new MockHttpServletResponse(), handler));
        assertEquals(403, ex.getCode());
        verify(counter, never()).increment(anyString(), any());
    }

    @Test
    void wrongServiceTokenIsForbidden() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(requestWith("wrong"), new MockHttpServletResponse(), handler));
        assertEquals(403, ex.getCode());
    }

    @Test
    void validTokenPassesAndCountsPerEndUser() {
        when(counter.increment("ai:rate:7", Duration.ofMinutes(1))).thenReturn(3L);

        assertTrue(interceptor.preHandle(requestWith(TOKEN), new MockHttpServletResponse(), handler));
        verify(counter).increment("ai:rate:7", Duration.ofMinutes(1));
    }

    @Test
    void exceedingThePerMinuteLimitIsRateLimited() {
        when(counter.increment(anyString(), any())).thenReturn(31L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(requestWith(TOKEN), new MockHttpServletResponse(), handler));
        assertEquals(429, ex.getCode());
    }

    @Test
    void preflightAndNonHandlerRequestsPassThrough() throws Exception {
        MockHttpServletRequest options = requestWith(null);
        options.setMethod("OPTIONS");
        assertTrue(interceptor.preHandle(options, new MockHttpServletResponse(), handler));
        assertTrue(interceptor.preHandle(requestWith(null), new MockHttpServletResponse(), new Object()));
        verify(counter, never()).increment(anyString(), any());
    }

    @Test
    void readingTheCallLogDoesNotUseUpTheRateLimit() {
        MockHttpServletRequest request = requestWith(TOKEN);
        request.setRequestURI("/agent/ai/calls");

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), handler));
        verify(counter, never()).increment(anyString(), any());

        // 不占限流次数，但凭证不对照样拒绝
        request = requestWith("wrong");
        request.setRequestURI("/agent/ai/calls");
        MockHttpServletRequest noToken = request;
        BusinessException ex = assertThrows(BusinessException.class,
                () -> interceptor.preHandle(noToken, new MockHttpServletResponse(), handler));
        assertEquals(403, ex.getCode());
    }

    /** 首页每次打开都会看一眼模型状态：只读配置、不调用大模型，不占限流的次数 */
    @Test
    void checkingTheModelStatusDoesNotUseUpTheRateLimit() {
        MockHttpServletRequest request = requestWith(TOKEN);
        request.setRequestURI("/agent/ai/status");

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), handler));
        verify(counter, never()).increment(anyString(), any());
    }
}
