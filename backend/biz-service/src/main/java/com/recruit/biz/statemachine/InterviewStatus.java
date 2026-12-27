package com.recruit.biz.statemachine;

import com.recruit.common.exception.BusinessException;

/**
 * 面试状态机：只有"已预约"的面试可以结束（完成或取消），已结束的面试不能再来回改。
 */
public enum InterviewStatus {

    SCHEDULED, COMPLETED, CANCELLED;

    public static InterviewStatus of(String status) {
        for (InterviewStatus value : values()) {
            if (value.name().equals(status)) {
                return value;
            }
        }
        throw new BusinessException(400, "非法的面试状态: " + status);
    }

    /** 当前是否可以流转为完成 / 取消 */
    public boolean canFinish() {
        return this == SCHEDULED;
    }
}
