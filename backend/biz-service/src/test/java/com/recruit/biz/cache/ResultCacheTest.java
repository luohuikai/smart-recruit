package com.recruit.biz.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 结果缓存对 Redis 的要求很低：读不到、写不进、数据坏了都只当没有缓存，不能让请求失败
 */
class ResultCacheTest {

    private static final Duration TTL = Duration.ofMinutes(30);

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    @SuppressWarnings("unchecked")
    private final HashOperations<String, Object, Object> hashes = mock(HashOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ResultCache cache = new ResultCache(redis, new ObjectMapper());

    @BeforeEach
    void wiring() {
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForHash()).thenReturn(hashes);
    }

    @Test
    void roundTripsAMapAsJson() {
        when(values.get("k")).thenReturn("{\"a\":1,\"b\":[\"x\"]}");
        assertEquals(Map.of("a", 1, "b", List.of("x")), cache.get("k"));

        cache.put("k", Map.of("a", 2), TTL);
        verify(values).set("k", "{\"a\":2}", TTL);
    }

    @Test
    void aHashFieldRoundTripsAndTheWholeHashGetsTheExpiry() {
        when(hashes.get("h", "7:1700000000")).thenReturn("{\"score\":88}");
        assertEquals(Map.of("score", 88), cache.getFromHash("h", "7:1700000000"));

        cache.putToHash("h", "7:1700000000", Map.of("score", 90), TTL);
        verify(hashes).put("h", "7:1700000000", "{\"score\":90}");
        verify(redis).expire("h", TTL);
    }

    @Test
    void missingOrBrokenValuesAreJustMisses() {
        assertNull(cache.get("k"));
        assertNull(cache.getFromHash("h", "f"));
        when(values.get("broken")).thenReturn("not json");
        assertNull(cache.get("broken"), "存进去的数据坏了也当没有缓存");
    }

    @Test
    void redisProblemsNeverBreakTheRequest() {
        when(values.get("k")).thenThrow(new RedisConnectionFailureException("Connection refused"));
        when(hashes.get(anyString(), any())).thenThrow(new RedisConnectionFailureException("Connection refused"));
        when(redis.delete("k")).thenThrow(new RedisConnectionFailureException("Connection refused"));
        doThrow(new RedisConnectionFailureException("Connection refused")).when(values).set(anyString(), anyString(), any());
        doThrow(new RedisConnectionFailureException("Connection refused")).when(hashes).put(anyString(), any(), any());

        assertNull(cache.get("k"));
        assertNull(cache.getFromHash("h", "f"));
        cache.put("k", Map.of("a", 1), TTL);
        cache.putToHash("h", "f", Map.of("a", 1), TTL);
        cache.evict("k");

        // 读的两次都当没有缓存；写的三次都真的去写了（然后失败），但异常没有抛到调用方
        verify(values).set("k", "{\"a\":1}", TTL);
        verify(hashes).put("h", "f", "{\"a\":1}");
        verify(redis, never()).expire(anyString(), any());
    }

    @Test
    void evictDeletesTheKey() {
        cache.evict("k");

        verify(redis).delete("k");
    }
}
