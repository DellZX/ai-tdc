-- ============================================================================
-- AI-TDC 对话附件表升级脚本（P0/P1：AI 生成 Word/Excel/PDF 文档）
-- 数据库: ai_tdc (PostgreSQL)
-- 说明: AI 对话中调用文档生成工具（createWordReport/createExcelSheet/
--       createPdfDocument）产出的文件落盘后，元数据记录于此表，
--       下载时按 user_id 校验归属（防水平越权）。
-- 创建者: ai-tdc
-- 创建日期: 2026-09-08
-- ============================================================================

CREATE TABLE IF NOT EXISTS ai_td_chat_attachment (
    id          BIGSERIAL PRIMARY KEY,
    session_id  VARCHAR(128),
    turn_id     VARCHAR(64),
    user_id     BIGINT,
    file_name   VARCHAR(256) NOT NULL,
    file_type   VARCHAR(20) NOT NULL,
    file_path   VARCHAR(512) NOT NULL,
    file_size   BIGINT,
    status      VARCHAR(20) NOT NULL DEFAULT 'success',
    is_deleted  SMALLINT NOT NULL DEFAULT 0,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 按用户查附件列表 + 按会话归并
CREATE INDEX IF NOT EXISTS idx_attachment_user ON ai_td_chat_attachment (user_id, is_deleted, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_attachment_session ON ai_td_chat_attachment (session_id, is_deleted);

COMMENT ON TABLE ai_td_chat_attachment IS 'AI对话生成文档附件表';
COMMENT ON COLUMN ai_td_chat_attachment.id IS '主键ID';
COMMENT ON COLUMN ai_td_chat_attachment.session_id IS '会话ID(工具线程无法获取时可空)';
COMMENT ON COLUMN ai_td_chat_attachment.turn_id IS '单轮对话ID(工具线程无法获取时可空)';
COMMENT ON COLUMN ai_td_chat_attachment.user_id IS '归属用户ID(下载鉴权依据)';
COMMENT ON COLUMN ai_td_chat_attachment.file_name IS '文件名(展示用,已清洗非法字符)';
COMMENT ON COLUMN ai_td_chat_attachment.file_type IS '文件类型:docx/xlsx/pdf';
COMMENT ON COLUMN ai_td_chat_attachment.file_path IS '磁盘存储相对路径(相对存储根目录)';
COMMENT ON COLUMN ai_td_chat_attachment.file_size IS '文件大小(字节)';
COMMENT ON COLUMN ai_td_chat_attachment.status IS '状态:success/failed';
COMMENT ON COLUMN ai_td_chat_attachment.is_deleted IS '逻辑删除:0未删除/1已删除';
COMMENT ON COLUMN ai_td_chat_attachment.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_chat_attachment.updated_at IS '更新时间';
