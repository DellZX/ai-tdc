-- ============================================================
-- 自省分层沉淀 + 技能市场同步 升级脚本（PostgreSQL，幂等可重复执行）
-- 1) ai_td_skill 增加来源/来源地址/市场热度/质量评分列
-- 2) ai_td_agent_memory 增加素材列（经验规则的对话证据片段，周度升级 Skill 时复用）
-- 说明: 应用侧 SkillService/AgentMemoryService 已有 ADD COLUMN IF NOT EXISTS
--       惰性自愈, 本脚本用于显式初始化与列注释维护。
-- ============================================================

-- 技能来源: self=内部生成(自省/用户上传) / market=外部市场同步
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS source VARCHAR(20) NOT NULL DEFAULT 'self';
COMMENT ON COLUMN ai_td_skill.source IS '技能来源: self=内部生成 / market=外部市场同步';

-- 上游来源地址(市场技能的 GitHub 目录地址, 用于回溯与周度去重更新)
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS source_url VARCHAR(500);
COMMENT ON COLUMN ai_td_skill.source_url IS '上游来源地址(市场技能为 GitHub 目录, 内部技能为空)';

-- 市场热度(源仓库 star 数, 仅市场技能使用, 广场排序参考; 内部技能为 0)
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS market_installs INTEGER DEFAULT 0;
COMMENT ON COLUMN ai_td_skill.market_installs IS '市场热度(源仓库 star 数, 仅市场技能使用)';

-- LLM 质量评审总分(0-20, 自省草稿与升级草稿的 Judge 评分, 辅助人工审核)
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS review_score INTEGER;
COMMENT ON COLUMN ai_td_skill.review_score IS 'LLM 质量评审总分(0-20, 辅助草稿人工审核)';

-- 经验规则的素材(JSON 数组, 存自省时引用的对话证据片段, 供周度聚合升级为 Skill 时使用)
ALTER TABLE ai_td_agent_memory ADD COLUMN IF NOT EXISTS materials TEXT;
COMMENT ON COLUMN ai_td_agent_memory.materials IS '对话证据素材(JSON 数组, 周度升级 Skill 的原料)';
