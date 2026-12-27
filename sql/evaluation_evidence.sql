-- ============================================================
-- AI 面试评价：评分依据
-- 幂等性说明: 可以重复执行（列已存在时跳过）
-- 用途:
--   AI 面试评价除了四个维度的分，还给出每个维度的一句话依据（reasons_json）
--   和每道题的核对结果（evidence_json：是否对题、有没有夹带指令或堆砌术语、一句话点评）。
--   HR 由此看得到分是怎么来的。
-- 之前已经建过库的，执行本脚本即可；新库直接用 schema.sql
-- ============================================================
USE smart_recruit;

SET @has_reasons = (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_evaluation' AND COLUMN_NAME = 'reasons_json');
SET @ddl = IF(@has_reasons = 0,
              'ALTER TABLE interview_evaluation ADD COLUMN reasons_json VARCHAR(2000) DEFAULT NULL COMMENT ''每个维度的一句话依据JSON'' AFTER summary',
              'SELECT ''reasons_json 已存在''');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_evidence = (SELECT COUNT(*) FROM information_schema.COLUMNS
                     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_evaluation' AND COLUMN_NAME = 'evidence_json');
SET @ddl = IF(@has_evidence = 0,
              'ALTER TABLE interview_evaluation ADD COLUMN evidence_json TEXT COMMENT ''每道题的核对结果JSON: [{index,relevance,flags,comment}]'' AFTER reasons_json',
              'SELECT ''evidence_json 已存在''');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
