package com.recruit.biz.statemachine;

import com.recruit.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InterviewStatusTest {

    @Test
    void onlyScheduledInterviewsCanBeFinished() {
        assertTrue(InterviewStatus.SCHEDULED.canFinish());
        assertFalse(InterviewStatus.COMPLETED.canFinish());
        assertFalse(InterviewStatus.CANCELLED.canFinish());
    }

    @Test
    void unknownStatusIsRejectedAsBadRequest() {
        assertEquals(InterviewStatus.COMPLETED, InterviewStatus.of("COMPLETED"));
        BusinessException ex = assertThrows(BusinessException.class, () -> InterviewStatus.of("DONE"));
        assertEquals(400, ex.getCode());
    }
}
