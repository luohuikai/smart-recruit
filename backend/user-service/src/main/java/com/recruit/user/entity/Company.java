package com.recruit.user.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("company")
public class Company {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long hrUserId;
    private String name;
    private String industry;
    private String scale;
    /**
     * 公司性质：外资 / 国企 / 民营 / 政府机关 / 事业单位，见 CompanyNatures；没选的为空。
     * 保存企业信息时整份提交，所以 HR 把它改回“不选”也要能存成空：更新时这一列总是写
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String nature;
    private String city;
    private String address;
    private String website;
    private String description;
    private String logo;
    private LocalDateTime createdAt;
    /** 由数据库 ON UPDATE CURRENT_TIMESTAMP 维护；更新时不把实体里的旧值写回，否则这个时间永远不会变 */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
}
