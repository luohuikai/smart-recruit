-- ============================================================
-- 岗位增加"职位类别"（方向）字段，并为已有岗位补上类别
-- 幂等性说明: 可以重复执行（字段已存在时跳过 ALTER，UPDATE 按主键覆盖）
-- 用途: 按方向筛选岗位（首页按职位类别筛、推荐召回先按类别筛）
-- ============================================================
USE smart_recruit;

-- ---------- 给 job 增加 category 字段（已存在则跳过） ----------
SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'job' AND COLUMN_NAME = 'category'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE job ADD COLUMN category VARCHAR(50) DEFAULT NULL COMMENT ''职位类别/方向，如 后端开发、前端开发'' AFTER title',
    'SELECT ''job.category 已存在，跳过'' AS info');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 已有 62 个岗位的类别（按岗位名称与技能人工归类） ----------
UPDATE job SET category = '后端开发'    WHERE id IN (1, 8, 9, 10, 20, 22, 56);
UPDATE job SET category = '前端开发'    WHERE id IN (2, 15, 23, 59, 60);
UPDATE job SET category = '产品经理'    WHERE id IN (3, 16);
UPDATE job SET category = '测试'        WHERE id IN (4, 17, 28, 45);
UPDATE job SET category = '算法'        WHERE id IN (5, 11, 12, 13, 14, 41, 62);
UPDATE job SET category = '数据分析'    WHERE id IN (6, 26);
UPDATE job SET category = '运维/DevOps' WHERE id IN (7, 31, 32, 33, 54);
UPDATE job SET category = '大数据'      WHERE id IN (24, 25, 27, 61);
UPDATE job SET category = '网络安全'    WHERE id IN (29, 30, 58);
UPDATE job SET category = '移动端'      WHERE id IN (38, 39, 40, 52);
UPDATE job SET category = '游戏开发'    WHERE id IN (42, 43, 44);
UPDATE job SET category = '嵌入式'      WHERE id IN (47, 48, 49, 50, 51);
UPDATE job SET category = '基础软件'    WHERE id IN (34, 35, 55);
UPDATE job SET category = 'UI/UX设计'   WHERE id IN (46);
UPDATE job SET category = '技术支持'    WHERE id IN (18, 37);
UPDATE job SET category = '全栈开发'    WHERE id IN (21);
UPDATE job SET category = '区块链'      WHERE id IN (36);
UPDATE job SET category = '网络工程'    WHERE id IN (53);
UPDATE job SET category = '数据库/DBA'  WHERE id IN (57);
UPDATE job SET category = '技术管理'    WHERE id IN (19);
