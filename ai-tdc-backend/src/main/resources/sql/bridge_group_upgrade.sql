-- AI 建群记录表：人工桥接咨询群生命周期管理（7 天到期提醒 / 10 天自动解散）
-- 幂等可重跑
CREATE TABLE IF NOT EXISTS ai_td_bridge_group (
    id             BIGSERIAL PRIMARY KEY,
    session_id     VARCHAR(64)  NOT NULL,
    chat_id        VARCHAR(64)  NOT NULL,
    group_name     VARCHAR(255) NOT NULL,
    fab_action_key VARCHAR(64),
    status         SMALLINT     NOT NULL DEFAULT 0,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE ai_td_bridge_group IS 'AI 建群记录（human-bridge 咨询群生命周期：7 天提醒、10 天自动解散）';
COMMENT ON COLUMN ai_td_bridge_group.session_id IS '发起建群的会话 id';
COMMENT ON COLUMN ai_td_bridge_group.chat_id IS '飞书群 chat_id';
COMMENT ON COLUMN ai_td_bridge_group.group_name IS '群名称';
COMMENT ON COLUMN ai_td_bridge_group.fab_action_key IS '悬浮球功能点 key（find-product/find-dev）';
COMMENT ON COLUMN ai_td_bridge_group.status IS '状态: 0=存续 1=已发到期提醒 2=已解散';

-- 到期扫描条件基于 (status, created_at)：提醒扫描 status=0、解散扫描 status=1，数据量极小，单列索引足够
CREATE INDEX IF NOT EXISTS idx_bridge_group_status_created ON ai_td_bridge_group (status, created_at);
