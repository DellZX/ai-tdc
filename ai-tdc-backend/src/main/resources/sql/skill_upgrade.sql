-- Skill 扩展字段：system_prompt 和 owner_id
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS system_prompt TEXT;
ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS owner_id INTEGER;
