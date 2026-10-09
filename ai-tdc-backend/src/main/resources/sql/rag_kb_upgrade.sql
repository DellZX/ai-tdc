-- ============================================================================
-- AI-TDC RAG 知识库升级脚本（多知识库支持）
-- 数据库: ai_tdc (PostgreSQL + pgvector)
-- 创建者: ai-tdc
-- 创建日期: 2026-07-19
-- ============================================================================

-- 知识库元数据表
CREATE TABLE IF NOT EXISTS ai_td_kb (
    id           BIGSERIAL PRIMARY KEY,
    name         VARCHAR(100) NOT NULL,
    description  TEXT,
    scope        VARCHAR(20) NOT NULL DEFAULT 'personal',
    owner_id     INTEGER,
    icon         VARCHAR(50) DEFAULT 'DatabaseOutlined',
    is_seed      SMALLINT NOT NULL DEFAULT 0,
    is_deleted   SMALLINT NOT NULL DEFAULT 0,
    created_at   TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_kb_scope ON ai_td_kb(scope, is_deleted);
CREATE INDEX IF NOT EXISTS idx_kb_owner ON ai_td_kb(owner_id, is_deleted);

COMMENT ON TABLE ai_td_kb IS 'RAG知识库元数据表';
COMMENT ON COLUMN ai_td_kb.id IS '主键ID';
COMMENT ON COLUMN ai_td_kb.name IS '知识库名称';
COMMENT ON COLUMN ai_td_kb.description IS '知识库描述';
COMMENT ON COLUMN ai_td_kb.scope IS '范围：public(企业公用)/department(部门可见,挂载dept_group_id)/personal(个人私有)';
COMMENT ON COLUMN ai_td_kb.owner_id IS '所属用户ID(个人库)';
COMMENT ON COLUMN ai_td_kb.icon IS '图标名(antd icon)';
COMMENT ON COLUMN ai_td_kb.is_seed IS '系统预置标记：1预置不可删/0用户自建';
COMMENT ON COLUMN ai_td_kb.is_deleted IS '逻辑删除：0未删/1已删';

-- ============================================================================
-- 三类知识库升级（企业/部门/个人）：ai_td_kb 加列（幂等，可重复执行）
--   dept_group_id : 部门知识库挂载的 backend_group 节点 id（部门可见性判定依据）
--   kb_type       : normal(常规)/example(示例库，不参与智能对话检索)
--   与代码内 ensureKbSchemaColumns() 惰性补列等价，此脚本供发版时手工执行
-- ============================================================================
ALTER TABLE ai_td_kb
  ADD COLUMN IF NOT EXISTS dept_group_id BIGINT DEFAULT NULL,
  ADD COLUMN IF NOT EXISTS kb_type VARCHAR(20) NOT NULL DEFAULT 'normal';

CREATE INDEX IF NOT EXISTS idx_kb_dept ON ai_td_kb(dept_group_id, is_deleted);

COMMENT ON COLUMN ai_td_kb.dept_group_id IS '部门知识库挂载的部门节点id(backend_group.id,部门库可见性=挂载节点+其子部门)';
COMMENT ON COLUMN ai_td_kb.kb_type IS '库类型：normal(常规)/example(示例库,只做上传格式参考,不参与检索)';

-- 存量示例库自愈：历史"知识库示例"为 is_seed 公开库,补标 kb_type=example 使检索剔除口径生效
UPDATE ai_td_kb
SET kb_type = 'example', updated_at = NOW()
WHERE is_seed = 1
  AND name LIKE '%示例%'
  AND kb_type <> 'example';

-- RAG 文档表加字段
ALTER TABLE ai_td_rag_document
  ADD COLUMN IF NOT EXISTS kb_id BIGINT DEFAULT 1,
  ADD COLUMN IF NOT EXISTS owner_id INTEGER,
  ADD COLUMN IF NOT EXISTS file_name VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_rag_kb_id ON ai_td_rag_document(kb_id);
CREATE INDEX IF NOT EXISTS idx_rag_owner ON ai_td_rag_document(owner_id);
CREATE INDEX IF NOT EXISTS idx_rag_kb_embedding ON ai_td_rag_document USING hnsw (embedding vector_cosine_ops);
