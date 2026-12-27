package com.recruit.common.auth;

import com.recruit.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 服务间凭证校验：/internal/** 没有用户登录态，全靠 X-Service-Token。
 * 没有配置凭证时一律拒绝——宁可内部接口调不通，也不能敞开
 */
class ServiceTokenInterceptorTest {

    private static final String TOKEN = "service-secret";

    @SuppressWarnings("unused")
    private static class DummyController {
        public void callback() {
        }
    }

    private final HandlerMethod handler;
    private final ServiceTokenInterceptor interceptor = new ServiceTokenInterceptor(TOKEN);

    ServiceTokenInterceptorTest() throws Exception {
        handler = new HandlerMethod(new DummyController(), DummyController.class.getDeclaredMethod("callback"));
    }

    private MockHttpServletRequest requestWith(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (token != null) {
            request.addHeader(ServiceTokenInterceptor.SERVICE_TOKEN_HEADER, token);
        }
        return request;
    }

    private void assertForbidden(ServiceTokenInterceptor target, String token) {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> target.preHandle(requestWith(token), new MockHttpServletResponse(), handler));
        assertEquals(403, ex.getCode());
    }

    @Test
    void validTokenPasses() throws Exception {
        assertTrue(interceptor.preHandle(requestWith(TOKEN), new MockHttpServletResponse(), handler));
    }

    @Test
    void missingOrWrongTokenIsForbidden() {
        assertForbidden(interceptor, null);
        assertForbidden(interceptor, "");
        assertForbidden(interceptor, "wrong");
        assertForbidden(interceptor, "service-secret ");
    }

    @Test
    void nothingPassesWhenNoTokenIsConfigured() {
        ServiceTokenInterceptor blank = new ServiceTokenInterceptor("");
        assertForbidden(blank, TOKEN);
        assertForbidden(blank, "");
        assertForbidden(new ServiceTokenInterceptor(null), "");
    }

    @Test
    void preflightAndNonHandlerRequestsPassThrough() throws Exception {
        MockHttpServletRequest options = requestWith(null);
        options.setMethod("OPTIONS");
        assertTrue(interceptor.preHandle(options, new MockHttpServletResponse(), handler));
        assertTrue(interceptor.preHandle(requestWith(null), new MockHttpServletResponse(), new Object()));
    }
}
