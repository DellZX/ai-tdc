-- ============================================================================
-- AI-TDC RAG 分块升级脚本
-- 给 ai_td_rag_document 补 heading / start_offset / end_offset 字段
-- 配合 MarkdownChunker 使用，记录每个 chunk 在原文中的位置和所属标题路径
-- 创建日期: 2026-08-17
-- ============================================================================

ALTER TABLE ai_td_rag_document
  ADD COLUMN IF NOT EXISTS heading VARCHAR(500) DEFAULT '',
  ADD COLUMN IF NOT EXISTS start_offset INTEGER DEFAULT 0,
  ADD COLUMN IF NOT EXISTS end_offset INTEGER DEFAULT 0;

COMMENT ON COLUMN ai_td_rag_document.heading IS '所属 Markdown 标题路径，如 "公司介绍 > 组织架构"，无标题时为空';
COMMENT ON COLUMN ai_td_rag_document.start_offset IS '该 chunk 在原文中的起始字符偏移';
COMMENT ON COLUMN ai_td_rag_document.end_offset IS '该 chunk 在原文中的结束字符偏移';

-- 文件名 + chunk_index 联合索引：用于按文件查看文档内容时按 chunk_index 排序
CREATE INDEX IF NOT EXISTS idx_rag_kb_file_chunk
  ON ai_td_rag_document(kb_id, file_name, chunk_index);
