-- ============================================================================
-- AI-TDC 会话事件日志表升级脚本
-- 说明: 新增 ai_td_agent_session_event，用于记录会话 turn 级运行轨迹
-- ============================================================================

CREATE TABLE IF NOT EXISTS ai_td_agent_session_event (
    id            BIGSERIAL PRIMARY KEY,
    session_id    VARCHAR(128) NOT NULL,
    turn_id       VARCHAR(64) NOT NULL,
    user_id       BIGINT,
    event_type    VARCHAR(64) NOT NULL,
    event_payload JSONB NOT NULL,
    is_deleted    SMALLINT NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_session_event_session
    ON ai_td_agent_session_event (session_id, created_at);
CREATE INDEX IF NOT EXISTS idx_agent_session_event_turn
    ON ai_td_agent_session_event (turn_id, created_at);

COMMENT ON TABLE ai_td_agent_session_event IS 'AI会话事件日志';
COMMENT ON COLUMN ai_td_agent_session_event.id IS '主键ID';
COMMENT ON COLUMN ai_td_agent_session_event.session_id IS '会话ID';
COMMENT ON COLUMN ai_td_agent_session_event.turn_id IS '单轮对话ID';
COMMENT ON COLUMN ai_td_agent_session_event.user_id IS '用户ID';
COMMENT ON COLUMN ai_td_agent_session_event.event_type IS '事件类型';
COMMENT ON COLUMN ai_td_agent_session_event.event_payload IS '事件负载(JSONB)';
COMMENT ON COLUMN ai_td_agent_session_event.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_agent_session_event.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_agent_session_event.updated_at IS '更新时间';
