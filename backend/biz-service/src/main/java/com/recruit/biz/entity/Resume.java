package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("resume")
public class Resume {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long seekerId;
    private String fileName;
    private String filePath;
    private String fileType;
    private String rawText;
    /** AI 解析后的结构化信息(JSON 字符串) */
    private String parsedJson;
    /** 解析结果的来源：MODEL 大模型 / RULE 本地规则（取值见 AiSource） */
    private String parseSource;
    /** UPLOADED / PARSED / FAILED */
    private String status;
    private Integer isDefault;
    private LocalDateTime createdAt;
    /** 由数据库 ON UPDATE CURRENT_TIMESTAMP 维护；更新时不把实体里的旧值写回，否则这个时间永远不会变 */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
}
