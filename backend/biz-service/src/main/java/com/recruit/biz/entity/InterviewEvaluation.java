package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("interview_evaluation")
public class InterviewEvaluation {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long interviewId;
    private Long applicationId;
    private String dialogue;
    private String dimensionsJson;
    private Integer overallScore;
    private String suggestion;
    private String summary;
    /** 每个维度的一句话依据，JSON：{"专业技能":"第 2、3 题讲清了…",…} */
    private String reasonsJson;
    /** 每道题的核对结果，JSON 数组：[{index, relevance, flags, comment}] */
    private String evidenceJson;
    /** 评价的来源：MODEL 大模型 / RULE 本地规则（取值见 AiSource）；旧数据为空 */
    private String source;
    private LocalDateTime createdAt;
}
