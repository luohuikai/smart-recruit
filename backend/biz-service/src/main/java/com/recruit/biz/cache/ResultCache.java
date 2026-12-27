package com.recruit.biz.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

/**
 * Redis 里的结果缓存：推荐结果、简历与岗位的匹配分。
 *
 * 读不出来、Redis 没启动、数据格式对不上，一律当作没有缓存，功能照常可用，只是慢一点；
 * 写入失败也只记一条日志，不影响请求的结果。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResultCache {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /** 取一个整存的对象；没有或读不出来返回 null */
    public Map<String, Object> get(String key) {
        try {
            String json = redisTemplate.opsForValue().get(key);
            return json == null ? null : objectMapper.readValue(json, MAP);
        } catch (RuntimeException | java.io.IOException e) {
            unavailable("读", key, e);
            return null;
        }
    }

    public void put(String key, Map<String, Object> value, Duration ttl) {
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (RuntimeException | java.io.IOException e) {
            unavailable("写", key, e);
        }
    }

    /** 取哈希里的一个字段（匹配分：一份简历一个哈希，一个岗位一个字段） */
    public Map<String, Object> getFromHash(String key, String field) {
        try {
            String json = (String) redisTemplate.opsForHash().get(key, field);
            return json == null ? null : objectMapper.readValue(json, MAP);
        } catch (RuntimeException | java.io.IOException e) {
            unavailable("读", key, e);
            return null;
        }
    }

    /** 写入哈希的一个字段，并把整个哈希的过期时间重新设成 ttl */
    public void putToHash(String key, String field, Map<String, Object> value, Duration ttl) {
        try {
            redisTemplate.opsForHash().put(key, field, objectMapper.writeValueAsString(value));
            redisTemplate.expire(key, ttl);
        } catch (RuntimeException | java.io.IOException e) {
            unavailable("写", key, e);
        }
    }

    /** 清掉一个键（简历或档案变了、用户点了“换一批”时用）。清不掉也不影响后面的重新计算 */
    public void evict(String key) {
        try {
            redisTemplate.delete(key);
        } catch (RuntimeException e) {
            unavailable("清", key, e);
        }
    }

    private void unavailable(String action, String key, Exception e) {
        log.warn("Redis 不可用：{}缓存 {} 失败，功能照常可用，只是这次不走缓存（{}）", action, key, e.getMessage());
    }
}
