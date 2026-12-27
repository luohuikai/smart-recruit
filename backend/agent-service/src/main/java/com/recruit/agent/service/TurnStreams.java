package com.recruit.agent.service;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 面试官“这一轮正在生成的话”。模型是流式返回的，这里记下到目前为止已经出来的字，
 * biz-service 轮询 {@code GET /internal/streams/{applicationId}} 取走给页面显示，候选人就能边生成边看到。
 *
 * 只放在内存里：它只是“正在生成的半截话”，这一轮结束后以落库的完整消息为准，服务重启丢了也无所谓。
 * 条目按投递 ID 区分，一轮结束就标成 done，超过几分钟没更新的会被清掉，不会越积越多。
 */
@Component
public class TurnStreams {

    /** thinking：模型还没开始说话（或者 action 先出来、message 里还没有字）；speaking：已经出来一部分；done：这一轮结束了 */
    public static final String THINKING = "thinking";
    public static final String SPEAKING = "speaking";
    public static final String DONE = "done";

    /** 一轮面试官回复最长几百字，半截话留这么多足够 */
    private static final int MAX_CHARS = 600;
    private static final long TTL_MS = 5 * 60 * 1000;
    private static final int MAX_ENTRIES = 500;

    /** 给轮询方看的快照 */
    public record Turn(String phase, String partial) {
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("phase", phase);
            map.put("partial", partial);
            return map;
        }
    }

    private static final class Entry {
        private volatile String phase = THINKING;
        private final StringBuilder text = new StringBuilder();
        private volatile long updatedAt = System.currentTimeMillis();

        private synchronized void speak(String partial) {
            // 模型先写的是 action，message 里还没出来字：对候选人来说仍然是“在想”
            phase = partial.isEmpty() ? THINKING : SPEAKING;
            text.setLength(0);
            text.append(partial.length() <= MAX_CHARS ? partial : partial.substring(0, MAX_CHARS));
            updatedAt = System.currentTimeMillis();
        }

        private synchronized void done() {
            phase = DONE;
            text.setLength(0);
            updatedAt = System.currentTimeMillis();
        }

        private synchronized Turn snapshot() {
            return new Turn(phase, text.toString());
        }
    }

    private final ConcurrentHashMap<Long, Entry> entries = new ConcurrentHashMap<>();

    /** 候选人的回答已经送到，模型开始想这一轮说什么 */
    public void thinking(Long applicationId) {
        if (applicationId == null) {
            return;
        }
        prune();
        entries.put(applicationId, new Entry());
    }

    /** 模型已经说出来的部分（从这句话开头算起的全文，不是增量） */
    public void speak(Long applicationId, String partialSoFar) {
        if (applicationId == null) {
            return;
        }
        Entry entry = entries.get(applicationId);
        if (entry != null) {
            entry.speak(partialSoFar == null ? "" : partialSoFar);
        }
    }

    /** 这一轮结束了（不管是模型说的还是模板话术）：之后轮询拿到的是 done，页面不会再显示半截话 */
    public void done(Long applicationId) {
        if (applicationId == null) {
            return;
        }
        Entry entry = entries.get(applicationId);
        if (entry != null) {
            entry.done();
        }
    }

    /** 当前快照；这份投递这一轮不在生成（或者已经过期）时返回 null */
    public Turn turn(Long applicationId) {
        if (applicationId == null) {
            return null;
        }
        Entry entry = entries.get(applicationId);
        if (entry == null) {
            return null;
        }
        if (System.currentTimeMillis() - entry.updatedAt > TTL_MS) {
            entries.remove(applicationId, entry);
            return null;
        }
        return entry.snapshot();
    }

    int size() {
        return entries.size();
    }

    /** 清掉过期的；条数仍然太多时，把最早的整批清掉（内存比“每个轮询都准确”重要） */
    private void prune() {
        long now = System.currentTimeMillis();
        entries.entrySet().removeIf(e -> now - e.getValue().updatedAt > TTL_MS);
        if (entries.size() > MAX_ENTRIES) {
            entries.clear();
        }
    }
}
