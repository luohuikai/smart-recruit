-- ============================================================
-- AI 调用底座：调用日志表、异步任务表，以及 AI 结果的“来源”字段
-- 幂等性说明: 可以重复执行（表和字段已存在时跳过）
-- 用途:
--   1. ai_call_log  每次大模型调用或降级为本地规则各记一行，不保存提示词原文
--   2. ai_task      异步任务（投递后的匹配算分），服务重启后由轮询重新领起
--   3. 来源字段      AI 结果来自大模型还是本地规则；前端据此区分显示，没有 Key 时不再冒充 AI
-- 之前已经建过库的，执行本脚本即可；新库直接用 schema.sql
-- ============================================================
USE smart_recruit;

-- ---------- 1. AI 调用日志 ----------
CREATE TABLE IF NOT EXISTS ai_call_log (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    user_id           BIGINT       DEFAULT NULL COMMENT '发起业务的用户ID；系统发起的为空',
    purpose           VARCHAR(32)  NOT NULL COMMENT '哪个智能体: PARSE_RESUME简历解析/MATCH人岗匹配/RECOMMEND岗位推荐/QUESTIONS面试出题/INTERVIEW_CHAT AI面试官/EVALUATE面试评价/JOB_DETAIL岗位介绍',
    ref_type          VARCHAR(32)  DEFAULT NULL COMMENT '关联对象类型: RESUME简历/APPLICATION投递/JOB岗位/INTERVIEW面试',
    ref_id            BIGINT       DEFAULT NULL COMMENT '关联对象ID',
    source            VARCHAR(16)  NOT NULL COMMENT '结果来源: MODEL大模型 / RULE本地规则',
    model             VARCHAR(64)  DEFAULT NULL COMMENT '模型名；规则结果为空',
    prompt_tokens     INT          DEFAULT NULL COMMENT '提示词 token 数（服务商返回才有）',
    completion_tokens INT          DEFAULT NULL COMMENT '回复 token 数',
    prompt_chars      INT          DEFAULT NULL COMMENT '提示词字符数',
    latency_ms        INT          NOT NULL DEFAULT 0 COMMENT '耗时(毫秒)',
    ok                TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '1=得到结果; 0=规则也没有得出结果',
    fallback_reason   VARCHAR(32)  DEFAULT NULL COMMENT '降级为规则的原因: NOT_CONFIGURED未配置Key / RATE_LIMITED服务商限流 / TIMEOUT超时 / BAD_RESPONSE模型返回的格式不对 / MODEL_ERROR其它失败',
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_ai_call_log_purpose_time (purpose, created_at),
    KEY idx_ai_call_log_user_time (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 调用日志';

-- ---------- 2. AI 异步任务 ----------
CREATE TABLE IF NOT EXISTS ai_task (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    task_type     VARCHAR(32)  NOT NULL COMMENT '任务类型: MATCH_APPLICATION投递后的匹配算分',
    status        VARCHAR(16)  NOT NULL COMMENT 'PENDING待执行 / RUNNING执行中 / SUCCEEDED成功 / FAILED失败',
    payload_json  MEDIUMTEXT   COMMENT '任务输入(JSON)；任务结束后清空，里面是候选人档案和岗位信息',
    result_json   TEXT         COMMENT '任务结果(JSON)',
    error         VARCHAR(500) DEFAULT NULL COMMENT '最后一次失败的原因',
    attempts      INT          NOT NULL DEFAULT 0 COMMENT '已执行次数',
    next_run_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最早可执行时间；失败后按次数退避',
    started_at    DATETIME     DEFAULT NULL COMMENT '最近一次开始执行的时间',
    finished_at   DATETIME     DEFAULT NULL COMMENT '结束时间（成功或最终失败）',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_ai_task_status (status, next_run_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 异步任务';

-- ---------- 3. AI 结果的来源字段（已存在则跳过） ----------
-- 存量数据保持为空：它们不是这两条链路算出来的，不冒认来源
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'application' AND COLUMN_NAME = 'match_source') = 0,
    'ALTER TABLE application ADD COLUMN match_source VARCHAR(16) DEFAULT NULL COMMENT ''匹配分来源: MODEL大模型 / RULE本地规则; 为空表示尚未算出'' AFTER match_summary',
    'SELECT ''application.match_source 已存在，跳过'' AS info');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume' AND COLUMN_NAME = 'parse_source') = 0,
    'ALTER TABLE resume ADD COLUMN parse_source VARCHAR(16) DEFAULT NULL COMMENT ''解析结果来源: MODEL大模型 / RULE本地规则'' AFTER parsed_json',
    'SELECT ''resume.parse_source 已存在，跳过'' AS info');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_question' AND COLUMN_NAME = 'source') = 0,
    'ALTER TABLE interview_question ADD COLUMN source VARCHAR(16) DEFAULT NULL COMMENT ''生成方式: MODEL大模型 / RULE本地规则'' AFTER sort',
    'SELECT ''interview_question.source 已存在，跳过'' AS info');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_evaluation' AND COLUMN_NAME = 'source') = 0,
    'ALTER TABLE interview_evaluation ADD COLUMN source VARCHAR(16) DEFAULT NULL COMMENT ''评价来源: MODEL大模型 / RULE本地规则'' AFTER summary',
    'SELECT ''interview_evaluation.source 已存在，跳过'' AS info');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
