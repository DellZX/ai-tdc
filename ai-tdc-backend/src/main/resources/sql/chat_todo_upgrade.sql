-- =====================================================================
-- 升级脚本：新建 AI 对话任务清单表 ai_td_chat_todo
-- 背景：2026-10-30 任务治理一期（Todo List）。AI 在多步任务中通过
--       todo_write 工具全量维护清单，SSE todo: 帧实时推送前端渲染。
-- =====================================================================

CREATE TABLE IF NOT EXISTS ai_td_chat_todo (
    id          BIGSERIAL PRIMARY KEY,
    session_id  VARCHAR(128) NOT NULL,
    user_id     BIGINT NOT NULL,
    content     VARCHAR(500) NOT NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'pending',
    sort_no     INT NOT NULL DEFAULT 0,
    is_deleted  SMALLINT NOT NULL DEFAULT 0,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_chat_todo_session ON ai_td_chat_todo (session_id, is_deleted, sort_no);
CREATE INDEX IF NOT EXISTS idx_chat_todo_user ON ai_td_chat_todo (user_id, is_deleted);

COMMENT ON TABLE ai_td_chat_todo IS 'AI对话任务清单表(单会话单清单,工具全量覆写)';
COMMENT ON COLUMN ai_td_chat_todo.id IS '主键ID';
COMMENT ON COLUMN ai_td_chat_todo.session_id IS '会话ID';
COMMENT ON COLUMN ai_td_chat_todo.user_id IS '归属用户ID';
COMMENT ON COLUMN ai_td_chat_todo.content IS '任务内容';
COMMENT ON COLUMN ai_td_chat_todo.status IS '状态:pending待办/in_progress进行中/completed已完成';
COMMENT ON COLUMN ai_td_chat_todo.sort_no IS '排序序号(同会话内展示顺序)';
COMMENT ON COLUMN ai_td_chat_todo.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_chat_todo.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_chat_todo.updated_at IS '更新时间';
