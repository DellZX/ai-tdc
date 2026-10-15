-- ============================================================================
-- AI-TDC 表级授权升级脚本（数据库四件套按用户可见范围过滤）
-- 数据库: ai_tdc (PostgreSQL)
-- 内容:
--   1. ai_td_table_meta 增加 whitelisted 列（全员基线白名单）
--   2. 新建 ai_td_table_grant 表授权表（部门/角色增量授权）
-- 可见性口径: 用户可见表 = whitelisted=true 基线 ∪ 授权给其所属部门链(向下)的表
--            ∪ 授权给其角色的表。由 TableMetaStore 在应用启动时自动建表，本脚本
--            供 DBA 手工初始化/核对使用。
-- 创建日期: 2026-10-15
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. ai_td_table_meta 增加 whitelisted 列（存量数据默认 true，行为不变）
-- ---------------------------------------------------------------------------
ALTER TABLE ai_td_table_meta ADD COLUMN IF NOT EXISTS whitelisted BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN ai_td_table_meta.whitelisted IS
    '全员基线白名单：true=所有用户可见；false=仅授权的部门/角色可见（见 ai_td_table_grant）';

-- ---------------------------------------------------------------------------
-- 2. 表授权表：把非基线表增量授权给部门（grant_type=group）或角色（grant_type=role）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_td_table_grant (
    id            BIGSERIAL PRIMARY KEY,
    database_name VARCHAR(100) NOT NULL,
    table_name    VARCHAR(200) NOT NULL,
    grant_type    VARCHAR(10)  NOT NULL,
    grant_id      INTEGER      NOT NULL,
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (database_name, table_name, grant_type, grant_id)
);

COMMENT ON TABLE  ai_td_table_grant IS
    '表级授权：把 ClickHouse 表增量授权给部门或角色（配合 ai_td_table_meta.whitelisted 使用）';
COMMENT ON COLUMN ai_td_table_grant.database_name IS '库名（如 view_data/center_data/showstart2）';
COMMENT ON COLUMN ai_td_table_grant.table_name    IS '表名（不含库前缀）';
COMMENT ON COLUMN ai_td_table_grant.grant_type    IS '授权维度：group=部门(backend_group) / role=角色(backend_role)';
COMMENT ON COLUMN ai_td_table_grant.grant_id      IS '授权对象 id：grant_type=group 时为部门 id，=role 时为角色 id';

-- 部门授权沿用知识库"领导可见下属"向下口径：领导部门的成员可见其下属部门被授权的表
-- 查询侧过滤条件由 TableMetaStore.visibleKeysCondition 动态生成，无需额外索引
CREATE INDEX IF NOT EXISTS idx_table_grant_table ON ai_td_table_grant (database_name, table_name);
