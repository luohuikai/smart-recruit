package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 文字面试里的一条消息。面试进行到第几题、追问了几次都从消息本身推出来，不另设会话表
 */
@Data
@TableName("interview_chat_message")
public class InterviewChatMessage {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long applicationId;
    /** 第几轮面试；同一投递可以重新面试 */
    private Integer sessionNo;
    /** INTERVIEWER 面试官 / CANDIDATE 候选人 / SYSTEM 系统 */
    private String role;
    /** 面试官：ask 开场提出第 1 题 / probe 追问 / move_on 进入下一题 / wrap_up 结束；系统：finish 候选人主动结束 */
    private String action;
    /** 这条话对应第几题（从 0 开始） */
    private Integer questionNo;
    private String content;
    /** 面试官这句话的来源：MODEL 大模型 / RULE 本地规则；开场白和系统消息为空 */
    private String source;
    private LocalDateTime createdAt;

    public static final String ROLE_INTERVIEWER = "INTERVIEWER";
    public static final String ROLE_CANDIDATE = "CANDIDATE";
    public static final String ROLE_SYSTEM = "SYSTEM";
    public static final String ACTION_ASK = "ask";
    public static final String ACTION_PROBE = "probe";
    public static final String ACTION_MOVE_ON = "move_on";
    public static final String ACTION_WRAP_UP = "wrap_up";
    public static final String ACTION_FINISH = "finish";
}
