-- =====================================================================
-- 页面关联接口映射升级脚本（悬浮球页面级接口定位）
-- 1. 建表 ai_td_page_api_rel：前端路由 → 注册中心接口路径 多对多映射
-- 2. 按业务菜单路由与接口前缀的高置信对应关系预填初始映射
--    （INSERT ... SELECT 自 ai_td_tool_registry 展开精确 path，幂等可重跑）
-- 管理入口：AI 工具管理页「页面接口映射」Tab；未覆盖页面由 admin 补配
-- =====================================================================

CREATE TABLE IF NOT EXISTS ai_td_page_api_rel (
    id          BIGSERIAL PRIMARY KEY,
    page_route  VARCHAR(200) NOT NULL,
    api_path    VARCHAR(512) NOT NULL,
    http_method VARCHAR(8)   NOT NULL DEFAULT '',
    is_deleted  SMALLINT     NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP    NOT NULL DEFAULT now()
);

-- 活跃映射唯一（部分唯一索引：仅约束未删除行；ON CONFLICT 必须显式携带同谓词）
CREATE UNIQUE INDEX IF NOT EXISTS uk_page_api_rel_live
    ON ai_td_page_api_rel (page_route, api_path, http_method) WHERE is_deleted = 0;
CREATE INDEX IF NOT EXISTS idx_page_api_rel_route ON ai_td_page_api_rel (page_route);

COMMENT ON TABLE  ai_td_page_api_rel IS '页面关联接口映射：前端路由 → 注册中心接口，会话准备阶段按页面直挂高优工具';
COMMENT ON COLUMN ai_td_page_api_rel.page_route  IS '前端路由路径（如 /music/dashi/infringement-monitor）';
COMMENT ON COLUMN ai_td_page_api_rel.api_path    IS '注册中心接口路径（ai_td_tool_registry.path）';
COMMENT ON COLUMN ai_td_page_api_rel.http_method IS 'HTTP 方法（GET/POST/...，同 path 多方法各一行）';

-- ---------------------------------------------------------------------
-- 预填：每页面一条 INSERT SELECT，按接口前缀自注册中心展开为精确映射
-- 模板说明：ON CONFLICT 谓词必须与部分唯一索引完全一致，保证幂等重跑
-- ---------------------------------------------------------------------

-- 抖音监控（查看）与监控管理：同前缀按 mgt 拆分
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/monitor/douyin-monitor', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/douyin/monitor/%'
  AND path NOT LIKE '%/mgt/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/monitor/douyin-monitor/manage', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/douyin/monitor/mgt/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 大石曲库：侵权监控（infringing）与监控管理（monitor）
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/music/dashi/infringement-monitor', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/music/dashi/infringing/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/music/dashi/infringement-manage', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/music/dashi/monitor/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 太合榜单：Dashboard 与明细
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/music/charts/taihe/dashboard', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/music/charts/taihe/dashboard/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/music/charts/taihe/detail', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/music/charts/taihe/detail/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 版权中心 KPI：主看板（排除明细两族）/CP 明细/业务线明细（含 TME 占比明细复用）
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/track/copyright-kpi/center-kpi', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/copyright-kpi/center-kpi/%'
  AND path NOT LIKE '%/detail/%' AND path NOT LIKE '%/biz-detail/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/track/copyright-kpi/center-kpi/detail', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/copyright-kpi/center-kpi/detail/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/track/copyright-kpi/center-kpi/biz-detail', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/copyright-kpi/center-kpi/biz-detail/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/track/copyright-kpi/center-kpi/tme-share-detail', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/copyright-kpi/center-kpi/biz-detail/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 歌曲市场 KPI：查看页仅 GET（查询/导出），管理页全量 + 公共字典
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/track-mkt-kpi/old', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/track-mkt-kpi/old/%' AND http_method = 'GET'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/track-mkt-kpi/new', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/track-mkt-kpi/new/%' AND http_method = 'GET'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/track-mkt-kpi/old/mgt', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND (
    path LIKE '/center-data/backend/track-mkt-kpi/old/%'
    OR path IN ('/center-data/backend/track-mkt-kpi/query-dept',
                '/center-data/backend/track-mkt-kpi/query-third-track-by-asset-id-and-plat-id'))
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/track-mkt-kpi/new/mgt', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND (
    path LIKE '/center-data/backend/track-mkt-kpi/new/%'
    OR path IN ('/center-data/backend/track-mkt-kpi/query-dept',
                '/center-data/backend/track-mkt-kpi/query-third-track-by-asset-id-and-plat-id'))
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 版权歌曲比对三平台 / 媒介白名单
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/netease-track-compare', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab-dmh-data/netease/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/tme-track-compare', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab-dmh-data/tme/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/qishui-track-compare', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab-dmh-data/qishui/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/whitelist', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/dmh-plat-track-white-list/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 秀动发行 KPI：核心歌曲管理与待管理
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/ssp-data/core-track-manage', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab/ssp-data/%'
  AND path NOT LIKE '%/to-manage/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/ssp-data/core-track-manage/to-manage', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab/ssp-data/to-manage/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 外部歌曲播放量预估 / 平台榜单明细
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/external-track-data', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab/external/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/market/music-chart/plat-chart', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/plat-chart/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- TME 雷达查询 / 艺人列表（艺人数据中心）/ 网易指数监控艺人
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/tme-radar', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/artist/tme-radar/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/artist-manager/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/netease/advisor-artist/list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/artist/netease/advisor-artist/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 网易推歌 / 专属查询
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/netease/advisor-songs', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/netease/crawler/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/netease/platform-search', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/netease/platform-search/search'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 汽水音乐：数据概览 / 数据中心
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/qishui/taihe', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/qishui-data/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/qishui/song-data', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/qishui/statistics/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 新歌上线检测 / 歌曲数据每日审核 / DMH 歌曲权限管理
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/new_track', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/dmh/new-track-monitor/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/track-data-daily-audit', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/track-data-daily-audit/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/access/manage', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/dmh-access/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 歌曲数据中心（DMH 歌曲数据）：主体接口 + 关注/取关，排除画像子族（画像归专属页面）
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/bi/trending', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/dmh-track-data/%'
  AND path NOT LIKE '%/track-portrait/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- TME 雷达太合占比 / 网易云太合播放数据：画像专属接口
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/tme/radar/taihe', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/dmh-track-data/track-portrait/tme-radar'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/wy/taihe', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/dmh-track-data/track-portrait/netease'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- TME 云图：热门歌曲 / 飙升歌曲
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/bi/bifa/chart', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path IN ('/center-data/backend/track-tools/bifa-chart/list',
                                      '/center-data/backend/dmh/bifa/market-promote-trend')
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/bi/bifa/market_promote_trend', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/dmh/bifa/market-promote-trend'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- TME 上架歌曲列表
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/tme_track_list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/track-tools/tme-catalog/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 演出列表（演出中心）与演出比较/演唱会聚合
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/show-center/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/activity_match', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path IN ('/center-data/backend/show-center/match-summary',
                                      '/center-data/backend/show-center/match-trend')
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/concert/showstart_artist', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/show-center/concert-%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/concert/region_list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/show-center/concert-region'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/concert/artist_list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/show-center/concert-%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 秀动运营：总览 / 演出销售数据
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-operation/overview', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND (
    path IN ('/center-data/backend/showstart-operation/summary-data',
             '/center-data/backend/showstart-operation/line-data')
    OR path LIKE '/center-data/backend/showstart-operation/annual/%')
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-operation/activity-sale-data', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-sale/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 秀动 BI：演出（列表+明细）/演出对比/艺人/用户筛选/埋点/搜索/主办方/场地
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/activity', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND (path LIKE '/center-data/backend/showstart-bi-activity/%')
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/activity_compare', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-bi-activity-detail/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/artist', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-bi-artist/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/user_filter', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-bi-audience/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/user_behavior', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-bi-behavior/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/search', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-bi-search/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/host_list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-bi-entity/host/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/show/showstart-bi/site_list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/showstart-bi-entity/site/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 舆情：监控关键词 / 组管理 / 内容
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/monitor/sentiment/keyword-list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/sentiment/keyword/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/monitor/sentiment/group-manage', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/sentiment/dept/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/monitor/sentiment/note_list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/sentiment/note/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- RBAC 五页 + 接口管理
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/rbac/user', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/user/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/rbac/menu', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/menu/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/rbac/operation', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/operation/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/rbac/group', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/group/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/rbac/role', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/role/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/rbac/api', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND (path LIKE '/center-data/backend/api/%'
    OR path IN ('/center-data/backend/api-metadata/list', '/center-data/backend/auth/query-api'))
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 访问统计 / 新闻资讯 / 我的任务
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/tongji', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/access-statistics/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/market/news', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/market/news/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/task-center', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/task-center/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 热点：全平台检索 / 抖音 / 微博 / 百度
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/hotspot/search', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path IN ('/center-data/backend/trend-hotspot/search/hot',
                                      '/center-data/backend/trend-hotspot/hotspot/list',
                                      '/center-data/backend/trend-hotspot/hotspot/detail',
                                      '/center-data/backend/trend-hotspot/hotspot/source-list')
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/trend/douyin', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/trend-hotspot/douyin/hotspot'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/trend/weibo', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/trend-hotspot/weibo/hot'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/trend/baidu', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/trend-hotspot/baidu/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 歌曲榜单公司分布 / 歌曲上榜查询 / QQ音乐歌单分析
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/chart/company', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/track-tools/company/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/chart/mapping', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/track-tools/chart-mapping/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/ana/playlist', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/track-tools/playlist/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 歌曲监控（推广）/ 抖音分发 / DMH 关系 / 排除规则 / 抖音热点关联歌曲
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/promote/track_list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/promote-tracks/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/douyin/distribution', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/lab/douyin/distribution/list'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/douyin/track-mapping', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab/douyin/track-mapping/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/douyin/exclusion-rules', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab/douyin/exclusion-rules/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/dmh-data/douyin-hot-music', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/lab/dmh/douyin-track-list/platform-relations'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 抖音榜单（SSP 五个榜单页）与歌曲排除规则
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/ssp/douyin/chart', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab/ssp/douyin/chart/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/lab/ssp/douyin/set_blacklist_rule', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/lab/ssp/douyin/blacklist/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 快链：新建 / 我的快链 / 我的分享
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/qr/new', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path IN ('/center-data/backend/qr/links', '/center-data/backend/qr/tags')
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/qr/manage', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/qr/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/qr/shared', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/qr/shared%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

-- 艺人数据工具：采集 / 网易艺人热度 / 厂牌 / 创新艺人粉丝 / Apple Music
INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/t/crawler', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/artist-tools/crawler/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/trend/netease', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/artist-tools/netease-heat/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/label/list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/artist-tools/labels/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/artist/ar/fans/list', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path LIKE '/center-data/backend/artist-tools/fans/%'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;

INSERT INTO ai_td_page_api_rel (page_route, api_path, http_method)
SELECT '/dmh/tools/applemusic', path, http_method FROM ai_td_tool_registry
WHERE status = 'enabled' AND path = '/center-data/backend/dmh/apple-music-tools/search'
ON CONFLICT (page_route, api_path, http_method) WHERE is_deleted = 0 DO NOTHING;
