-- ============================================================================
-- AI-TDC 问题3：每日自省 + Skill 状态流转 升级脚本
-- 数据库: ai_tdc (PostgreSQL)
-- 内容:
--   1. ai_td_skill 增加 status (draft/published/rejected) 与 use_count 列
--   2. 新建 ai_td_reflection_report 每日自省报告表
-- 创建日期: 2026-09-08
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. ai_td_skill 增加状态与使用统计列（存量数据默认 published，行为不变）
-- ---------------------------------------------------------------------------
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS status VARCHAR(20) NOT NULL DEFAULT 'published';
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS use_count INTEGER NOT NULL DEFAULT 0;

COMMENT ON COLUMN ai_td_skill.status IS '状态：draft=AI自省草稿待审核 / published=已发布 / rejected=已驳回';
COMMENT ON COLUMN ai_td_skill.use_count IS '被 @技能 调用的次数（使用统计回流）';

CREATE INDEX IF NOT EXISTS idx_skill_status ON ai_td_skill (status, is_deleted, created_at DESC);

-- ---------------------------------------------------------------------------
-- 2. 每日自省报告表
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_td_reflection_report (
    id                 BIGSERIAL PRIMARY KEY,
    report_date        DATE NOT NULL UNIQUE,
    active_users       INTEGER NOT NULL DEFAULT 0,
    question_count     INTEGER NOT NULL DEFAULT 0,
    faq_json           TEXT,
    skill_drafts_json  TEXT,
    tool_suggestions_json TEXT,
    feishu_sent        SMALLINT NOT NULL DEFAULT 0,
    created_at         TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE  ai_td_reflection_report IS '每日自省报告：汇总全站问答，提炼 FAQ 与 Skill 草稿';
COMMENT ON COLUMN ai_td_reflection_report.report_date IS '报告归属日期（统计的是前一天的数据）';
COMMENT ON COLUMN ai_td_reflection_report.active_users IS '活跃用户数';
COMMENT ON COLUMN ai_td_reflection_report.question_count IS '用户提问总数（role=user 消息数）';
COMMENT ON COLUMN ai_td_reflection_report.faq_json IS '高频问题 JSON 数组：[{"question","count","summary"}]';
COMMENT ON COLUMN ai_td_reflection_report.skill_drafts_json IS '本次生成的 Skill 草稿 JSON 数组：[{"skill_id","name","reason"}]';
COMMENT ON COLUMN ai_td_reflection_report.tool_suggestions_json IS '工具描述优化建议 JSON 数组：[{"tool","issue","suggestion"}]';
COMMENT ON COLUMN ai_td_reflection_report.feishu_sent IS '飞书报告是否已推送：0未推送/1已推送';
