package com.recruit.biz.util;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AiResultsTest {

    @Test
    void readsTheSourceFromTheMetaBlock() {
        assertEquals("MODEL", AiResults.source(Map.of("score", 1, "aiMeta", Map.of("source", "MODEL", "latencyMs", 3))));
        assertEquals("RULE", AiResults.source(Map.of("aiMeta", Map.of("source", "RULE", "fallbackReason", "NOT_CONFIGURED"))));
    }

    @Test
    void missingOrUnknownMetaMeansUnknownSource() {
        assertNull(AiResults.source(null));
        assertNull(AiResults.source(Map.of("score", 1)));
        assertNull(AiResults.source(Map.of("aiMeta", "MODEL")));
        assertNull(AiResults.source(Map.of("aiMeta", Map.of("source", "GUESS"))));
        assertNull(AiResults.source(Map.of("aiMeta", Map.of("model", "deepseek-chat"))));
    }
}
