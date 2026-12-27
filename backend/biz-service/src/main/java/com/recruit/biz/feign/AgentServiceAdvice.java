package com.recruit.biz.feign;

import com.recruit.common.result.Result;
import feign.FeignException;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.SocketTimeoutException;

/**
 * 调 agent-service 连不上时的统一提示。出现过一次：这台机器内存吃紧，agent-service 的虚拟机申请不到内存直接退出了，
 * 求职者点“智能推荐”只看到“系统异常”加一串连接信息，不知道该做什么。
 *
 * 注册中心里已经没有这个服务的实例时，Feign 拿到的是一个 503 响应，由 FeignConfig 里的解码器还原成业务异常；
 * 这里补的是实例还在列表里、连接却被拒绝或等不到响应的情况。
 */
@Slf4j
// 要排在 GlobalExceptionHandler 前面：异常处理器是按通知类逐个找的，谁先被问到、且有能匹配的方法，谁就来处理，
// 否则“所有 Exception”那一条会先把 Feign 的异常接走
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class AgentServiceAdvice {

    /** 和 FeignConfig 的解码器用的是同一句话：服务停了，等下去没有用，要重新启动 */
    public static final String NOT_RUNNING = "智能服务没有在运行：后端的 agent-service 可能已停止，请重新启动后再试";
    /** 模型还在生成，只是比等的时间长：这种等一会儿再试就有用 */
    public static final String TIMEOUT = "智能服务响应超时，请稍后重试";

    /** 服务间调用的错误统一按“服务暂不可用”返回：HTTP 状态码和响应体里的 code 都是 503 */
    public static final int SERVICE_UNAVAILABLE = 503;

    @ExceptionHandler(FeignException.class)
    public Result<Void> handleFeign(FeignException e, HttpServletResponse response) {
        log.warn("agent-service 调用失败：{}", e.getMessage());
        response.setStatus(SERVICE_UNAVAILABLE);
        return Result.fail(SERVICE_UNAVAILABLE, timedOut(e) ? TIMEOUT : NOT_RUNNING);
    }

    private static boolean timedOut(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) return true;
        }
        return false;
    }
}
