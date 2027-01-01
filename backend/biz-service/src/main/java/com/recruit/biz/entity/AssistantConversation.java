package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 智能助手的一个对话。一个用户可以开多个对话，会话列表按最后一条消息的时间排；
 * 标题取这个对话的第一句问话
 */
@Data
@TableName("assistant_conversation")
public class AssistantConversation {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String title;
    /** 消息条数，用户和助手各算一条 */
    private Integer messageCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
