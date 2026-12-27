package com.recruit.agent.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.recruit.agent.client.LlmException;
import com.recruit.common.ai.AiSource;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 调用日志：每次大模型调用、以及每次降级为本地规则，各一行。
 * 不保存提示词和回复的原文（里面有简历等个人信息），只记规模与用量。
 */
@Data
@TableName("ai_call_log")
public class AiCallLog {

    /** 结果来源（取值与 biz-service、前端共用） */
    public static final String SOURCE_MODEL = AiSource.MODEL;
    public static final String SOURCE_RULE = AiSource.RULE;

    /** 没有配置 Key，直接用规则 */
    public static final String REASON_NOT_CONFIGURED = "NOT_CONFIGURED";
    /** 服务商限流 */
    public static final String REASON_RATE_LIMITED = "RATE_LIMITED";
    /** 等待模型回应超时 */
    public static final String REASON_TIMEOUT = "TIMEOUT";
    /** 模型回了，但内容不是要的格式（不是合法 JSON、缺字段、没有 choices） */
    public static final String REASON_BAD_RESPONSE = "BAD_RESPONSE";
    /** 其它调用失败：Key 不对、连不上服务商、服务商内部错误等 */
    public static final String REASON_MODEL_ERROR = "MODEL_ERROR";

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 发起业务的用户；系统发起的为空 */
    private Long userId;
    /** 用途，取 {@link com.recruit.agent.client.AiPurpose} 的名字 */
    private String purpose;
    /** 关联的业务对象类型，如 APPLICATION / RESUME / INTERVIEW */
    private String refType;
    private Long refId;
    /** MODEL = 大模型，RULE = 本地规则 */
    private String source;
    /** 模型名；规则结果为空 */
    private String model;
    private Integer promptTokens;
    private Integer completionTokens;
    /** 提示词字符数 */
    private Integer promptChars;
    private Integer latencyMs;
    /** 是否得到了结果；规则也没有得出结果时为 false */
    private Boolean ok;
    /** 降级为规则的原因，见上面的 REASON_*；结果来自大模型时为空 */
    private String fallbackReason;
    /** 由数据库默认值生成 */
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

    /**
     * 大模型这一步抛出的异常对应哪一种降级原因。
     * 模型回的内容不是合法 JSON 时 Jackson 抛的是 JsonProcessingException，也算“格式不对”。
     */
    public static String fallbackReasonOf(Exception e) {
        if (e instanceof LlmException llm) {
            return switch (llm.kind()) {
                case RATE_LIMITED -> REASON_RATE_LIMITED;
                case TIMEOUT -> REASON_TIMEOUT;
                case BAD_RESPONSE -> REASON_BAD_RESPONSE;
                case HTTP_ERROR, CONNECTION -> REASON_MODEL_ERROR;
            };
        }
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof JsonProcessingException) {
                return REASON_BAD_RESPONSE;
            }
        }
        return REASON_MODEL_ERROR;
    }
}
