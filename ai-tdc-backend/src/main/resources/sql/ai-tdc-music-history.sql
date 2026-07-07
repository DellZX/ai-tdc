-- AI-TDC 音乐生成历史记录表
-- 数据库: ai_tdc (42.192.210.146:3306)
-- 表名: ai_td_music_history

CREATE TABLE IF NOT EXISTS `ai_td_music_history` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `prompt`      VARCHAR(500) NOT NULL COMMENT '音乐描述提示词',
    `lyrics`      TEXT DEFAULT NULL COMMENT '自定义歌词',
    `title`       VARCHAR(100) DEFAULT NULL COMMENT '歌曲标题',
    `style`       VARCHAR(50) DEFAULT NULL COMMENT '音乐风格',
    `mode`        VARCHAR(20) DEFAULT NULL COMMENT '生成模式：custom/auto',
    `task_id`     VARCHAR(128) DEFAULT NULL COMMENT 'MiniMax任务ID',
    `audio_url`   VARCHAR(512) DEFAULT NULL COMMENT '音频文件URL',
    `status`      VARCHAR(20) NOT NULL DEFAULT 'pending' COMMENT '任务状态：pending/processing/completed/failed',
    `is_deleted`  TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
    `created_at`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    INDEX `idx_task_id` (`task_id`),
    INDEX `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI音乐生成历史记录';
