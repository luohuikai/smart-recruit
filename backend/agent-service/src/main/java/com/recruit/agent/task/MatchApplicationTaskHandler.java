package com.recruit.agent.task;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.agent.client.AiPurpose;
import com.recruit.agent.dto.MatchApplicationRequest;
import com.recruit.agent.entity.AiTask;
import com.recruit.agent.feign.BizFeignClient;
import com.recruit.agent.service.AiCall;
import com.recruit.agent.service.AiCallRecorder;
import com.recruit.agent.service.AiMeta;
import com.recruit.agent.service.AiService;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 投递后的匹配算分任务：算出匹配分，再回写到 biz-service 的投递记录上。
 */
@Component
@RequiredArgsConstructor
public class MatchApplicationTaskHandler implements AiTaskService.TaskHandler {

    private final AiService aiService;
    private final BizFeignClient bizFeignClient;
    private final ObjectMapper objectMapper;

    @Override
    public String type() {
        return AiTask.TYPE_MATCH_APPLICATION;
    }

    @Override
    public Object handle(Long taskId, JsonNode payload) throws Exception {
        MatchApplicationRequest request = objectMapper.treeToValue(payload, MatchApplicationRequest.class);
        Map<String, Object> match = aiService.match(request.profile(), request.job(),
                new AiCall(AiPurpose.MATCH, request.userId(), "APPLICATION", request.applicationId()));
        AiMeta meta = (AiMeta) match.get(AiCallRecorder.META_KEY);

        Map<String, Object> writeBack = new LinkedHashMap<>();
        writeBack.put("taskId", taskId);
        writeBack.put("appliedAt", request.appliedAt());
        writeBack.put("score", match.get("score"));
        writeBack.put("summary", match.get("summary"));
        writeBack.put("highlights", match.get("highlights"));
        writeBack.put("gaps", match.get("gaps"));
        writeBack.put(AiCallRecorder.META_KEY, meta);

        Result<Boolean> response;
        try {
            response = bizFeignClient.updateApplicationMatch(request.applicationId(), writeBack);
        } catch (BusinessException e) {
            // biz-service 报错时是真实的 HTTP 状态码，Feign 的解码器把 code / message 还原成了业务异常。
            // 这里包成普通异常：回写失败要不要重试由任务框架按异常类型判断，和以前“返回的 code 不是 200”时保持一样
            throw new IllegalStateException("回写匹配分失败: " + e.getMessage(), e);
        }
        if (response == null || response.getCode() != 200) {
            throw new IllegalStateException("回写匹配分失败: " + (response == null ? "无响应" : response.getMessage()));
        }
        // 任务表里只留一份摘要；完整的匹配说明已经写进投递记录。
        // 输入在任务结束时会被清空，摘要里带上投递 ID，之后才查得出这条任务对应哪条投递
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("applicationId", request.applicationId());
        summary.put("accepted", Boolean.TRUE.equals(response.getData()));
        summary.put("source", meta.source());
        summary.put("score", match.get("score"));
        return summary;
    }
}
