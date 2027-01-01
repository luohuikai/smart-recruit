package com.recruit.common.exception;

import com.recruit.common.result.Result;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void businessCodesBecomeRealHttpStatuses() {
        Object[][] cases = {{401, "未登录"}, {403, "无权操作"}, {404, "简历不存在"}, {400, "参数有误"},
                {429, "过于频繁"}, {500, "回写失败"}, {503, "智能服务没有在运行"}};

        for (Object[] item : cases) {
            int code = (int) item[0];
            MockHttpServletResponse response = new MockHttpServletResponse();

            Result<Void> result = handler.handleBusiness(new BusinessException(code, (String) item[1]), response);

            assertEquals(code, response.getStatus(), "业务码 " + code + " 应该同时是 HTTP 状态码");
            assertEquals(code, result.getCode());
            assertEquals(item[1], result.getMessage());
        }
    }

    @Test
    void codesOutsideTheHttpStatusRangeStayHttp200() {
        assertEquals(200, GlobalExceptionHandler.httpStatusOf(200));
        assertEquals(200, GlobalExceptionHandler.httpStatusOf(399));
        assertEquals(200, GlobalExceptionHandler.httpStatusOf(600));
        assertEquals(400, GlobalExceptionHandler.httpStatusOf(400));
        assertEquals(599, GlobalExceptionHandler.httpStatusOf(599));
    }

    @Test
    void parameterErrorsUseHttp400() {
        MockHttpServletResponse missing = new MockHttpServletResponse();
        Result<Void> missingResult = handler.handleMissingParam(
                new MissingServletRequestParameterException("name", "String"), missing);
        assertEquals(400, missing.getStatus());
        assertEquals(400, missingResult.getCode());

        MockHttpServletResponse tooLarge = new MockHttpServletResponse();
        Result<Void> tooLargeResult = handler.handleUploadSize(new MaxUploadSizeExceededException(10L * 1024 * 1024), tooLarge);
        assertEquals(400, tooLarge.getStatus());
        assertEquals(400, tooLargeResult.getCode());
    }

    @Test
    void unexpectedErrorsUseHttp500AndKeepTheBody() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        Result<Void> result = handler.handleException(new IllegalStateException("boom"), response);

        assertEquals(500, response.getStatus());
        assertEquals(500, result.getCode());
        assertEquals("系统异常: boom", result.getMessage());
    }

    @Test
    void unknownPathsAndWrongMethodsAreNotSystemErrors() {
        // 路径不存在（例如经网关访问内部接口）：404，不进“系统异常”
        MockHttpServletResponse notFound = new MockHttpServletResponse();
        Result<Void> notFoundResult = handler.handleNotFound(new NoResourceFoundException(HttpMethod.PUT, "biz/internal/applications/1/match"), notFound);
        assertEquals(404, notFound.getStatus());
        assertEquals(404, notFoundResult.getCode());

        // 路径对、方法不对：405
        MockHttpServletResponse wrongMethod = new MockHttpServletResponse();
        Result<Void> wrongMethodResult = handler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("POST"), wrongMethod);
        assertEquals(405, wrongMethod.getStatus());
        assertEquals(405, wrongMethodResult.getCode());
    }
}
