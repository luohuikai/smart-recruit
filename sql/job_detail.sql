-- ============================================================
-- 岗位介绍：职位亮点、关键词、“我们在找谁？”、关键职责
-- 幂等性说明: 可以重复执行（列已存在时跳过）
-- 用途:
--   岗位详情页原来只有 HR 填的“岗位职责”“任职要求”两段文字。
--   现在岗位多了一组结构化的介绍，可以由 HR 手填，也可以让大模型按岗位原文整理（HR 核对后保存）。
--   detail_source 记这组介绍的来源：MODEL 大模型整理 / RULE 本地规则；HR 自己写的或改过的为空。
-- 之前已经建过库的，执行本脚本即可；新库直接用 schema.sql
-- ============================================================
USE smart_recruit;

SET @has_detail = (SELECT COUNT(*) FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'job' AND COLUMN_NAME = 'highlights_json');
SET @ddl = IF(@has_detail = 0,
              'ALTER TABLE job
                 ADD COLUMN highlights_json VARCHAR(500) DEFAULT NULL COMMENT ''职位亮点JSON数组'' AFTER requirements,
                 ADD COLUMN keywords_json VARCHAR(500) DEFAULT NULL COMMENT ''关键词JSON数组'' AFTER highlights_json,
                 ADD COLUMN looking_for VARCHAR(500) DEFAULT NULL COMMENT ''我们在找谁：一句话说明要找什么样的人'' AFTER keywords_json,
                 ADD COLUMN responsibilities_json VARCHAR(1000) DEFAULT NULL COMMENT ''关键职责JSON数组'' AFTER looking_for,
                 ADD COLUMN detail_source VARCHAR(10) DEFAULT NULL COMMENT ''岗位介绍来源: MODEL大模型整理/RULE本地规则, HR自己写的为空'' AFTER responsibilities_json',
              'SELECT ''job.highlights_json 等列已存在''');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 关键词上限 30 个字符后一列最多要放 8 个：早期建成的库这一列只有 300，统一放宽到 500（可重复执行）
ALTER TABLE job MODIFY COLUMN keywords_json VARCHAR(500) DEFAULT NULL COMMENT '关键词JSON数组';
