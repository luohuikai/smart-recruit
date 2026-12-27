package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("interview_question")
public class InterviewQuestion {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long applicationId;
    private String category;
    private String content;
    private String referenceAnswer;
    private Integer sort;
    /** 生成方式：MODEL 大模型 / RULE 本地规则（取值见 AiSource）；旧数据为空 */
    private String source;
    private LocalDateTime createdAt;
}
