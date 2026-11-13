-- =====================================================================
-- 升级脚本：ai_td_chat_attachment 增加 source 来源列
-- 背景：2026-10-30 对话支持用户上传附件，与 AI 生成文档共用一张表，
--       以 source 区分来源（user_upload=用户上传 / ai_generated=AI 生成）
-- =====================================================================

ALTER TABLE ai_td_chat_attachment
    ADD COLUMN IF NOT EXISTS source VARCHAR(20) NOT NULL DEFAULT 'ai_generated';

COMMENT ON COLUMN ai_td_chat_attachment.source IS '来源:user_upload=用户上传/ai_generated=AI生成文档';

-- 用户上传附件按用户维度查询（会话附件面板/上下文注入）
CREATE INDEX IF NOT EXISTS idx_attachment_source ON ai_td_chat_attachment (user_id, source, is_deleted);
