-- ============================================================
-- 用户画像表（问题2：用户偏好沉淀 + 系统提示词注入）
-- 每条事实一行，fact_type 区分稳定偏好(stable)与动态关注(dynamic)
-- 执行库：ai_tdc（PostgreSQL）
-- ============================================================

CREATE TABLE IF NOT EXISTS ai_td_user_profile (
    id          BIGSERIAL PRIMARY KEY,
    user_id     INTEGER      NOT NULL,
    fact_type   VARCHAR(20)  NOT NULL DEFAULT 'dynamic',
    fact_key    VARCHAR(100) NOT NULL,
    fact_value  TEXT         NOT NULL,
    source      VARCHAR(20)  NOT NULL DEFAULT 'llm',
    use_count   INTEGER      NOT NULL DEFAULT 0,
    is_deleted  SMALLINT     NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMP    NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE  ai_td_user_profile IS '用户画像事实表：稳定偏好与动态关注点';
COMMENT ON COLUMN ai_td_user_profile.fact_type IS '事实类型：stable=长期偏好 / dynamic=近期关注';
COMMENT ON COLUMN ai_td_user_profile.fact_key   IS '事实键名（简短中文，如 常用平台/关注艺人/输出偏好）';
COMMENT ON COLUMN ai_td_user_profile.fact_value IS '事实内容（一句话）';
COMMENT ON COLUMN ai_td_user_profile.source     IS '来源：user_tool=对话中记忆 / llm=每日提炼 / manual=管理页手动';
COMMENT ON COLUMN ai_td_user_profile.use_count  IS '被注入系统提示词的次数（动态画像排序依据）';

-- 同一用户同一键仅保留一条有效记录
CREATE UNIQUE INDEX IF NOT EXISTS uk_user_profile_user_key
    ON ai_td_user_profile (user_id, fact_key) WHERE is_deleted = 0;

-- 按用户查全部画像（注入提示词 / 管理页列表）
CREATE INDEX IF NOT EXISTS idx_user_profile_user_type
    ON ai_td_user_profile (user_id, fact_type) WHERE is_deleted = 0;
