-- ============================================================
-- AI 文字面试：候选人与 AI 面试官的对话记录
-- 幂等性说明: 可以重复执行（表已存在时跳过）
-- 用途:
--   AI 面试官按“AI 面试题”逐题提问、追问，对话按轮次存在这里；
--   生成的“面试问答记录”直接交给 AI 面试评价，HR 不必再手抄。
--   每一轮面试一个 session_no；当前进行到第几题、追问了几次，从消息本身推出来，不另设会话表。
-- 之前已经建过库的，执行本脚本即可；新库直接用 schema.sql
-- ============================================================
USE smart_recruit;

CREATE TABLE IF NOT EXISTS interview_chat_message (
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
