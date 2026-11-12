-- ============================================================================
-- 对话首页建议词（运营位指定 + 定时 AI 生成）
-- 说明：
--   1) ai_td_suggestion：建议词统一池，source 区分来源（ops=管理端指定 / ai=定时生成）；
--      管理端可增删改（写入一律为 ops），定时任务每晚 LLM 批量生成一批写入（source=ai）；
--      capability_ref 记录建议词绑定的真实能力（API pattern 或工具名），防止引导幻觉
--   2) 查询侧按曝光/点击去重（Redis），池子耗尽时放开曝光限制只排已点击
-- ============================================================================

CREATE TABLE IF NOT EXISTS ai_td_suggestion (
    id             BIGSERIAL PRIMARY KEY,
    content        VARCHAR(200) NOT NULL,
    capability_ref VARCHAR(300),
    source         VARCHAR(8) NOT NULL DEFAULT 'ops',
    user_id        BIGINT DEFAULT NULL,
    is_pinned      SMALLINT NOT NULL DEFAULT 0,
    pinned_until   TIMESTAMP,
    enabled        SMALLINT NOT NULL DEFAULT 1,
    sort_order     INT NOT NULL DEFAULT 0,
    is_deleted     SMALLINT NOT NULL DEFAULT 0,
    created_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 已建表的存量库补列（幂等）：source 区分运营位指定与定时 AI 生成
ALTER TABLE ai_td_suggestion ADD COLUMN IF NOT EXISTS source VARCHAR(8) NOT NULL DEFAULT 'ops';

-- 已建表的存量库补列（幂等）：个性化建议词归属列
-- user_id = NULL 表示全局词（过渡期所有用户可见，平滑兼容存量数据）；> 0 表示该用户专属池
ALTER TABLE ai_td_suggestion ADD COLUMN IF NOT EXISTS user_id BIGINT DEFAULT NULL;

-- 未删除行 content 唯一（逻辑删除后可重建同名建议词）
CREATE UNIQUE INDEX IF NOT EXISTS uk_suggestion_content
    ON ai_td_suggestion (content) WHERE is_deleted = 0;
-- 列表查询：enabled 过滤 + 置顶/排序
CREATE INDEX IF NOT EXISTS idx_suggestion_list
    ON ai_td_suggestion (enabled, sort_order);
-- 用户专属池查询/滚动淘汰：按归属用户过滤未删除行
CREATE INDEX IF NOT EXISTS idx_suggestion_user
    ON ai_td_suggestion (user_id) WHERE is_deleted = 0;

COMMENT ON TABLE ai_td_suggestion IS '对话首页建议词（运营位指定 + 定时AI生成统一池）';
COMMENT ON COLUMN ai_td_suggestion.id IS '主键ID';
COMMENT ON COLUMN ai_td_suggestion.content IS '建议词文本（用户口吻一句话）';
COMMENT ON COLUMN ai_td_suggestion.capability_ref IS '绑定的真实能力（API pattern 或工具名），可空';
COMMENT ON COLUMN ai_td_suggestion.source IS '来源：ops=管理端指定 / ai=定时任务生成';
COMMENT ON COLUMN ai_td_suggestion.user_id IS '归属用户：NULL=全局词（过渡期所有用户可见），>0=该用户专属池';
COMMENT ON COLUMN ai_td_suggestion.is_pinned IS '置顶：1置顶/0普通';
COMMENT ON COLUMN ai_td_suggestion.pinned_until IS '置顶到期时间，NULL=永久置顶（手动关闭前一直置顶）';
COMMENT ON COLUMN ai_td_suggestion.enabled IS '启用：1启用/0停用';
COMMENT ON COLUMN ai_td_suggestion.sort_order IS '排序，小的靠前';
COMMENT ON COLUMN ai_td_suggestion.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_suggestion.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_suggestion.updated_at IS '更新时间';

-- 初始内置建议词（与前端静态兜底 WELCOME_SUGGESTIONS 同源，逐条绑定真实接口）
INSERT INTO ai_td_suggestion (content, capability_ref, is_pinned, enabled, sort_order)
VALUES
    ('帮我查一下许嵩在抖音的视频传播统计', '/center-data/backend/douyin/monitor/statistics', 1, 1, 1),
    ('看看最近抖音上哪些歌曲飙升最快', '/center-data/backend/dmh-track-data/soaring-songs', 0, 1, 2),
    ('查一下今天微博热搜有什么', '/center-data/backend/trend-hotspot/weibo/hot', 0, 1, 3),
    ('看看太合榜单本周的热歌排行', '/center-data/backend/music/charts/taihe/detail/list', 0, 1, 4)
ON CONFLICT (content) WHERE is_deleted = 0 DO NOTHING;
