package com.recruit.agent.service;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.recruit.agent.client.AiPurpose;
import com.recruit.agent.client.ChatClient;
import com.recruit.agent.client.LlmException;
import com.recruit.agent.entity.AiCallLog;
import com.recruit.agent.mapper.AiCallLogMapper;
import com.recruit.common.auth.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.SocketTimeoutException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 执行器的三种结果：大模型算出、未配置 Key 改用规则、调用失败改用规则。
 * 每一种都要写一行调用日志，并在结果里带上能区分它们的来源标记；日志能按业务记录读回来
 */
class AiCallRecorderTest {

    private final ChatClient chatClient = mock(ChatClient.class);
    private final AiCallLogMapper callLogMapper = mock(AiCallLogMapper.class);
    private final AiCallRecorder recorder = new AiCallRecorder(chatClient, callLogMapper);

    private static Map<String, Object> result(int score) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("score", score);
        return map;
    }

    private AiCallLog inserted() {
        ArgumentCaptor<AiCallLog> captor = ArgumentCaptor.forClass(AiCallLog.class);
        verify(callLogMapper).insert(captor.capture());
        return captor.getValue();
    }

    private void assignIdOnInsert() {
        doAnswer(invocation -> {
            invocation.<AiCallLog>getArgument(0).setId(99L);
            return 1;
        }).when(callLogMapper).insert(any(AiCallLog.class));
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    @Test
    void modelResultIsReturnedWithItsUsageAndLogged() {
        when(chatClient.enabled()).thenReturn(true);
        when(chatClient.model()).thenReturn("test-model");
        assignIdOnInsert();
        UserContext.set(new UserContext.LoginUser(7L, "alice", "SEEKER"));

        Map<String, Object> result = recorder.execute(AiCall.of(AiPurpose.MATCH, "JOB", 5L), 1234,
                () -> new AiCallRecorder.Outcome(result(88), new ChatClient.Usage(100, 20)),
                () -> result(70));

        assertEquals(88, result.get("score"));
        AiMeta meta = (AiMeta) result.get(AiCallRecorder.META_KEY);
        assertEquals("MODEL", meta.source());
        assertEquals("test-model", meta.model());
        assertEquals(99L, meta.callId());
        assertEquals(100, meta.promptTokens());
        assertEquals(20, meta.completionTokens());
        assertNull(meta.fallbackReason());

        AiCallLog row = inserted();
        assertEquals("MATCH", row.getPurpose());
        assertEquals(7L, row.getUserId());
        assertEquals("JOB", row.getRefType());
        assertEquals(5L, row.getRefId());
        assertEquals("MODEL", row.getSource());
        assertEquals(100, row.getPromptTokens());
        assertEquals(1234, row.getPromptChars());
        assertTrue(row.getOk());
    }

    @Test
    void missingKeyUsesRulesWithoutCallingTheModel() {
        when(chatClient.enabled()).thenReturn(false);
        assignIdOnInsert();

        Map<String, Object> result = recorder.execute(AiCall.of(AiPurpose.MATCH), 50,
                () -> new AiCallRecorder.Outcome(result(88), null),
                () -> result(70));

        assertEquals(70, result.get("score"));
        AiMeta meta = (AiMeta) result.get(AiCallRecorder.META_KEY);
        assertEquals("RULE", meta.source());
        assertEquals("NOT_CONFIGURED", meta.fallbackReason());
        assertNull(meta.model());

        AiCallLog row = inserted();
        assertEquals("RULE", row.getSource());
        assertEquals("NOT_CONFIGURED", row.getFallbackReason());
        assertNull(row.getModel());
        assertTrue(row.getOk());
    }

    @Test
    void modelFailureFallsBackToRulesAndRecordsWhy() {
        when(chatClient.enabled()).thenReturn(true);
        assignIdOnInsert();

        Map<String, Object> result = recorder.execute(AiCall.of(AiPurpose.EVALUATE), 10,
                () -> {
                    throw new IllegalStateException("大模型服务调用失败：HTTP 429");
                },
                () -> result(65));

        assertEquals(65, result.get("score"));
        AiMeta meta = (AiMeta) result.get(AiCallRecorder.META_KEY);
        assertEquals("RULE", meta.source());
        assertEquals("MODEL_ERROR", meta.fallbackReason());

        AiCallLog row = inserted();
        assertEquals("RULE", row.getSource());
        assertEquals("MODEL_ERROR", row.getFallbackReason());
    }

    /** 降级为规则的原因要分清：限流、超时、模型返回的格式不对、其它错误，页面上给用户的说法不一样 */
    @Test
    void fallbackReasonTellsRateLimitTimeoutAndBadResponseApart() {
        when(chatClient.enabled()).thenReturn(true);
        List<RuntimeException> failures = List.of(
                LlmException.http(429, "大模型服务调用失败：HTTP 429"),
                LlmException.transport("大模型服务连接失败: read timed out", new SocketTimeoutException("read timed out")),
                LlmException.badResponse("模型没有返回完整的维度分"),
                new IllegalStateException("解析失败", new JsonMappingException(null, "Unexpected token")));
        List<String> expected = List.of("RATE_LIMITED", "TIMEOUT", "BAD_RESPONSE", "BAD_RESPONSE");

        for (RuntimeException failure : failures) {
            recorder.execute(AiCall.of(AiPurpose.EVALUATE), 10,
                    () -> {
                        throw failure;
                    },
                    () -> result(65));
        }

        ArgumentCaptor<AiCallLog> captor = ArgumentCaptor.forClass(AiCallLog.class);
        verify(callLogMapper, times(4)).insert(captor.capture());
        assertEquals(expected, captor.getAllValues().stream().map(AiCallLog::getFallbackReason).toList());
        assertTrue(captor.getAllValues().stream().allMatch(row -> "RULE".equals(row.getSource())));
    }

    @Test
    void failingToWriteTheLogDoesNotBreakTheResult() {
        when(chatClient.enabled()).thenReturn(false);
        doThrow(new RuntimeException("db down")).when(callLogMapper).insert(any(AiCallLog.class));

        Map<String, Object> result = recorder.execute(AiCall.of(AiPurpose.MATCH), 1,
                () -> new AiCallRecorder.Outcome(result(88), null),
                () -> result(70));

        assertEquals(70, result.get("score"));
        AiMeta meta = (AiMeta) result.get(AiCallRecorder.META_KEY);
        assertEquals("RULE", meta.source());
        assertNull(meta.callId());
    }

    @Test
    void ruleFailureIsPropagatedAndLoggedAsFailure() {
        when(chatClient.enabled()).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> recorder.execute(AiCall.of(AiPurpose.MATCH), 1,
                () -> {
                    throw new IllegalStateException("超时");
                },
                () -> {
                    throw new IllegalArgumentException("规则也失败了");
                }));

        assertFalse(inserted().getOk());
        assertEquals("MODEL_ERROR", inserted().getFallbackReason());
    }

    @Test
    void callWithoutLoginIsLoggedAsSystemCall() {
        when(chatClient.enabled()).thenReturn(false);
        assignIdOnInsert();

        recorder.execute(new AiCall(AiPurpose.MATCH, null, "APPLICATION", 42L), 3,
                () -> new AiCallRecorder.Outcome(result(88), null),
                () -> result(70));

        AiCallLog row = inserted();
        assertNull(row.getUserId());
        assertEquals("APPLICATION", row.getRefType());
        assertEquals(42L, row.getRefId());
        verify(chatClient, never()).model();
        assertNotNull(row.getLatencyMs());
    }

    @Test
    void callLogIsReadBackPerBusinessRecordInOrder() {
        when(callLogMapper.selectList(any())).thenReturn(
                List.of(log(1L, "PARSE_RESUME", "RESUME", 9L, "MODEL")),
                List.of(log(8L, "EVALUATE", "INTERVIEW", 4L, "MODEL"), log(5L, "INTERVIEW_CHAT", "APPLICATION", 3L, "RULE")));

        // 第二条记录没有 ID（这份投递没有关联简历）：不去查库
        List<Map<String, Object>> rows = recorder.callsOf(List.of(
                new AiCallRecorder.Ref("RESUME", 9L), new AiCallRecorder.Ref("RESUME", null), new AiCallRecorder.Ref("INTERVIEW", 4L)));

        assertEquals(List.of("PARSE_RESUME", "INTERVIEW_CHAT", "EVALUATE"), rows.stream().map(row -> row.get("purpose")).toList());
        assertEquals("简历解析", rows.get(0).get("name"));
        assertEquals("RULE", rows.get(1).get("source"));
        assertEquals("NOT_CONFIGURED", rows.get(1).get("fallbackReason"));
        assertEquals("2026-12-26 12:15:01", rows.get(2).get("at"));
        assertEquals(1602, rows.get(2).get("latencyMs"));
        verify(callLogMapper, times(2)).selectList(any());
    }

    private static AiCallLog log(Long id, String purpose, String refType, Long refId, String source) {
        AiCallLog row = new AiCallLog();
        row.setId(id);
        row.setPurpose(purpose);
        row.setRefType(refType);
        row.setRefId(refId);
        row.setSource(source);
        row.setLatencyMs(1602);
        row.setFallbackReason("RULE".equals(source) ? AiCallLog.REASON_NOT_CONFIGURED : null);
        row.setCreatedAt(LocalDateTime.of(2026, 12, 26, 12, 15, 1));
        return row;
    }
}
