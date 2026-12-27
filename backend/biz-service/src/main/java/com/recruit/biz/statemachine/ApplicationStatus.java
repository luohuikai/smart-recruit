package com.recruit.biz.statemachine;

import com.recruit.common.exception.BusinessException;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 投递状态机：每个状态只允许流转到指定的下一状态，避免"已撤回又变录用""面试中退回已查看"之类的任意跳转。
 *
 * <pre>
 * 求职者撤回：SUBMITTED / VIEWED / INTERVIEWING → WITHDRAWN
 * HR 状态接口：SUBMITTED    → VIEWED / OFFER / REJECTED
 *              VIEWED       → INTERVIEWING / OFFER / REJECTED
 *              INTERVIEWING → OFFER / REJECTED
 * 系统联动（不经状态接口）：预约面试 → INTERVIEWING；候选人完成 AI 文字面试 → INTERVIEWING；面试被取消 → 回到 VIEWED
 * 终态：OFFER / REJECTED / WITHDRAWN；其中 REJECTED、WITHDRAWN 允许求职者重新投递
 * </pre>
 */
public enum ApplicationStatus {

    SUBMITTED, VIEWED, INTERVIEWING, OFFER, REJECTED, WITHDRAWN;

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> HR_TRANSITIONS = Map.of(
            SUBMITTED, EnumSet.of(VIEWED, OFFER, REJECTED),
            VIEWED, EnumSet.of(INTERVIEWING, OFFER, REJECTED),
            INTERVIEWING, EnumSet.of(OFFER, REJECTED),
            OFFER, EnumSet.noneOf(ApplicationStatus.class),
            REJECTED, EnumSet.noneOf(ApplicationStatus.class),
            WITHDRAWN, EnumSet.noneOf(ApplicationStatus.class));

    public static ApplicationStatus of(String status) {
        for (ApplicationStatus value : values()) {
            if (value.name().equals(status)) {
                return value;
            }
        }
        throw new BusinessException(400, "非法的投递状态: " + status);
    }

    /** HR 通过状态接口能否把当前状态改为 target */
    public boolean canHrMoveTo(ApplicationStatus target) {
        return HR_TRANSITIONS.get(this).contains(target);
    }

    /** 默认的失败提示 */
    public String transitionRejectedMessage(ApplicationStatus target) {
        return "投递当前为「" + label() + "」，不能改为「" + target.label() + "」";
    }

    /** 尚未结束的投递，求职者都可以撤回 */
    public boolean canWithdraw() {
        return this == SUBMITTED || this == VIEWED || this == INTERVIEWING;
    }

    /** 被拒或主动撤回后可以再次投递同一岗位；录用后不可以；进行中的属于重复投递 */
    public boolean canReapply() {
        return this == REJECTED || this == WITHDRAWN;
    }

    /** 投递还在进行中，异步算出的匹配分回写才有意义；被拒或撤回的不再回写 */
    public boolean acceptsMatchScore() {
        return !isFinished() || this == OFFER;
    }

    /** 是否为终态 */
    public boolean isFinished() {
        return this == OFFER || this == REJECTED || this == WITHDRAWN;
    }

    public String label() {
        return switch (this) {
            case SUBMITTED -> "已投递";
            case VIEWED -> "已查看";
            case INTERVIEWING -> "面试中";
            case OFFER -> "已录用";
            case REJECTED -> "不合适";
            case WITHDRAWN -> "已撤回";
        };
    }
}
