-- ============================================================
-- 企业增加“公司性质”字段，并为 6 家演示企业填上
-- 幂等性说明: 可以重复执行（字段已存在时跳过 ALTER，UPDATE 按主键覆盖）
-- 用途: HR 在“企业信息”里选；求职者在岗位列表的筛选面板里按它筛（外资 / 国企 / 民营 / 政府机关 / 事业单位）
-- ============================================================
USE smart_recruit;

-- ---------- 给 company 增加 nature 字段（已存在则跳过） ----------
SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'company' AND COLUMN_NAME = 'nature'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE company ADD COLUMN nature VARCHAR(20) DEFAULT NULL COMMENT ''公司性质：外资 / 国企 / 民营 / 政府机关 / 事业单位'' AFTER scale',
    'SELECT ''company.nature 已存在，跳过'' AS info');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 演示企业的公司性质 ----------
-- 演示数据里只有民营企业、外资企业、国有企业三种；筛选面板里的“政府机关”“事业单位”在新注册的 HR 选了它之后才会有岗位，
-- 在只有演示数据的库里这两项的数量是 0。新注册的企业不填这一项时存空，不参与公司性质筛选，在“全部”里照常能看到
UPDATE company SET nature = '民营' WHERE id IN (1, 2, 3, 5);
UPDATE company SET nature = '外资' WHERE id = 4;
UPDATE company SET nature = '国企' WHERE id = 6;
