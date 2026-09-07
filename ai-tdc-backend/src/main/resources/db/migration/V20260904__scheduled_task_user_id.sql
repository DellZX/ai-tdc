-- ============================================================================
-- 定时任务归属用户隔离：为 ai_td_scheduled_task 增加 user_id 列
-- 数据库: ai_tdc (PostgreSQL)
-- 说明: user_id 为空表示历史遗留任务(不归属任何个人,个人列表不展示)
-- 创建者: ai-tdc
-- 创建日期: 2026-09-04
-- ============================================================================

ALTER TABLE ai_td_scheduled_task ADD COLUMN IF NOT EXISTS user_id INTEGER;

COMMENT ON COLUMN ai_td_scheduled_task.user_id IS '归属用户ID，NULL 表示历史遗留任务';

CREATE INDEX IF NOT EXISTS idx_scheduled_task_user ON ai_td_scheduled_task (user_id);