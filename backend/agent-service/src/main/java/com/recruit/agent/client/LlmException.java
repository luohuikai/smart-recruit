package com.recruit.agent.client;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

/**
 * 调用大模型时出的错。带着“是哪一种错”，降级为本地规则时日志里能记下具体原因
 * （限流 / 超时 / 返回的格式不对 / 其它），而不是笼统的“调用失败”。
 *
 * <p>继承 IllegalStateException：以前这些地方抛的就是它，按它判断的代码不用改。
 */
public class LlmException extends IllegalStateException {

    public enum Kind {
        /** 服务商限流（HTTP 429） */
        RATE_LIMITED,
        /** 等待超时：连上了但等不到回应 */
        TIMEOUT,
        /** 服务商正常回应了，但内容不是要的格式：不是合法 JSON、缺字段、没有 choices */
        BAD_RESPONSE,
        /** 其它 HTTP 错误：Key 不对、参数不合法、服务商内部错误等 */
        HTTP_ERROR,
        /** 连不上服务商 */
        CONNECTION
    }

    private final Kind kind;
    /** 服务商返回的 HTTP 状态码；连接层面的问题没有 */
    private final Integer httpStatus;

    public LlmException(Kind kind, String message, Integer httpStatus, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.httpStatus = httpStatus;
    }

    /** 模型回了话，但内容用不了 */
    public static LlmException badResponse(String message) {
        return new LlmException(Kind.BAD_RESPONSE, message, null, null);
    }

    /** 服务商返回了错误的状态码 */
    public static LlmException http(int status, String message) {
        Kind kind = status == 429 ? Kind.RATE_LIMITED : (status == 408 || status == 504 ? Kind.TIMEOUT : Kind.HTTP_ERROR);
        return new LlmException(kind, message, status, null);
    }

    /** 请求没发出去或者没等到回应：超时算 TIMEOUT，其余算 CONNECTION */
    public static LlmException transport(String message, Exception cause) {
        return new LlmException(timedOut(cause) ? Kind.TIMEOUT : Kind.CONNECTION, message, null, cause);
    }

    private static boolean timedOut(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException) {
                return true;
            }
        }
        return false;
    }

    public Kind kind() {
        return kind;
    }

    public Integer httpStatus() {
        return httpStatus;
    }
}
