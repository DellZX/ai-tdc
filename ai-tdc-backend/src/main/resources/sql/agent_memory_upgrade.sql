-- ============================================================================
-- AI-TDC 自省闭环 + 悬浮球页面上下文 升级脚本
-- 数据库: ai_tdc (PostgreSQL)
-- 内容:
--   1. ai_td_agent_memory 经验规则表（自省沉淀 → 审核 → 回流 system prompt）
--   2. ai_td_page_context 页面上下文字典表（悬浮球按路由注入页面说明）
--   3. ai_td_reflection_report 增加工具统计与问题卡片列
-- 创建日期: 2026-09-15
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. 经验规则表：每日自省产出的"经验规则"草稿，人工采纳后注入 system prompt
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_td_agent_memory (
    id                BIGSERIAL PRIMARY KEY,
    title             VARCHAR(200) NOT NULL,
    content           TEXT NOT NULL,
    trigger_desc      VARCHAR(500),
    status            VARCHAR(20) NOT NULL DEFAULT 'draft',
    source_report_id  BIGINT,
    created_at        TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE  ai_td_agent_memory IS 'Agent 经验规则：每日自省沉淀的问题处置规则，采纳后注入对话 system prompt';
COMMENT ON COLUMN ai_td_agent_memory.title            IS '规则标题（一句话概括）';
COMMENT ON COLUMN ai_td_agent_memory.content          IS '规则内容（遇到什么情况按什么方式处理）';
COMMENT ON COLUMN ai_td_agent_memory.trigger_desc     IS '触发条件：什么情况下直接按该规则执行';
COMMENT ON COLUMN ai_td_agent_memory.status           IS '状态：draft=自省草稿待审核 / active=已采纳生效 / archived=已废弃';
COMMENT ON COLUMN ai_td_agent_memory.source_report_id IS '来源自省报告 id（ai_td_reflection_report.id），手动创建为空';

CREATE INDEX IF NOT EXISTS idx_agent_memory_status ON ai_td_agent_memory (status, updated_at DESC);

-- ---------------------------------------------------------------------------
-- 2. 页面上下文字典表：悬浮球携带当前路由，后端查表注入页面说明
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_td_page_context (
    id          BIGSERIAL PRIMARY KEY,
    page_route  VARCHAR(200) NOT NULL UNIQUE,
    page_name   VARCHAR(100) NOT NULL,
    page_desc   TEXT NOT NULL,
    data_hint   TEXT,
    is_deleted  SMALLINT NOT NULL DEFAULT 0,
    created_at  TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMP NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE  ai_td_page_context IS '页面上下文字典：路由 → 页面说明与数据口径提示，供悬浮球按当前页面精准作答';
COMMENT ON COLUMN ai_td_page_context.page_route  IS '前端路由路径（如 /track/copyright-kpi/center-kpi）';
COMMENT ON COLUMN ai_td_page_context.page_name   IS '页面名称';
COMMENT ON COLUMN ai_td_page_context.page_desc   IS '页面功能说明（注入 system prompt 的主体）';
COMMENT ON COLUMN ai_td_page_context.data_hint   IS '数据口径提示：该页面数据来源表/平台/指标口径等';

CREATE INDEX IF NOT EXISTS idx_page_context_route ON ai_td_page_context (page_route);

-- 种子数据：核心业务页面（路由以 config/routes.ts 为准，INSERT 幂等）
INSERT INTO ai_td_page_context (page_route, page_name, page_desc, data_hint) VALUES
    ('/ai/tdc/chat', 'AI 对话页', 'AI-TDC 智能助手对话页面，用户在此与 AI 进行数据问答与分析。', NULL),
    ('/track/copyright-kpi/center-kpi', '版权 KPI 中心看板', '版权结算 KPI 总览页面，展示各版权方/歌曲的结算金额、KPI 指标趋势与完成度。', '数据来自版权结算相关接口，注意区分结算月份口径'),
    ('/track/copyright-kpi/center-kpi/detail', '版权 KPI 详情页', '版权 KPI 下钻详情页，展示单首歌曲/版权方的结算明细。', '入参为 asset_id 或版权方维度'),
    ('/lab/dmh-data/track-mkt-kpi/new', '歌曲市场 KPI（新版）', '歌曲营销 KPI 查询页面：按平台查询歌曲播放量、日榜、变化率等指标。', '查询流程：先按 plat_id+track_name 查歌曲列表拿 asset_id，再查详情；平台 ID：TME=86/网易云=112/汽水=508'),
    ('/lab/dmh-data/track-mkt-kpi/new/mgt', '歌曲市场 KPI 管理', '歌曲营销 KPI 数据管理页面，维护歌曲 KPI 数据。', NULL),
    ('/lab/dmh-data/track-mkt-kpi/old', '歌曲市场 KPI（旧版）', '旧版歌曲营销 KPI 查询页面，功能同新版但口径较老。', NULL),
    ('/lab/monitor/douyin-monitor', '抖音监控', '抖音热点视频/歌曲监控看板，展示监控视频的播放、点赞等趋势数据。', '监控视频维度，含趋势与明细下钻'),
    ('/lab/monitor/douyin-monitor/manage', '抖音监控管理', '抖音监控配置管理页面，添加/编辑监控视频与监控配置。', NULL),
    ('/lab/dmh-data/netease-track-compare', '网易云歌曲对比', '网易云音乐平台歌曲数据对比页面。', '平台 ID：网易云=112'),
    ('/lab/dmh-data/tme-track-compare', 'TME 歌曲对比', '腾讯音乐（TME）平台歌曲数据对比页面。', '平台 ID：TME=86'),
    ('/market/music-chart/plat-chart', '平台榜单', '各音乐平台榜单页面，展示多平台榜单与上榜歌曲。', '榜单维度，注意榜单类型与统计日期'),
    ('/show/showstart-operation/overview', '演出运营总览', '秀动演出运营数据总览：场次、想看人数、销售概况。', '演出活动维度'),
    ('/show/showstart-operation/activity-sale-data', '演出销售数据', '秀动演出活动销售数据明细页面。', '活动维度销售明细'),
    ('/lab/external-track-data', '外部歌曲数据', '外部渠道歌曲数据页面。', NULL),
    ('/artist/list', '艺人列表', '艺人数据列表页面，展示艺人与平台明细下钻。', '艺人维度，平台明细在 /artist/plat_detail/:artistId'),
    ('/rbac/user', '用户权限管理', '后台用户账号管理页面。', NULL),
    ('/tongji', '统计报表', '统计报表页面。', NULL)
ON CONFLICT (page_route) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 3. 自省报告表增加工具统计与问题卡片列
-- ---------------------------------------------------------------------------
ALTER TABLE ai_td_reflection_report ADD COLUMN IF NOT EXISTS tool_stats_json  TEXT;
ALTER TABLE ai_td_reflection_report ADD COLUMN IF NOT EXISTS problem_cards_json TEXT;

COMMENT ON COLUMN ai_td_reflection_report.tool_stats_json    IS '昨日工具调用统计 JSON 数组：[{"tool","calls","failed","failure_rate","avg_ms"}]';
COMMENT ON COLUMN ai_td_reflection_report.problem_cards_json IS '问题卡片 JSON 数组：[{"title","symptom","root_cause","action","destination"}]';
