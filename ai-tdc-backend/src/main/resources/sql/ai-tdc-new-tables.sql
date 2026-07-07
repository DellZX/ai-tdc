-- AI-TDC 新业务表（ai_tdc 数据库，42.192.210.146:3306）
-- 包含：对话历史、MCP工具调用日志
-- 音乐历史表见 ai-tdc-music-history.sql

-- ==============================================
-- 对话历史记录表
-- ==============================================
CREATE TABLE IF NOT EXISTS `ai_td_chat_history` (
    `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `session_id`   VARCHAR(128) NOT NULL COMMENT '会话ID',
    `role`         VARCHAR(20) NOT NULL COMMENT '角色：user/assistant/system',
    `content`      TEXT NOT NULL COMMENT '消息内容',
    `is_deleted`   TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
    `created_at`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    INDEX `idx_session_id` (`session_id`),
    INDEX `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI对话历史记录';

-- ==============================================
-- MCP工具调用日志表
-- ==============================================
CREATE TABLE IF NOT EXISTS `ai_td_mcp_tool_log` (
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `tool_name`     VARCHAR(128) NOT NULL COMMENT '工具名称',
    `input_params`  TEXT DEFAULT NULL COMMENT '输入参数JSON',
    `output_result` TEXT DEFAULT NULL COMMENT '输出结果JSON',
    `status`        VARCHAR(20) NOT NULL DEFAULT 'success' COMMENT '调用状态：success/failed',
    `duration_ms`   BIGINT UNSIGNED DEFAULT NULL COMMENT '调用耗时毫秒',
    `caller`        VARCHAR(128) DEFAULT NULL COMMENT '调用者标识',
    `error_msg`     TEXT DEFAULT NULL COMMENT '错误信息',
    `is_deleted`    TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
    `created_at`    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    INDEX `idx_tool_name` (`tool_name`),
    INDEX `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MCP工具调用日志';
