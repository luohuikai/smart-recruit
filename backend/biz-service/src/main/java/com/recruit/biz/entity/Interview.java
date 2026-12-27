package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("interview")
public class Interview {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long applicationId;
    private Long jobId;
    private Long seekerId;
    private Long hrUserId;
    private LocalDateTime interviewTime;
    /** ONLINE / OFFLINE */
    private String type;
    private String location;
    /** SCHEDULED / COMPLETED / CANCELLED */
    private String status;
    private String remark;
    private LocalDateTime createdAt;
    /** 由数据库 ON UPDATE CURRENT_TIMESTAMP 维护；更新时不把实体里的旧值写回，否则这个时间永远不会变 */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
}
