-- ============================================================
-- 智能助手：用户与智能助手的对话记录
-- 幂等性说明: 可以重复执行（表已存在时跳过）
-- 用途:
--   每个用户可以开多个对话（assistant_conversation），一个对话里的每句话存一行（assistant_message）；
--   助手回答前查了哪个数据工具、这句话来自大模型还是本地规则，都记在消息上。
--   对话只属于创建它的用户，别的用户（包括管理员）读不到。
-- 之前已经建过库的，执行本脚本即可；新库直接用 schema.sql
-- ============================================================
USE smart_recruit;

CREATE TABLE IF NOT EXISTS assistant_conversation (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL COMMENT '对话属于哪个用户',
    title         VARCHAR(100) NOT NULL DEFAULT '' COMMENT '标题：取这个对话的第一句问话',
    message_count INT          NOT NULL DEFAULT 0 COMMENT '消息条数（用户和助手各算一条）',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后一条消息的时间；会话列表按它排',
    PRIMARY KEY (id),
    KEY idx_assistant_conversation_user (user_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '智能助手的对话';

CREATE TABLE IF NOT EXISTS assistant_message (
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
