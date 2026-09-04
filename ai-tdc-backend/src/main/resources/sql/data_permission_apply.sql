-- ============================================================================
-- 数据表权限申请（用户申请查看只读原表；用户自建表在 ws_<userId> schema 内）
-- 数据库: ai_tdc (PostgreSQL)
-- 表: ai_td_data_permission_apply
-- 创建者: ai-tdc
-- 创建日期: 2026-09-03
-- ============================================================================

CREATE TABLE IF NOT EXISTS ai_td_data_permission_apply (
    id          BIGSERIAL PRIMARY KEY,
    user_id     INTEGER NOT NULL,
    table_name  VARCHAR(128) NOT NULL,
    purpose     VARCHAR(500),
    status      SMALLINT NOT NULL DEFAULT 0,
    replied_at  TIMESTAMP,
    created_at  TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMP NOT NULL DEFAULT NOW()
);

-- 同一用户对同一张表只保留一条有效申请
CREATE UNIQUE INDEX IF NOT EXISTS uk_data_perm_apply_user_table
    ON ai_td_data_permission_apply (user_id, table_name);

COMMENT ON TABLE ai_td_data_permission_apply IS '数据表只读权限申请记录表';
COMMENT ON COLUMN ai_td_data_permission_apply.id IS '主键ID';
COMMENT ON COLUMN ai_td_data_permission_apply.user_id IS '申请用户ID';
COMMENT ON COLUMN ai_td_data_permission_apply.table_name IS '目标原表名';
COMMENT ON COLUMN ai_td_data_permission_apply.purpose IS '申请用途说明';
COMMENT ON COLUMN ai_td_data_permission_apply.status IS '申请状态：0待审批/1已授权/2已拒绝';
COMMENT ON COLUMN ai_td_data_permission_apply.replied_at IS '审批时间';
COMMENT ON COLUMN ai_td_data_permission_apply.created_at IS '申请时间';
COMMENT ON COLUMN ai_td_data_permission_apply.updated_at IS '更新时间';