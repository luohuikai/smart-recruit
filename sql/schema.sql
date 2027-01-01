-- ============================================================
-- 智能招聘与面试评估系统 数据库脚本
-- MySQL 8.0  数据库: smart_recruit
--
-- 新建库用这一份就够了（17 张表）。它会先删掉库里已有的同名表再重建，数据全部清空：
-- 想保留数据的旧库不要执行它，按 docs/部署文档.md 里的顺序执行各个升级脚本。
-- ============================================================
CREATE DATABASE IF NOT EXISTS smart_recruit DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE smart_recruit;

SET FOREIGN_KEY_CHECKS = 0;
DROP TABLE IF EXISTS assistant_message;
DROP TABLE IF EXISTS assistant_conversation;
DROP TABLE IF EXISTS interview_chat_message;
DROP TABLE IF EXISTS interview_evaluation;
DROP TABLE IF EXISTS interview_question;
DROP TABLE IF EXISTS interview;
DROP TABLE IF EXISTS application;
DROP TABLE IF EXISTS talent_pool;
DROP TABLE IF EXISTS notification;
DROP TABLE IF EXISTS resume;
DROP TABLE IF EXISTS job;
DROP TABLE IF EXISTS company;
DROP TABLE IF EXISTS seeker_profile;
DROP TABLE IF EXISTS sys_user;
DROP TABLE IF EXISTS ai_task;
DROP TABLE IF EXISTS ai_call_log;
DROP TABLE IF EXISTS ai_job_vector;
SET FOREIGN_KEY_CHECKS = 1;

-- 1. 系统用户表（三种角色共用）
CREATE TABLE sys_user (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    username    VARCHAR(50)  NOT NULL COMMENT '登录账号',
    password    VARCHAR(100) NOT NULL COMMENT '密码(BCrypt)',
    role        VARCHAR(20)  NOT NULL COMMENT '角色: SEEKER求职者 / HR企业HR / ADMIN管理员',
    nickname    VARCHAR(50)  DEFAULT NULL COMMENT '昵称',
    phone       VARCHAR(20)  DEFAULT NULL COMMENT '手机号',
    email       VARCHAR(100) DEFAULT NULL COMMENT '邮箱',
    avatar      VARCHAR(255) DEFAULT NULL COMMENT '头像',
    status      TINYINT      NOT NULL DEFAULT 1 COMMENT '状态: 1正常 0禁用',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username),
    KEY idx_user_role (role)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '系统用户表';

-- 2. 求职者档案
CREATE TABLE seeker_profile (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL COMMENT 'sys_user.id',
    real_name   VARCHAR(50)  DEFAULT NULL COMMENT '真实姓名',
    gender      VARCHAR(10)  DEFAULT NULL COMMENT '性别',
    birth_date  DATE         DEFAULT NULL COMMENT '出生日期',
    city        VARCHAR(50)  DEFAULT NULL COMMENT '所在城市',
    education   VARCHAR(30)  DEFAULT NULL COMMENT '学历: 大专/本科/硕士/博士',
    school      VARCHAR(100) DEFAULT NULL COMMENT '毕业院校',
    major       VARCHAR(100) DEFAULT NULL COMMENT '专业',
    work_years  INT          NOT NULL DEFAULT 0 COMMENT '工作年限',
    skills      VARCHAR(500) DEFAULT NULL COMMENT '技能标签,逗号分隔',
    self_intro  TEXT         COMMENT '自我介绍',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_profile_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '求职者档案';

-- 3. 企业信息
CREATE TABLE company (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    hr_user_id  BIGINT       NOT NULL COMMENT '所属HR用户ID',
    name        VARCHAR(100) NOT NULL COMMENT '企业名称',
    industry    VARCHAR(50)  DEFAULT NULL COMMENT '所属行业',
    scale       VARCHAR(30)  DEFAULT NULL COMMENT '企业规模',
    nature      VARCHAR(20)  DEFAULT NULL COMMENT '公司性质：外资 / 国企 / 民营 / 政府机关 / 事业单位',
    city        VARCHAR(50)  DEFAULT NULL COMMENT '所在城市',
    address     VARCHAR(200) DEFAULT NULL COMMENT '企业地址',
    website     VARCHAR(200) DEFAULT NULL COMMENT '官网',
    description TEXT         COMMENT '企业介绍',
    logo        VARCHAR(255) DEFAULT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_company_hr (hr_user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '企业信息表';

-- 4. 岗位表
CREATE TABLE job (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    company_id     BIGINT       NOT NULL COMMENT '企业ID',
    hr_user_id     BIGINT       NOT NULL COMMENT '发布HR用户ID',
    title          VARCHAR(100) NOT NULL COMMENT '岗位名称',
    category       VARCHAR(50)  DEFAULT NULL COMMENT '职位类别/方向，如 后端开发、前端开发',
    city           VARCHAR(50)  DEFAULT NULL COMMENT '工作城市',
    salary_min     INT          NOT NULL DEFAULT 0 COMMENT '薪资下限(K/月)',
    salary_max     INT          NOT NULL DEFAULT 0 COMMENT '薪资上限(K/月)',
    job_type       VARCHAR(20)  NOT NULL DEFAULT '全职' COMMENT '全职/实习/兼职',
    education_req  VARCHAR(30)  DEFAULT '不限' COMMENT '学历要求',
    experience_req VARCHAR(30)  DEFAULT '不限' COMMENT '经验要求',
    headcount      INT          NOT NULL DEFAULT 1 COMMENT '招聘人数',
    skills         VARCHAR(300) DEFAULT NULL COMMENT '技能标签,逗号分隔',
    description    TEXT         COMMENT '岗位职责',
    requirements   TEXT         COMMENT '任职要求',
    highlights_json     VARCHAR(500)  DEFAULT NULL COMMENT '职位亮点JSON数组',
    keywords_json       VARCHAR(500)  DEFAULT NULL COMMENT '关键词JSON数组',
    looking_for         VARCHAR(500)  DEFAULT NULL COMMENT '我们在找谁：要找什么样的人',
    responsibilities_json VARCHAR(1000) DEFAULT NULL COMMENT '关键职责JSON数组',
    detail_source       VARCHAR(10)   DEFAULT NULL COMMENT '岗位介绍来源: MODEL大模型整理/RULE本地规则, HR自己写的为空',
    status         VARCHAR(20)  NOT NULL DEFAULT 'PUBLISHED' COMMENT 'DRAFT草稿 / PUBLISHED招聘中 / CLOSED已关闭',
    view_count     INT          NOT NULL DEFAULT 0 COMMENT '浏览量',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_job_hr (hr_user_id),
    KEY idx_job_company (company_id),
    KEY idx_job_status (status),
    KEY idx_job_city (city)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '岗位表';

-- 5. 简历表
CREATE TABLE resume (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    seeker_id   BIGINT       NOT NULL COMMENT '求职者用户ID',
    file_name   VARCHAR(200) DEFAULT NULL COMMENT '原始文件名',
    file_path   VARCHAR(300) DEFAULT NULL COMMENT '存储路径',
    file_type   VARCHAR(20)  DEFAULT NULL COMMENT '文件类型 pdf/docx/txt',
    raw_text    MEDIUMTEXT   COMMENT '抽取出的原始文本',
    parsed_json TEXT         COMMENT 'AI解析后的结构化信息(JSON)',
    parse_source VARCHAR(16) DEFAULT NULL COMMENT '解析结果来源: MODEL大模型 / RULE本地规则',
    status      VARCHAR(20)  NOT NULL DEFAULT 'UPLOADED' COMMENT 'UPLOADED已上传 / PARSED已解析 / FAILED解析失败',
    is_default  TINYINT      NOT NULL DEFAULT 0 COMMENT '是否默认简历',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_resume_seeker (seeker_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '简历表';

-- 6. 投递记录表
CREATE TABLE application (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    job_id        BIGINT       NOT NULL,
    seeker_id     BIGINT       NOT NULL,
    hr_user_id    BIGINT       NOT NULL COMMENT '岗位所属HR(冗余,便于查询)',
    resume_id     BIGINT       DEFAULT NULL COMMENT '投递使用的简历',
    status        VARCHAR(20)  NOT NULL DEFAULT 'SUBMITTED' COMMENT 'SUBMITTED已投递 / VIEWED已查看 / INTERVIEWING面试中 / OFFER已录用 / REJECTED不合适 / WITHDRAWN已撤回',
    match_score   INT          DEFAULT NULL COMMENT '匹配评分0-100; 投递后由异步任务计算，投递请求不等它',
    match_summary VARCHAR(1000) DEFAULT NULL COMMENT '匹配说明',
    match_source  VARCHAR(16)  DEFAULT NULL COMMENT '匹配分来源: MODEL大模型 / RULE本地规则; 为空表示尚未算出',
    cover_letter  VARCHAR(1000) DEFAULT NULL COMMENT '求职附言',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_seeker (job_id, seeker_id),
    KEY idx_app_seeker (seeker_id),
    KEY idx_app_hr (hr_user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '投递记录表';

-- 7. 面试表
CREATE TABLE interview (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT      NOT NULL,
    job_id        BIGINT       NOT NULL,
    seeker_id     BIGINT       NOT NULL,
    hr_user_id    BIGINT       NOT NULL,
    interview_time DATETIME    NOT NULL COMMENT '面试时间',
    type          VARCHAR(20)  NOT NULL DEFAULT 'ONLINE' COMMENT 'ONLINE线上面试 / OFFLINE线下面试',
    location      VARCHAR(300) DEFAULT NULL COMMENT '会议链接或面试地址',
    status        VARCHAR(20)  NOT NULL DEFAULT 'SCHEDULED' COMMENT 'SCHEDULED已预约 / COMPLETED已完成 / CANCELLED已取消',
    remark        VARCHAR(500) DEFAULT NULL COMMENT '备注',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_int_app (application_id),
    KEY idx_int_seeker (seeker_id),
    KEY idx_int_hr (hr_user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '面试预约表';

-- 8. AI 面试题表
CREATE TABLE interview_question (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    application_id   BIGINT      NOT NULL COMMENT '关联投递记录',
    category         VARCHAR(30) DEFAULT NULL COMMENT '题目类别: 技术基础/项目经验/情景应对等',
    content          TEXT        NOT NULL COMMENT '面试题目',
    reference_answer TEXT        COMMENT '参考答案要点',
    sort             INT         NOT NULL DEFAULT 0,
    source           VARCHAR(16) DEFAULT NULL COMMENT '生成方式: MODEL大模型 / RULE本地规则',
    created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_q_app (application_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI面试题表';

-- 9. AI 面试评价表
CREATE TABLE interview_evaluation (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    interview_id    BIGINT      NOT NULL,
    application_id  BIGINT      NOT NULL,
    dialogue        MEDIUMTEXT  COMMENT '面试对话/问答记录',
    dimensions_json TEXT        COMMENT '维度评分JSON,如{"专业技能":85,...}',
    overall_score   INT         DEFAULT NULL COMMENT '综合得分',
    suggestion      VARCHAR(30) DEFAULT NULL COMMENT '建议: 建议录用/待定/不建议录用',
    summary         TEXT        COMMENT 'AI评价总结',
    reasons_json    VARCHAR(2000) DEFAULT NULL COMMENT '每个维度的一句话依据JSON',
    evidence_json   TEXT        COMMENT '每道题的核对结果JSON: [{index,relevance,flags,comment}]',
    source          VARCHAR(16) DEFAULT NULL COMMENT '评价来源: MODEL大模型 / RULE本地规则',
    created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_eval_interview (interview_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI面试评价表';

-- 10. 消息通知表
CREATE TABLE notification (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    user_id    BIGINT        NOT NULL COMMENT '接收用户ID',
    title      VARCHAR(100)  NOT NULL,
    content    VARCHAR(1000) DEFAULT NULL,
    type       VARCHAR(30)   NOT NULL DEFAULT 'SYSTEM' COMMENT 'SYSTEM/APPLICATION/INTERVIEW/EVALUATION',
    is_read    TINYINT       NOT NULL DEFAULT 0,
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_notify_user (user_id, is_read)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '消息通知表';

-- 11. 人才库表
CREATE TABLE talent_pool (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    hr_user_id  BIGINT       NOT NULL COMMENT 'HR用户ID',
    seeker_id   BIGINT       NOT NULL COMMENT '候选人用户ID',
    resume_id   BIGINT       DEFAULT NULL COMMENT '关联简历',
    tags        VARCHAR(200) DEFAULT NULL COMMENT '人才标签',
    note        VARCHAR(500) DEFAULT NULL COMMENT 'HR备注',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_pool_hr_seeker (hr_user_id, seeker_id),
    KEY idx_pool_seeker (seeker_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '企业人才库表';

-- 12. AI 调用日志（agent-service 持有）
-- 每次大模型调用、以及每次降级为本地规则，各记一行。
-- 不保存提示词和回复的原文（里面有简历等个人信息），只记规模与用量
CREATE TABLE ai_call_log (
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

-- 13. AI 异步任务（agent-service 持有）
CREATE TABLE ai_task (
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

-- 13.1 岗位向量缓存（agent-service 持有；推荐召回按相似度排岗位时用，岗位文本改了或换了模型就重算）
CREATE TABLE ai_job_vector (
    job_id     BIGINT      NOT NULL COMMENT '岗位 ID',
    model      VARCHAR(64) NOT NULL COMMENT '算这个向量用的向量化模型',
    text_hash  VARCHAR(64) NOT NULL COMMENT '岗位文本的哈希；岗位改了就对不上',
    dimensions INT         NOT NULL COMMENT '向量维度',
    vector     MEDIUMTEXT  NOT NULL COMMENT '向量：float 按字节排好后做 Base64',
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (job_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '岗位向量缓存';

-- 14. AI 文字面试对话记录（候选人求职者与 AI 面试官的对话；评价直接取用）
CREATE TABLE interview_chat_message (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    application_id BIGINT      NOT NULL COMMENT '投递记录',
    session_no     INT         NOT NULL DEFAULT 1 COMMENT '第几轮面试；同一投递可以重新面试',
    role           VARCHAR(16) NOT NULL COMMENT 'INTERVIEWER 面试官 / CANDIDATE 候选人 / SYSTEM 系统',
    action         VARCHAR(16) DEFAULT NULL COMMENT '面试官这条话的性质: ask 开场提出第1题 / probe 追问 / move_on 进入下一题 / wrap_up 结束；系统消息: finish 候选人主动结束',
    question_no    INT         DEFAULT NULL COMMENT '这条话对应第几题（从 0 开始）',
    content        TEXT        NOT NULL COMMENT '消息内容',
    source         VARCHAR(16) DEFAULT NULL COMMENT '面试官这条话的来源: MODEL大模型 / RULE本地规则；开场白和系统消息为空',
    created_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_chat_app_session (application_id, session_no, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 文字面试对话记录';

-- 15. 智能助手的对话与消息（用户和智能助手的一问一答；助手回答前可以查平台里的数据，查了什么记在消息上）
CREATE TABLE assistant_conversation (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL COMMENT '对话属于哪个用户',
    title         VARCHAR(100) NOT NULL DEFAULT '' COMMENT '标题：取这个对话的第一句问话',
    message_count INT          NOT NULL DEFAULT 0 COMMENT '消息条数（用户和助手各算一条）',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后一条消息的时间；会话列表按它排',
    PRIMARY KEY (id),
    KEY idx_assistant_conversation_user (user_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '智能助手的对话';

CREATE TABLE assistant_message (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT      NOT NULL COMMENT '属于哪个对话',
    role            VARCHAR(16) NOT NULL COMMENT 'USER 用户 / ASSISTANT 助手',
    content         TEXT        NOT NULL COMMENT '消息内容',
    tool            VARCHAR(40) DEFAULT NULL COMMENT '助手回答前查了哪个数据工具；没查为空',
    source          VARCHAR(16) DEFAULT NULL COMMENT '助手这句话的来源: MODEL 大模型 / RULE 本地规则；用户消息为空',
    model           VARCHAR(60) DEFAULT NULL COMMENT '回答用的模型名称；本地规则回答为空',
    fallback_reason VARCHAR(32) DEFAULT NULL COMMENT '退回本地规则的原因（NOT_CONFIGURED / RATE_LIMITED / TIMEOUT / BAD_RESPONSE / MODEL_ERROR）',
    created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_assistant_message_conversation (conversation_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '智能助手的对话记录';
