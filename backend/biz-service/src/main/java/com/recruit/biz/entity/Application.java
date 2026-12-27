package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("application")
public class Application {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long jobId;
    private Long seekerId;
    private Long hrUserId;
    private Long resumeId;
    /** SUBMITTED / VIEWED / INTERVIEWING / OFFER / REJECTED / WITHDRAWN */
    private String status;
    /** 投递后由异步任务计算的匹配分；为空表示尚未算出 */
    private Integer matchScore;
    private String matchSummary;
    /** 匹配分的来源：MODEL 大模型 / RULE 本地规则（取值见 AiSource）；为空表示尚未算出 */
    private String matchSource;
    private String coverLetter;
    private LocalDateTime createdAt;
    /** 由数据库 ON UPDATE CURRENT_TIMESTAMP 维护；更新时不把实体里的旧值写回，否则这个时间永远不会变 */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
}
