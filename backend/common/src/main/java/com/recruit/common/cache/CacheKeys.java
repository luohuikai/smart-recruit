package com.recruit.common.cache;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 缓存键的名字，写在一处是为了让不同的服务清同一个键：
 * 推荐结果由 biz-service 写入，求职者改档案（user-service）或换简历（biz-service）时都要清掉它。
 *
 * 命名：cache:业务:主体。Redis 不可用时各项都自动退回不缓存，功能照常可用
 */
public final class CacheKeys {

    /** 推荐结果、匹配分的缓存时间 */
    public static final Duration AI_RESULT_TTL = Duration.ofMinutes(30);
    /** “今天看过”的标记比一天略长，过了当天的零点后自然失效 */
    public static final Duration VIEW_MARK_TTL = Duration.ofHours(26);
    /**
     * 智能助手“同一个对话一次只回答一句”的锁的过期时间。正常情况下回答完就释放，
     * 这么长只是兜底：服务中途停了，锁也会自己过期，不至于这个对话一直发不出话
     */
    public static final Duration ASSISTANT_LOCK_TTL = Duration.ofMinutes(3);

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private CacheKeys() {
    }

    /** 某个求职者的智能推荐结果 */
    public static String recommend(Long userId) {
        return "cache:recommend:" + userId;
    }

    /** 某份简历对各岗位的匹配分：一个哈希，字段是 岗位ID:岗位版本，简历重新解析时整个清掉 */
    public static String match(Long resumeId) {
        return "cache:match:" + resumeId;
    }

    /** 匹配分哈希里的字段。岗位改过（版本号变了）就当没算过，重新算 */
    public static String matchField(Long jobId, long jobVersion) {
        return jobId + ":" + jobVersion;
    }

    /** 某个人某天看过某个岗位的标记，用来保证浏览量每人每岗位每天只加一次 */
    public static String jobViewed(Long jobId, Long userId, LocalDate day) {
        return "job:viewed:" + jobId + ":" + userId + ":" + day.format(DAY);
    }

    /** 智能助手某个对话的“发送锁”：上一句还在回答时不接下一句，免得连点两下重复调用大模型 */
    public static String assistantLock(Long conversationId) {
        return "cache:assistant:lock:" + conversationId;
    }
}
