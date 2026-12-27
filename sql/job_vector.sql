-- ============================================================
-- 岗位向量缓存（推荐召回用）
-- 幂等性说明: 可以重复执行（表已存在时跳过）
-- 用途:
--   岗位推荐不再把全部在招岗位都发给大模型：先在代码里按求职者的技能方向筛岗位，
--   再按岗位向量和候选人向量的相似度取前 10 个交给模型排序。
--   岗位向量算一次就存进这张表，岗位文本改了或换了向量化模型才重算。
-- 之前已经建过库的，执行本脚本即可；新库直接用 schema.sql
-- ============================================================
USE smart_recruit;

CREATE TABLE IF NOT EXISTS ai_job_vector (
    job_id     BIGINT      NOT NULL COMMENT '岗位 ID',
    model      VARCHAR(64) NOT NULL COMMENT '算这个向量用的向量化模型',
    text_hash  VARCHAR(64) NOT NULL COMMENT '岗位文本的哈希；岗位改了就对不上',
    dimensions INT         NOT NULL COMMENT '向量维度',
    vector     MEDIUMTEXT  NOT NULL COMMENT '向量：float 按字节排好后做 Base64',
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (job_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '岗位向量缓存';
