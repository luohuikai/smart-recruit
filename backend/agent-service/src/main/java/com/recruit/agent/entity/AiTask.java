package com.recruit.agent.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 异步任务。耗时的大模型计算先登记成任务，由工作线程执行；服务重启后由轮询重新领起。
 */
@Data
@TableName("ai_task")
public class AiTask {

    public static final String TYPE_MATCH_APPLICATION = "MATCH_APPLICATION";

    public static final String PENDING = "PENDING";
    public static final String RUNNING = "RUNNING";
    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String FAILED = "FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 任务类型，决定由哪个处理器执行 */
    private String taskType;
    /** PENDING / RUNNING / SUCCEEDED / FAILED */
    private String status;
    /** 任务输入的 JSON。任务结束后清空：里面有简历原文 */
    private String payloadJson;
    private String resultJson;
    /** 最后一次失败的原因 */
    private String error;
    /** 已执行次数 */
    private Integer attempts;
    /** 最早可执行时间；失败后按次数退避 */
    private LocalDateTime nextRunAt;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;
}
