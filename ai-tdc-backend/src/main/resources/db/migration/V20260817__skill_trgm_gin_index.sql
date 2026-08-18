-- ============================================================================
-- 为 ai_td_skill 的 name/description/tags 三个字段建 GIN trigram 索引
-- 配合 SkillMapper.searchPublic 的 ILIKE 全模糊搜索,使 ILIKE 走索引
-- 解决 database-rules.md 第 5 节"禁止左模糊/全模糊搜索,走搜索引擎"违规
-- 方案选型:PostgreSQL pg_trgm 扩展 + GIN 索引,无需额外建表/引入搜索引擎
-- 创建者: ai-tdc
-- 创建日期: 2026-08-17
-- ============================================================================

-- 启用 pg_trgm 扩展(支持 trigram 索引,加速 ILIKE 全模糊搜索)
-- IF NOT EXISTS 保证幂等,可重复执行
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- 在 name/description/tags 三个字段上建 GIN trigram 索引
-- gin_trgm_ops: pg_trgm 提供的操作符类,支持 ILIKE/LIKE 通配符匹配
-- 索引命名遵循 database-rules.md 第 3 节: idx_表名_字段名
CREATE INDEX IF NOT EXISTS idx_skill_name_trgm        ON ai_td_skill USING gin (name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_skill_description_trgm ON ai_td_skill USING gin (description gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_skill_tags_trgm        ON ai_td_skill USING gin (tags gin_trgm_ops);
