package com.recruit.user.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("seeker_profile")
public class SeekerProfile {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String realName;
    private String gender;
    private LocalDate birthDate;
    private String city;
    private String education;
    private String school;
    private String major;
    private Integer workYears;
    private String skills;
    private String selfIntro;
    private LocalDateTime createdAt;
    /** 由数据库 ON UPDATE CURRENT_TIMESTAMP 维护；更新时不把实体里的旧值写回，否则这个时间永远不会变 */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
}
