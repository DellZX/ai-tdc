-- ============================================================================
-- AI-TDC Skill 压缩包上传功能升级脚本
-- 数据库: ai_tdc (PostgreSQL)
-- 说明: 新增 ai_td_skill_file 文件内容表,并为 ai_td_skill 表新增版本/大小/文件数字段
-- 创建日期: 2026-08-03
-- ============================================================================

-- 1. 扩展 ai_td_skill 表: 新增 version / size_bytes / file_count 字段
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS version VARCHAR(32) DEFAULT '1.0.0';
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS size_bytes BIGINT DEFAULT 0;
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS file_count INTEGER DEFAULT 0;
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS skill_type VARCHAR(32) DEFAULT 'MARKDOWN_ONLY';

COMMENT ON COLUMN ai_td_skill.version IS '语义化版本号,如 1.0.0';
COMMENT ON COLUMN ai_td_skill.size_bytes IS '解压后所有文件总大小(字节)';
COMMENT ON COLUMN ai_td_skill.file_count IS '包内文件数量';
COMMENT ON COLUMN ai_td_skill.skill_type IS 'Skill 类型: MARKDOWN_ONLY / WITH_SCRIPTS / WITH_ASSETS';

-- 2. 新建 ai_td_skill_file 文件内容表(解压后每个文件一行)
CREATE TABLE IF NOT EXISTS ai_td_skill_file (
    id              BIGSERIAL PRIMARY KEY,
    skill_id        BIGINT NOT NULL REFERENCES ai_td_skill(id) ON DELETE CASCADE,
    relative_path   VARCHAR(512) NOT NULL,
    file_name       VARCHAR(255) NOT NULL,
    file_ext        VARCHAR(16),
    content         BYTEA,
    content_text    TEXT,
    file_size       INTEGER NOT NULL DEFAULT 0,
    is_entry        SMALLINT NOT NULL DEFAULT 0,
    created_at      TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_skill_file_skill_id ON ai_td_skill_file (skill_id);
CREATE INDEX IF NOT EXISTS idx_skill_file_entry ON ai_td_skill_file (skill_id, is_entry);

COMMENT ON TABLE ai_td_skill_file IS 'Skill 文件内容表,存储 ZIP 解压后的每个文件';
COMMENT ON COLUMN ai_td_skill_file.skill_id IS '关联 ai_td_skill.id';
COMMENT ON COLUMN ai_td_skill_file.relative_path IS '相对路径,如 SKILL.md / scripts/parse.py';
COMMENT ON COLUMN ai_td_skill_file.file_name IS '文件名,不含路径';
COMMENT ON COLUMN ai_td_skill_file.file_ext IS '扩展名,如 md / py / js / json';
COMMENT ON COLUMN ai_td_skill_file.content IS '二进制内容(PostgreSQL bytea)';
COMMENT ON COLUMN ai_td_skill_file.content_text IS '文本类文件的纯文本(便于全文检索)';
COMMENT ON COLUMN ai_td_skill_file.file_size IS '文件大小(字节)';
COMMENT ON COLUMN ai_td_skill_file.is_entry IS '是否为 SKILL.md 入口文件: 1是 / 0否';
