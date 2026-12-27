package com.recruit.biz.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("job")
public class Job {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long companyId;
    private Long hrUserId;
    private String title;
    /** 职位类别/方向，如 后端开发、前端开发；HR 发布时选择，可以为空 */
    private String category;
    private String city;
    private Integer salaryMin;
    private Integer salaryMax;
    private String jobType;
    private String educationReq;
    private String experienceReq;
    private Integer headcount;
    private String skills;
    private String description;
    private String requirements;
    /** 岗位介绍：职位亮点、关键词、“我们在找谁？”、关键职责。大模型整理或 HR 手填的，保存前都经过 JobDetail 整理 */
    private String highlightsJson;
    private String keywordsJson;
    private String lookingFor;
    private String responsibilitiesJson;
    /** 岗位介绍的来源：MODEL 大模型整理 / RULE 本地规则；HR 自己写的或改过的为空 */
    private String detailSource;
    /** 解析好的岗位介绍列表，只给接口返回用，不落库 */
    @TableField(exist = false)
    private List<String> highlights;
    @TableField(exist = false)
    private List<String> keywords;
    @TableField(exist = false)
    private List<String> responsibilities;
    /** DRAFT / PUBLISHED / CLOSED */
    private String status;
    private Integer viewCount;
    private LocalDateTime createdAt;
    /** 由数据库 ON UPDATE CURRENT_TIMESTAMP 维护；更新时不把实体里的旧值写回，否则这个时间永远不会变 */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
}
