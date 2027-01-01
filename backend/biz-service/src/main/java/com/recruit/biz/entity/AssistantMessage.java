package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 智能助手里的一条消息。助手回答前查了哪个数据工具、这句话来自大模型还是本地规则，都记在这条消息上
 */
@Data
@TableName("assistant_message")
public class AssistantMessage {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long conversationId;
    /** USER 用户 / ASSISTANT 助手 */
    private String role;
    private String content;
    /** 助手回答前查了哪个数据工具；没查（用户消息、闲聊）为空 */
    private String tool;
    /** 助手这句话的来源：MODEL 大模型 / RULE 本地规则；用户消息为空 */
    private String source;
    /** 回答用的模型名称；本地规则回答为空 */
    private String model;
    /** 退回本地规则的原因（见 AiCallLog.REASON_*）；大模型回答、用户消息为空 */
    private String fallbackReason;
    private LocalDateTime createdAt;

    public static final String ROLE_USER = "USER";
    public static final String ROLE_ASSISTANT = "ASSISTANT";
}
