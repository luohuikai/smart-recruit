package com.recruit.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 岗位向量缓存。推荐召回要拿岗位向量和候选人向量比相似度，
 * 每次请求现算全部岗位太慢，所以算过一次就存下来；岗位文本变了或换了向量化模型再重算
 */
@Data
@TableName("ai_job_vector")
public class AiJobVector {

    @TableId(type = IdType.INPUT)
    private Long jobId;
    /** 算这个向量用的向量化模型 */
    private String model;
    /** 岗位文本的哈希；岗位改了哈希就对不上 */
    private String textHash;
    private Integer dimensions;
    /** 向量：float 按字节排好后做 Base64 */
    private String vector;
    private LocalDateTime updatedAt;
}
