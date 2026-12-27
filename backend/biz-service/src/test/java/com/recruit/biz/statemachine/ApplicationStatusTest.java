package com.recruit.biz.statemachine;

import com.recruit.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import static com.recruit.biz.statemachine.ApplicationStatus.INTERVIEWING;
import static com.recruit.biz.statemachine.ApplicationStatus.OFFER;
import static com.recruit.biz.statemachine.ApplicationStatus.REJECTED;
import static com.recruit.biz.statemachine.ApplicationStatus.SUBMITTED;
import static com.recruit.biz.statemachine.ApplicationStatus.VIEWED;
import static com.recruit.biz.statemachine.ApplicationStatus.WITHDRAWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationStatusTest {

    /** HR 状态接口允许的全部流转；其余组合都必须被拒绝 */
    private static final Set<String> ALLOWED = Set.of(
            "SUBMITTED>VIEWED", "SUBMITTED>OFFER", "SUBMITTED>REJECTED",
            "VIEWED>INTERVIEWING", "VIEWED>OFFER", "VIEWED>REJECTED",
            "INTERVIEWING>OFFER", "INTERVIEWING>REJECTED");

    @Test
    void hrTransitionsMatchTheStateMachineExhaustively() {
        Set<String> actual = new HashSet<>();
        for (ApplicationStatus from : ApplicationStatus.values()) {
            for (ApplicationStatus target : ApplicationStatus.values()) {
                if (from.canHrMoveTo(target)) {
                    actual.add(from + ">" + target);
                }
            }
        }
        assertEquals(ALLOWED, actual);
    }

    /** 评审中实测到的几条"任意跳转"，逐条钉住 */
    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("forbiddenJumps")
    void forbiddenJumpsAreRejected(ApplicationStatus from, ApplicationStatus target) {
        assertFalse(from.canHrMoveTo(target));
        assertTrue(from.transitionRejectedMessage(target).contains(from.label()));
        assertTrue(from.transitionRejectedMessage(target).contains(target.label()));
    }

    static Stream<Arguments> forbiddenJumps() {
        return Stream.of(
                Arguments.of(SUBMITTED, INTERVIEWING), // 面试中必须经"已查看"或由预约面试触发
                Arguments.of(INTERVIEWING, VIEWED),    // 面试中不能手动退回
                Arguments.of(WITHDRAWN, OFFER),        // 已撤回不能被改成录用
                Arguments.of(WITHDRAWN, VIEWED),
                Arguments.of(REJECTED, OFFER),         // 终态之间不能互换
                Arguments.of(OFFER, REJECTED),
                Arguments.of(OFFER, VIEWED));
    }

    @Test
    void everyStatusParsesBackAndUnknownIsRejected() {
        for (ApplicationStatus status : ApplicationStatus.values()) {
            assertEquals(status, ApplicationStatus.of(status.name()));
        }
        BusinessException ex = assertThrows(BusinessException.class, () -> ApplicationStatus.of("ARCHIVED"));
        assertEquals(400, ex.getCode());
    }

    @Test
    void seekerCanWithdrawOnlyWhileActive() {
        assertTrue(EnumSet.of(SUBMITTED, VIEWED, INTERVIEWING).stream().allMatch(ApplicationStatus::canWithdraw));
        assertTrue(EnumSet.of(OFFER, REJECTED, WITHDRAWN).stream().noneMatch(ApplicationStatus::canWithdraw));
    }

    @Test
    void seekerCanReapplyOnlyAfterRejectedOrWithdrawn() {
        assertTrue(REJECTED.canReapply());
        assertTrue(WITHDRAWN.canReapply());
        assertFalse(SUBMITTED.canReapply());
        assertFalse(VIEWED.canReapply());
        assertFalse(INTERVIEWING.canReapply());
        assertFalse(OFFER.canReapply());
    }

    @Test
    void finishedStatusesCannotScheduleInterview() {
        assertTrue(EnumSet.of(OFFER, REJECTED, WITHDRAWN).stream().allMatch(ApplicationStatus::isFinished));
        assertTrue(EnumSet.of(SUBMITTED, VIEWED, INTERVIEWING).stream().noneMatch(ApplicationStatus::isFinished));
    }

    @Test
    void asyncMatchScoreIsOnlyWrittenBackToLiveApplications() {
        assertTrue(EnumSet.of(SUBMITTED, VIEWED, INTERVIEWING, OFFER).stream()
                .allMatch(ApplicationStatus::acceptsMatchScore));
        assertFalse(REJECTED.acceptsMatchScore());
        assertFalse(WITHDRAWN.acceptsMatchScore());
    }
}
