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
COMMENT ON COLUMN ai_td_kb.scope IS '范围：public(企业公用)/personal(个人私有)';
COMMENT ON COLUMN ai_td_kb.owner_id IS '所属用户ID(个人库)';
COMMENT ON COLUMN ai_td_kb.icon IS '图标名(antd icon)';
COMMENT ON COLUMN ai_td_kb.is_seed IS '系统预置标记：1预置不可删/0用户自建';
COMMENT ON COLUMN ai_td_kb.is_deleted IS '逻辑删除：0未删/1已删';

-- RAG 文档表加字段
ALTER TABLE ai_td_rag_document
  ADD COLUMN IF NOT EXISTS kb_id BIGINT DEFAULT 1,
  ADD COLUMN IF NOT EXISTS owner_id INTEGER,
  ADD COLUMN IF NOT EXISTS file_name VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_rag_kb_id ON ai_td_rag_document(kb_id);
CREATE INDEX IF NOT EXISTS idx_rag_owner ON ai_td_rag_document(owner_id);
CREATE INDEX IF NOT EXISTS idx_rag_kb_embedding ON ai_td_rag_document USING hnsw (embedding vector_cosine_ops);
