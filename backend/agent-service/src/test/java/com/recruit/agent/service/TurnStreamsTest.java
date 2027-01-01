package com.recruit.agent.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TurnStreamsTest {

    @Test
    void anApplicationWithoutAGenerationInProgressHasNoTurn() {
        TurnStreams streams = new TurnStreams();

        assertNull(streams.turn(1L));
        assertNull(streams.turn(null));
        // 没登记过就更新/收尾，什么也不会发生
        streams.speak(1L, "半句");
        streams.done(1L);
        assertNull(streams.turn(1L));
    }

    @Test
    void aTurnGoesFromThinkingToSpeakingToDone() {
        TurnStreams streams = new TurnStreams();

        streams.thinking(1L);
        assertEquals(TurnStreams.THINKING, streams.turn(1L).phase());
        assertEquals("", streams.turn(1L).partial());

        streams.speak(1L, "你提到");
        streams.speak(1L, "你提到用了缓存");
        assertEquals(TurnStreams.SPEAKING, streams.turn(1L).phase());
        // 每次都是“到目前为止的全文”，不是增量
        assertEquals("你提到用了缓存", streams.turn(1L).partial());
        assertEquals("{phase=speaking, partial=你提到用了缓存}", streams.turn(1L).toMap().toString());

        streams.done(1L);
        assertEquals(TurnStreams.DONE, streams.turn(1L).phase());
        assertEquals("", streams.turn(1L).partial());
    }

    @Test
    void speakingBeforeTheMessageHasAnyCharacterIsStillThinking() {
        TurnStreams streams = new TurnStreams();

        streams.thinking(1L);
        streams.speak(1L, "");
        assertEquals(TurnStreams.THINKING, streams.turn(1L).phase());
    }

    @Test
    void applicationsDoNotSeeEachOthersTurns() {
        TurnStreams streams = new TurnStreams();

        streams.thinking(1L);
        streams.thinking(2L);
        streams.speak(1L, "第一位候选人听到的话");

        assertEquals("第一位候选人听到的话", streams.turn(1L).partial());
        assertEquals(TurnStreams.THINKING, streams.turn(2L).phase());
        // 一份投递收尾不影响另一份
        streams.done(1L);
        assertEquals(TurnStreams.THINKING, streams.turn(2L).phase());
        streams.speak(2L, "第二位候选人听到的话");
        assertEquals(TurnStreams.SPEAKING, streams.turn(2L).phase());
        assertEquals(TurnStreams.DONE, streams.turn(1L).phase());
        assertEquals("", streams.turn(1L).partial());
    }

    @Test
    void aVeryLongTurnIsCut() {
        TurnStreams streams = new TurnStreams();

        streams.thinking(1L);
        streams.speak(1L, "长".repeat(2000));
        assertEquals(600, streams.turn(1L).partial().length());

        // 同一份投递再次进入一轮时是覆盖，不是越积越多
        streams.thinking(1L);
        assertEquals(1, streams.size());
        assertEquals(TurnStreams.THINKING, streams.turn(1L).phase());
    }

    @Test
    void theAssistantScopeIsKeptApartFromInterviews() {
        TurnStreams streams = new TurnStreams();

        streams.thinking(TurnStreams.ASSISTANT, 7L);
        assertEquals(TurnStreams.THINKING, streams.turn(TurnStreams.ASSISTANT, 7L).phase());
        // 同样编号的投递不受影响：两个范围各有各的条目
        assertNull(streams.turn(7L));
        streams.speak(7L, "面试官的话");
        assertEquals("", streams.turn(TurnStreams.ASSISTANT, 7L).partial());

        streams.speak(TurnStreams.ASSISTANT, 7L, "你一共投了");
        assertEquals(TurnStreams.SPEAKING, streams.turn(TurnStreams.ASSISTANT, 7L).phase());
        assertEquals("你一共投了", streams.turn(TurnStreams.ASSISTANT, 7L).partial());

        streams.done(TurnStreams.ASSISTANT, 7L);
        assertEquals(TurnStreams.DONE, streams.turn(TurnStreams.ASSISTANT, 7L).phase());
        assertNull(streams.turn(TurnStreams.ASSISTANT, null));
    }
}
