package com.recruit.agent.service;

import com.recruit.agent.client.AiPurpose;
import com.recruit.common.auth.UserContext;
import com.recruit.common.exception.BusinessException;

/**
 * 一次 AI 能力调用的上下文：谁来用、用在哪。只用于调用日志，不影响计算。
 *
 * @param userId  发起业务的用户；异步任务里由任务显式带上，没有则为空
 * @param refType 关联的业务对象类型，如 APPLICATION / RESUME / INTERVIEW
 * @param refId   关联的业务对象 ID
 */
public record AiCall(AiPurpose purpose, Long userId, String refType, Long refId) {

    /** 用户请求内的调用：用户取当前登录态 */
    public static AiCall of(AiPurpose purpose) {
        return new AiCall(purpose, currentUser(), null, null);
    }

    /** 同上，并把这次调用关联到一条业务记录（如简历、投递、面试），方便在日志里追溯 */
    public static AiCall of(AiPurpose purpose, String refType, Long refId) {
        return new AiCall(purpose, currentUser(), refType, refId);
    }

    private static Long currentUser() {
        try {
            return UserContext.userId();
        } catch (BusinessException e) {
            // 没有登录态（例如服务间直接调用）：记为系统发起
            return null;
        }
    }
}
