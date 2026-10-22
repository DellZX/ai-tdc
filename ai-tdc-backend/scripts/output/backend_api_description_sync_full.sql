-- =====================================================================
-- backend_api.description 全量同步脚本(线上 center_data 库执行)
-- 基线: 测试库 2026-10-22 快照(backend_api_current_full.csv,759 行,
--       空描述 0),本文件取其中 center-data 部分 673 行;
--       /ai-tdc/ 的接口由 ai-tdc-api-registration.sql 注册,不在此重复
-- 定位: WHERE pattern + http_method_id(唯一键,与 id 无关,幂等)
-- 模式: 直接覆盖为测试库描述(测试库描述已经人工+LLM 补齐,
--       线上从未补过;线上匹配不到的行空跑,无副作用)
-- 顺序: 必须在 pattern_fix.sql(30 行)与 pattern_fix_v2.sql(5 行)之后执行,
--       否则线上仍为 * 写法的行匹配不到
-- =====================================================================

-- ---------- 执行前基线 ----------
-- SELECT COUNT(*) AS total, SUM(description IS NULL OR description = '') AS empty_desc
-- FROM backend_api;

-- ---- /center-activity/activity-merge/search-by-page ----
UPDATE backend_api SET description = '获取演出中心合并演出列表', updated_at = NOW() WHERE pattern = '/center-activity/activity-merge/search-by-page' AND http_method_id = 1;
-- ---- /center-activity/activity-merge/{id} ----
UPDATE backend_api SET description = '获取演出中心合并演出详情', updated_at = NOW() WHERE pattern = '/center-activity/activity-merge/{id}' AND http_method_id = 1;
-- ---- /center-activity/activity-status-merge/query-all ----
UPDATE backend_api SET description = '获取演出中心演出状态列表', updated_at = NOW() WHERE pattern = '/center-activity/activity-status-merge/query-all' AND http_method_id = 1;
-- ---- /center-activity/activity-type-merge/query-all ----
UPDATE backend_api SET description = '获取演出中心演出类型列表', updated_at = NOW() WHERE pattern = '/center-activity/activity-type-merge/query-all' AND http_method_id = 1;
-- ---- /center-activity/activity-want-num/query ----
UPDATE backend_api SET description = '获取演出中心演出想看数', updated_at = NOW() WHERE pattern = '/center-activity/activity-want-num/query' AND http_method_id = 1;
-- ---- /center-activity/activity/get-by-third ----
UPDATE backend_api SET description = '获取演出中心三方演出详情', updated_at = NOW() WHERE pattern = '/center-activity/activity/get-by-third' AND http_method_id = 1;
-- ---- /center-activity/match/stat-query ----
UPDATE backend_api SET description = '获取演出中心演出合并统计', updated_at = NOW() WHERE pattern = '/center-activity/match/stat-query' AND http_method_id = 1;
-- ---- /center-activity/province/query-all ----
UPDATE backend_api SET description = '获取演出中心省列表', updated_at = NOW() WHERE pattern = '/center-activity/province/query-all' AND http_method_id = 1;
-- ---- /center-activity/site/search-by-page ----
UPDATE backend_api SET description = '获取演出中心场地', updated_at = NOW() WHERE pattern = '/center-activity/site/search-by-page' AND http_method_id = 1;
-- ---- /center-data/backend/access-statistics ----
UPDATE backend_api SET description = '访问统计接口', updated_at = NOW() WHERE pattern = '/center-data/backend/access-statistics/apis' AND http_method_id = 1;
UPDATE backend_api SET description = '访问统计汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/access-statistics/overview' AND http_method_id = 1;
UPDATE backend_api SET description = '访问统计页面', updated_at = NOW() WHERE pattern = '/center-data/backend/access-statistics/pages' AND http_method_id = 1;
UPDATE backend_api SET description = '访问统计用户', updated_at = NOW() WHERE pattern = '/center-data/backend/access-statistics/users' AND http_method_id = 1;
-- ---- /center-data/backend/ai-agents ----
UPDATE backend_api SET description = '查询数据分析师智能体列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/agents' AND http_method_id = 1;
UPDATE backend_api SET description = '查询数据分析师会话列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations' AND http_method_id = 1;
UPDATE backend_api SET description = '新建数据分析师会话', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations' AND http_method_id = 3;
UPDATE backend_api SET description = '删除数据分析师会话', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/{id}' AND http_method_id = 6;
UPDATE backend_api SET description = '查询数据分析师会话的消息列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/{id}/messages' AND http_method_id = 1;
UPDATE backend_api SET description = '保存数据分析师会话的消息', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/{id}/messages' AND http_method_id = 3;
UPDATE backend_api SET description = '数据分析师原生页面', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/query/sse' AND http_method_id = 3;
-- ---- /center-data/backend/ai-mcp-access ----
UPDATE backend_api SET description = '查询 MCP 管理后台概览指标', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/admin/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '管理员撤销用户 MCP Token', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/admin/token/revoke' AND http_method_id = 3;
UPDATE backend_api SET description = '查询 MCP 工具使用统计', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/admin/usage' AND http_method_id = 1;
UPDATE backend_api SET description = '查询 MCP Token 用户列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/admin/users' AND http_method_id = 1;
UPDATE backend_api SET description = '查询 MCP 用户详情', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/admin/users/detail' AND http_method_id = 1;
UPDATE backend_api SET description = 'ai mcp接入', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/history' AND http_method_id = 1;
UPDATE backend_api SET description = 'ai mcp接入', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/history/detail' AND http_method_id = 1;
UPDATE backend_api SET description = 'ai mcp接入', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/token/apply' AND http_method_id = 3;
UPDATE backend_api SET description = 'ai mcp接入', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/token/regenerate' AND http_method_id = 3;
UPDATE backend_api SET description = 'ai mcp接入', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/token/revoke' AND http_method_id = 3;
UPDATE backend_api SET description = 'ai mcp接入token', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-mcp-access/tokens' AND http_method_id = 1;
-- ---- /center-data/backend/api-metadata ----
UPDATE backend_api SET description = '查询后端接口反射元数据（路径/HTTP方法/参数名/类型/必填/默认值）', updated_at = NOW() WHERE pattern = '/center-data/backend/api-metadata/list' AND http_method_id = 1;
-- ---- /center-data/backend/api ----
UPDATE backend_api SET description = '新增接口记录（URL路径、HTTP方法、描述）', updated_at = NOW() WHERE pattern = '/center-data/backend/api/add' AND http_method_id = 3;
UPDATE backend_api SET description = '为指定接口分配操作权限（全量覆盖式授权）', updated_at = NOW() WHERE pattern = '/center-data/backend/api/auth' AND http_method_id = 3;
UPDATE backend_api SET description = 'API接口管理编辑', updated_at = NOW() WHERE pattern = '/center-data/backend/api/edit-by-id' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID查询接口详情', updated_at = NOW() WHERE pattern = '/center-data/backend/api/get-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询接口清单，可按URL路径与HTTP方法筛选', updated_at = NOW() WHERE pattern = '/center-data/backend/api/query' AND http_method_id = 1;
UPDATE backend_api SET description = '查询HTTP方法枚举字典（1=GET、2=HEAD、3=POST、4=PUT、5=PATCH、6=DELETE、7=OPTIONS）', updated_at = NOW() WHERE pattern = '/center-data/backend/api/query-http-method' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定接口关联的操作权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/api/query-operation-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除接口记录', updated_at = NOW() WHERE pattern = '/center-data/backend/api/remove-by-ids' AND http_method_id = 3;
-- ---- /center-data/backend/artist-manager ----
UPDATE backend_api SET description = '艺人列表查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/artists' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人全网链接', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/all-links' AND http_method_id = 1;
UPDATE backend_api SET description = '查询艺人歌曲上榜概况汇总（可按平台与日期区间筛选，返回Top N摘要）', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/chart-ranking-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人歌曲上榜', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/chart-rankings' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人详情上下文', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/context' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人粉丝分析', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/fan-analysis' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询艺人热搜记录（可按平台与日期区间筛选）', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/hot-search' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人指数', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/indices' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人详情最新数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/latest' AND http_method_id = 1;
UPDATE backend_api SET description = '重点艺人获取最新数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/latest/release' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人详情当前周评分', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/latest/scorecard' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人详情周评分趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/latest/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '重点艺人获取专辑趋势详情', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/music-work-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人音乐作品', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/music-works' AND http_method_id = 1;
UPDATE backend_api SET description = '获取重点艺人演出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/performances' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人平台关系及粉丝详情', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/platform-fans' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人平台歌单', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/platform-playlists' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人QQ音乐歌曲指数', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/qq-song-index' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人详情-QQ音乐歌曲指数-趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/qq-song-index/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人社交内容', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/social-feed' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人社交内容数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/social-feed-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人风格分析', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/style-analysis' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人活跃时间线', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/timeline' AND http_method_id = 1;
UPDATE backend_api SET description = '重点艺人获取歌曲趋势详情', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/track-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '获取重点艺人歌曲列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/tracks' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人微博舆情', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/weibo-sentiment' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人收藏切换', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/favorite' AND http_method_id = 3;
UPDATE backend_api SET description = 'Lock or unlock an artist’s platform relationship', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/platform/lock' AND http_method_id = 3;
UPDATE backend_api SET description = 'Verify a candidate platform relationship', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/platform/verify' AND http_method_id = 3;
UPDATE backend_api SET description = 'Load the artist profile and platform relationships; used by both read-only and editor pages', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/profile' AND http_method_id = 1;
UPDATE backend_api SET description = 'Validate an artist import source', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/profile/import-check' AND http_method_id = 3;
UPDATE backend_api SET description = 'Fetch related platform relationships for an import', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/profile/import-fetch' AND http_method_id = 3;
UPDATE backend_api SET description = 'Create or update artist information and platform relationships', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/profile/save' AND http_method_id = 3;
UPDATE backend_api SET description = '重点艺人管理问题导出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/relationship-audit/export' AND http_method_id = 1;
UPDATE backend_api SET description = '重点艺人管理问题概况', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/relationship-audit/issues' AND http_method_id = 1;
UPDATE backend_api SET description = '重点艺人管理概况', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/relationship-audit/overview' AND http_method_id = 1;
-- ---- /center-data/backend/artist-tools ----
UPDATE backend_api SET description = '艺人采集查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/data' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人采集查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人采集查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/duplicate' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人采集管理', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/frequency' AND http_method_id = 3;
UPDATE backend_api SET description = '艺人采集查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/list' AND http_method_id = 1;
UPDATE backend_api SET description = '艺人采集管理', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/rerun' AND http_method_id = 3;
UPDATE backend_api SET description = '艺人采集管理', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/save' AND http_method_id = 3;
UPDATE backend_api SET description = '创新艺人粉丝查询及导出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '创新艺人粉丝查询及导出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/export' AND http_method_id = 3;
UPDATE backend_api SET description = '创新艺人粉丝查询及导出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/favorite-songs' AND http_method_id = 1;
UPDATE backend_api SET description = '创新艺人粉丝查询及导出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/list' AND http_method_id = 3;
UPDATE backend_api SET description = '创新艺人粉丝编辑', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/save' AND http_method_id = 3;
UPDATE backend_api SET description = '太合厂牌查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/list' AND http_method_id = 1;
UPDATE backend_api SET description = '太合厂牌查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/overview' AND http_method_id = 1;
UPDATE backend_api SET description = '太合厂牌播放数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/play-artists' AND http_method_id = 1;
UPDATE backend_api SET description = '太合厂牌播放数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/play-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '太合厂牌播放数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/play-tracks' AND http_method_id = 1;
UPDATE backend_api SET description = '网易艺人热度趋势 Excel 导出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/export' AND http_method_id = 1;
UPDATE backend_api SET description = '网易艺人热度查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/list' AND http_method_id = 1;
UPDATE backend_api SET description = '网易艺人热度播放数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/play-data' AND http_method_id = 1;
UPDATE backend_api SET description = '网易艺人热度查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/trend' AND http_method_id = 1;
-- ---- /center-data/backend/artist ----
UPDATE backend_api SET description = '网易指数-添加艺人', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/netease/advisor-artist/add' AND http_method_id = 3;
UPDATE backend_api SET description = '网易指数-添加艺人检查', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/netease/advisor-artist/add-check' AND http_method_id = 1;
UPDATE backend_api SET description = '网易指数-艺人信息', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/netease/advisor-artist/detail/{artist_id}/artist-info' AND http_method_id = 1;
UPDATE backend_api SET description = '网易指数-艺人曲目列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/netease/advisor-artist/detail/{artist_id}/tracks' AND http_method_id = 1;
UPDATE backend_api SET description = '网易指数-艺人列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/netease/advisor-artist/list' AND http_method_id = 1;
UPDATE backend_api SET description = '网易指数-歌曲趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/netease/advisor-artist/track-trend/{song_id}' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME云图歌曲听众画像（性别/年龄/省份/城市）', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-cloud/song-profile' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-艺人用户画像年龄', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/artist-profile-age' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-艺人用户画像城市', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/artist-profile-city' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-艺人用户画像学历', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/artist-profile-education' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-艺人用户画像性别', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/artist-profile-gender' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-艺人用户画像职业', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/artist-profile-occupation' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-艺人用户画像地区', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/artist-profile-region' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-艺人详情查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/detail' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-热搜词榜查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/hotword-ranklist' AND http_method_id = 3;
UPDATE backend_api SET description = 'TME雷达-艺人列表查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/list' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-队列状态', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/queue-status' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲基础信息', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-basic-info' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲榜单记录', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-chart-records' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲详情查询', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-detail' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲热度统计', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-heat-stats' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲平台趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-platform-trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲播放来源', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-play-source' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲用户画像年龄', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-profile-age' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲用户画像城市', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-profile-city' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲用户画像学历', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-profile-education' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲用户画像性别', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-profile-gender' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲用户画像职业', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-profile-occupation' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲用户画像地区', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-profile-region' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广长尾元数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-longtail-meta' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广长尾趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-longtail-trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广音乐元数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-music-meta' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广音乐总览', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-music-overview' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广音乐趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-music-trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广热门视频趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-video-top-video-trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广热门视频', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-video-top-videos' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲推广视频趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-promotion-video-trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲快速统计', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-quick-stats' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲排名趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-rank-trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME雷达-歌曲趋势数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist/tme-radar/song-trend-data' AND http_method_id = 1;
-- ---- /center-data/backend/auth ----
UPDATE backend_api SET description = '查询当前登录用户拥有的权限标识集合', updated_at = NOW() WHERE pattern = '/center-data/backend/auth/query' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定操作权限关联的接口列表', updated_at = NOW() WHERE pattern = '/center-data/backend/auth/query-api' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定权限名称下的子权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/auth/query-children' AND http_method_id = 1;
-- ---- /center-data/backend/copyright-kpi ----
UPDATE backend_api SET description = '版权KPI-市场份额', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/biz-detail/market-share' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-业务明细矩阵', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/biz-detail/matrix' AND http_method_id = 1;
UPDATE backend_api SET description = '版权kpi业务明细tme日播趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/biz-detail/tme-daily-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '版权kpi业务明细tme付费用户播放占比日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/biz-detail/tme-pay-user-daily-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '版权kpi业务明细tme付费用户播放最早日期', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/biz-detail/tme-pay-user-min-date' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-CP表', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/cp-table' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI的cp筛选', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/detail/cp-options' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-明细导出', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/detail/export' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-权益人点图', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/detail/owner-points' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-子CP选项', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/detail/sub-cp-options' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-明细汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/detail/totals' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-权益人列表', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/owners' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-歌曲表', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/song-table' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-业务线月度表', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/workbench/bizline-month-table' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-业务线份额', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/workbench/bizline-share' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-整体月度对比', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/workbench/overall-month-compare' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-工作台汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/workbench/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '版权KPI-歌曲发行播放对比', updated_at = NOW() WHERE pattern = '/center-data/backend/copyright-kpi/center-kpi/workbench/track-release-play-compare' AND http_method_id = 1;
-- ---- /center-data/backend/dmh-access ----
UPDATE backend_api SET description = 'DMH权限-权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/permissions' AND http_method_id = 1;
UPDATE backend_api SET description = 'DMH权限-添加权限', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/permissions' AND http_method_id = 3;
UPDATE backend_api SET description = 'DMH权限-批量删除权限', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/permissions/batch' AND http_method_id = 6;
UPDATE backend_api SET description = 'DMH权限-删除权限', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/permissions/{id}' AND http_method_id = 6;
UPDATE backend_api SET description = 'DMH权限-歌曲搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/songs/search' AND http_method_id = 1;
UPDATE backend_api SET description = 'DMH权限-歌曲验证', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/songs/verify/{tsid}' AND http_method_id = 1;
UPDATE backend_api SET description = 'DMH权限-子CP搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/subcp/search' AND http_method_id = 1;
UPDATE backend_api SET description = 'DMH权限-用户列表', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/users' AND http_method_id = 1;
UPDATE backend_api SET description = 'DMH权限-批量删除用户', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/users/batch-delete' AND http_method_id = 6;
UPDATE backend_api SET description = 'DMH权限-复制权限', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/users/copy-rights' AND http_method_id = 3;
UPDATE backend_api SET description = 'DMH权限-用户搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-access/users/search' AND http_method_id = 1;
-- ---- /center-data/backend/dmh-plat-track-white-list ----
UPDATE backend_api SET description = '逻辑删除整首歌的所有平台白名单记录(is_active 置 0)', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-plat-track-white-list/delete' AND http_method_id = 6;
UPDATE backend_api SET description = '分页查询白名单列表(按 tsid 聚合展示,带歌曲信息回填)', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-plat-track-white-list/list' AND http_method_id = 1;
UPDATE backend_api SET description = '正在匹配列表(失败任务按tsid去重+齐缺判定)', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-plat-track-white-list/matching/list' AND http_method_id = 1;
UPDATE backend_api SET description = '正在匹配人工补录平台歌曲ID(允许部分补录,全齐置成功)', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-plat-track-white-list/matching/save' AND http_method_id = 3;
UPDATE backend_api SET description = '保存白名单(新增或编辑,处理 4 个平台的第三方 ID,联动黑白名单)', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-plat-track-white-list/save' AND http_method_id = 3;
UPDATE backend_api SET description = '白名单S级歌曲添加监控任务', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-plat-track-white-list/save-match-task' AND http_method_id = 3;
UPDATE backend_api SET description = '通过 TSID 查询单条白名单详情(用于编辑回显)', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-plat-track-white-list/track-info' AND http_method_id = 1;
-- ---- /center-data/backend/dmh-track-data ----
UPDATE backend_api SET description = '歌曲数据获取预警配置', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/alert-config' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据保存预警配置', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/alert-config' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲数据获取个性化配置', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/customize-config' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据保存个性化配置', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/customize-config' AND http_method_id = 3;
UPDATE backend_api SET description = '(删除)歌曲数据获取用户是否有过个性化定制', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/customize-config-guide' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据关注歌曲', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/follow' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲数据渠道播放量', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/platform-plays' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据渠道分布', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/platform-stats' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据飙升歌曲', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/soaring-songs' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据歌曲详情的上榜情况', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/song-chart' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据的歌曲详情的抖音使用人数', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/song-douyin-usage' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据歌曲列表', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/songs-list' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据头部艺人', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/top-artists' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据头部歌曲', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/top-songs' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据歌曲详情', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据-平台关系', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-plat-relations' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲详情-平台关系tab-按链接解析候选', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-plat-relations/candidates/resolve-url' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲详情-平台关系tab-按名称搜索候选', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-plat-relations/candidates/search' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲详情-平台关系tab-渠道下拉选项', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-plat-relations/plat-options' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据-新增/编辑平台关系', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-plat-relations/third-id' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲趋势-查询平台歌曲详情页链接（白名单跳转用）', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-plat-url' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据画像-网易云受众画像', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-portrait/netease' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据画像-汽水听众/抖音观众画像', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-portrait/qishui' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据画像-TME雷达六维画像', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/track-portrait/tme-radar' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据趋势数据', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据下载趋势数据（异步任务）', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/trend-download' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲数据取消关注', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/unfollow' AND http_method_id = 3;
UPDATE backend_api SET description = '查询歌曲数据工作台可用数据的最大日期', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/workbench-date-meta' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲数据工作台数据汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh-track-data/workbench-summary' AND http_method_id = 1;
-- ---- /center-data/backend/dmh ----
UPDATE backend_api SET description = 'Apple Music搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh/apple-music-tools/search' AND http_method_id = 1;
UPDATE backend_api SET description = '营销TME云图飙升歌曲', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh/bifa/market-promote-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '新歌监测-平台列表', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh/new-track-monitor/platforms' AND http_method_id = 1;
UPDATE backend_api SET description = '新歌监测-监测任务列表', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh/new-track-monitor/tasks' AND http_method_id = 1;
UPDATE backend_api SET description = '新歌监测-创建监测任务', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh/new-track-monitor/tasks' AND http_method_id = 3;
UPDATE backend_api SET description = '新歌监测-删除监测任务', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh/new-track-monitor/tasks/{task_id}' AND http_method_id = 6;
UPDATE backend_api SET description = '新歌监测-歌曲信息查询', updated_at = NOW() WHERE pattern = '/center-data/backend/dmh/new-track-monitor/track-info' AND http_method_id = 1;
-- ---- /center-data/backend/douyin ----
UPDATE backend_api SET description = '抖音监控-添加监控', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/add' AND http_method_id = 3;
UPDATE backend_api SET description = '抖音监控-管理详情', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/mgt/detail/{id}' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音监控-管理视频列表', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/mgt/videos' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音监控-所有者列表', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/owners' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音监控-解析URL', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/parse-url' AND http_method_id = 3;
UPDATE backend_api SET description = '抖音监控-统计', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/statistics' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音监控-视频列表', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/videos' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音监控-视频趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/videos/trend/{videoId}' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音监控-更新视频', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/videos/update' AND http_method_id = 4;
UPDATE backend_api SET description = '抖音监控-视频详情', updated_at = NOW() WHERE pattern = '/center-data/backend/douyin/monitor/videos/{id}' AND http_method_id = 1;
-- ---- /center-data/backend/group ----
UPDATE backend_api SET description = '新增用户组（含父级、名称、描述）', updated_at = NOW() WHERE pattern = '/center-data/backend/group/add' AND http_method_id = 3;
UPDATE backend_api SET description = '为指定用户组分配角色、菜单与操作权限（全量覆盖式授权）', updated_at = NOW() WHERE pattern = '/center-data/backend/group/auth' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID编辑用户组信息', updated_at = NOW() WHERE pattern = '/center-data/backend/group/edit-by-id' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID查询用户组详情', updated_at = NOW() WHERE pattern = '/center-data/backend/group/get-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户组直接关联的菜单列表', updated_at = NOW() WHERE pattern = '/center-data/backend/group/query-direct-menu-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户组直接关联的操作权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/group/query-direct-operation-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户组直接关联的角色列表', updated_at = NOW() WHERE pattern = '/center-data/backend/group/query-direct-role-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询用户组树形结构（含层级关系）', updated_at = NOW() WHERE pattern = '/center-data/backend/group/query-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除用户组及其关联关系', updated_at = NOW() WHERE pattern = '/center-data/backend/group/remove-by-ids' AND http_method_id = 3;
-- ---- /center-data/backend/home ----
UPDATE backend_api SET description = '查看当前用户快捷入口', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links' AND http_method_id = 1;
UPDATE backend_api SET description = '新增当前用户快捷入口', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links' AND http_method_id = 3;
UPDATE backend_api SET description = '修改当前用户快捷入口', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links/{id}' AND http_method_id = 4;
UPDATE backend_api SET description = '删除当前用户快捷入口', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links/{id}' AND http_method_id = 6;
UPDATE backend_api SET description = '首页音乐平台词云图片读取', updated_at = NOW() WHERE pattern = '/center-data/backend/home/word-cloud' AND http_method_id = 1;
-- ---- /center-data/backend/knowledge ----
UPDATE backend_api SET description = '知识文件列表', updated_at = NOW() WHERE pattern = '/center-data/backend/knowledge/files/list' AND http_method_id = 1;
UPDATE backend_api SET description = '上传知识文件至 FastDFS', updated_at = NOW() WHERE pattern = '/center-data/backend/knowledge/files/upload-file' AND http_method_id = 3;
-- ---- /center-data/backend/lab-dmh-data ----
UPDATE backend_api SET description = 'DMH曲库歌曲查询（附分发记录），用于TME/网易/汽水版权歌曲比对', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/dmh-track/list' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-专辑模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/album-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-艺人模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/artist-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-验证TSID', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/check-tsid' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-导出曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/export-track-data' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-ISRC模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/isrc-fuzzy' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/track-data' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-曲目模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/track-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-UPC模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/upc-fuzzy' AND http_method_id = 1;
UPDATE backend_api SET description = '网易比对-更新曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/netease/update-track-data' AND http_method_id = 3;
UPDATE backend_api SET description = '汽水专辑名模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/qishui/album-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水比对-艺人模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/qishui/artist-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水比对-导出曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/qishui/export-track-data' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水比对-曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/qishui/track-data' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水比对-歌曲模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/qishui/track-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水比对-更新曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/qishui/update-track-data' AND http_method_id = 3;
UPDATE backend_api SET description = 'TME比对-专辑模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/album-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME比对-艺人模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/artist-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME比对-CP列表', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/cp-list' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME比对-导出曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/export-track-data' AND http_method_id = 1;
UPDATE backend_api SET description = 'tme对比子cp筛选', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/sub-cp-list' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME比对-曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/track-data' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME比对-曲目模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/track-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME比对-版权归属列表', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/track-own-list' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME比对-更新曲目数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/tme/update-track-data' AND http_method_id = 3;
-- ---- /center-data/backend/lab ----
UPDATE backend_api SET description = '添加平台匹配关系', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/dmh/douyin-track-list/platform-relations' AND http_method_id = 3;
UPDATE backend_api SET description = '太合抖音分发歌曲数据分析列表', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/distribution/list' AND http_method_id = 1;
UPDATE backend_api SET description = '添加抖音数据监控歌曲排除规则', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/exclusion-rules/create' AND http_method_id = 3;
UPDATE backend_api SET description = '删除抖音数据监控歌曲排除规则', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/exclusion-rules/delete' AND http_method_id = 3;
UPDATE backend_api SET description = '抖音数据监控歌曲排除规则列表', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/exclusion-rules/list' AND http_method_id = 1;
UPDATE backend_api SET description = '输入歌曲网址展示', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/track-mapping/candidates' AND http_method_id = 1;
UPDATE backend_api SET description = 'dmh抖音歌曲关系检查', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/track-mapping/check' AND http_method_id = 1;
UPDATE backend_api SET description = '确认匹配（加入白名单）', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/track-mapping/confirm' AND http_method_id = 3;
UPDATE backend_api SET description = '抖音歌曲列表', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/track-mapping/list' AND http_method_id = 1;
UPDATE backend_api SET description = '拒绝匹配（加入黑名单）', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/douyin/track-mapping/reject' AND http_method_id = 3;
UPDATE backend_api SET description = '外发歌曲-图表数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/external/chart-data' AND http_method_id = 1;
UPDATE backend_api SET description = '外发歌曲-导出表格数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/external/export-table-data' AND http_method_id = 1;
UPDATE backend_api SET description = '外部歌曲播放预估根据网易指数', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/external/netease-overview' AND http_method_id = 1;
UPDATE backend_api SET description = '外发歌曲-歌曲信息', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/external/song-info' AND http_method_id = 1;
UPDATE backend_api SET description = '外发歌曲-统计', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/external/statistics' AND http_method_id = 1;
UPDATE backend_api SET description = '外发歌曲-表格数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/external/table-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-全部用户', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/all-user' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-数据查询', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/core-track-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-详情查询', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/core-track-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-统计', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/core-track-statistics' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-今日数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/core-track-today-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-专辑详情导出', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/export-album-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-商务详情导出', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/export-business-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-合同详情导出', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/export-contract-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-数据导出', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/export-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-歌曲详情导出', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/export-song-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-添加合同关联', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/to-manage/add-contract-relation' AND http_method_id = 3;
UPDATE backend_api SET description = '秀动核心歌曲-合同详情查询', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/to-manage/contract-detail-code' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-删除合同', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/to-manage/delete-contract' AND http_method_id = 6;
UPDATE backend_api SET description = '秀动核心歌曲-导入模板下载', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/to-manage/import-template' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动核心歌曲-文件上传', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp-data/to-manage/upload' AND http_method_id = 3;
UPDATE backend_api SET description = '新增抖音黑名单规则', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp/douyin/blacklist/create' AND http_method_id = 3;
UPDATE backend_api SET description = '删除抖音黑名单规则', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp/douyin/blacklist/delete' AND http_method_id = 3;
UPDATE backend_api SET description = '抖音黑名单规则列表', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp/douyin/blacklist/list' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音榜单数据', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp/douyin/chart/list' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音榜单筛选项', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/ssp/douyin/chart/options' AND http_method_id = 1;
UPDATE backend_api SET description = '曲库评估-统计', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/track-library-evaluation/stats' AND http_method_id = 1;
UPDATE backend_api SET description = '曲库评估-模板下载', updated_at = NOW() WHERE pattern = '/center-data/backend/lab/track-library-evaluation/template' AND http_method_id = 1;
-- ---- /center-data/backend/market ----
UPDATE backend_api SET description = '市场新闻-分类列表', updated_at = NOW() WHERE pattern = '/center-data/backend/market/news/categories' AND http_method_id = 1;
UPDATE backend_api SET description = '市场新闻-数据列表', updated_at = NOW() WHERE pattern = '/center-data/backend/market/news/data' AND http_method_id = 1;
-- ---- /center-data/backend/menu ----
UPDATE backend_api SET description = '新增菜单（含父级、名称）', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/add' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID编辑菜单信息', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/edit-by-id' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID查询菜单详情', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/get-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询当前登录用户可见的菜单树（用于前端导航）', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/query-current-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '查询全部菜单树形结构', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/query-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除菜单及其关联关系', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/remove-by-ids' AND http_method_id = 3;
-- ---- /center-data/backend/music ----
UPDATE backend_api SET description = '太合榜单Dashboard-汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/dashboard/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '太合榜单Dashboard-趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/dashboard/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '太合榜单详情-导出', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/detail/export' AND http_method_id = 1;
UPDATE backend_api SET description = '太合歌曲上榜明细导出歌曲数据包含截图', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/detail/export-track-data' AND http_method_id = 1;
UPDATE backend_api SET description = '太合榜单详情-歌曲列表', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/detail/list' AND http_method_id = 1;
UPDATE backend_api SET description = '太合歌曲上榜明细按照日期展示图片', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/detail/screenshot-by-point' AND http_method_id = 1;
UPDATE backend_api SET description = '太合歌曲上榜明细单张截图下载', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/detail/screenshot-proxy' AND http_method_id = 1;
UPDATE backend_api SET description = '太合榜单详情-汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/detail/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '太合榜单详情-趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/music/charts/taihe/detail/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '大石更新单首歌曲定期采集开关', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/auto-collect' AND http_method_id = 4;
UPDATE backend_api SET description = '大石批量定期采集 TopN', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/batch-auto-collect' AND http_method_id = 3;
UPDATE backend_api SET description = '大石监控列表导出', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/export' AND http_method_id = 1;
UPDATE backend_api SET description = '大石链接详情抽屉（四平台分块）', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/link-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '下载链接状态更新模板', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/link-valid-template' AND http_method_id = 1;
UPDATE backend_api SET description = '大石监控列表', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/list' AND http_method_id = 1;
UPDATE backend_api SET description = '侵权页监控歌曲下拉选项', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/monitor-songs' AND http_method_id = 1;
UPDATE backend_api SET description = '大石监控歌曲平台名', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/platforms' AND http_method_id = 1;
UPDATE backend_api SET description = '大石QQ音乐收藏/评论趋势数据', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/qq-metrics-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '大石监控列表唱片公司下拉选项', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/record-companies' AND http_method_id = 1;
UPDATE backend_api SET description = '大石侵权监控页汇总统计卡', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '大石监控列表更新授权', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/update-auth-valid' AND http_method_id = 3;
UPDATE backend_api SET description = '上传 Excel 异步刷新链接状态', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/infringing/update-link-valid' AND http_method_id = 3;
UPDATE backend_api SET description = '大石监控管理列表导入', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/monitor/import' AND http_method_id = 3;
UPDATE backend_api SET description = '大石监控管理列表导入模板', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/monitor/import-template' AND http_method_id = 1;
UPDATE backend_api SET description = '大石监控管理列表', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/monitor/list' AND http_method_id = 1;
UPDATE backend_api SET description = '编辑大石单条监控歌曲', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/monitor/update' AND http_method_id = 4;
UPDATE backend_api SET description = '大石监控管理列表更新状态', updated_at = NOW() WHERE pattern = '/center-data/backend/music/dashi/monitor/update-status' AND http_method_id = 3;
-- ---- /center-data/backend/netease ----
UPDATE backend_api SET description = '网易爬虫-付费歌曲生命周期', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/paid-song-lifecycle' AND http_method_id = 1;
UPDATE backend_api SET description = '网易爬虫-队列状态', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/queue-status' AND http_method_id = 1;
UPDATE backend_api SET description = '网易爬虫-实时歌曲汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/real-time-song-sum' AND http_method_id = 1;
UPDATE backend_api SET description = '网易爬虫-实时歌曲趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/real-time-song-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '网易爬虫-歌曲详情', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/song-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '网易推歌列表查询', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/song-list' AND http_method_id = 3;
UPDATE backend_api SET description = '网易爬虫-歌曲概览', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/song-profile' AND http_method_id = 1;
UPDATE backend_api SET description = '网易爬虫-歌曲外部榜单', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/song-toplist-outer' AND http_method_id = 1;
UPDATE backend_api SET description = '网易爬虫-歌曲趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/song-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '网易爬虫-趋势指数', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/crawler/trend-index' AND http_method_id = 3;
UPDATE backend_api SET description = '网易根据歌曲名搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/netease/platform-search/search' AND http_method_id = 1;
-- ---- /center-data/backend/operation ----
UPDATE backend_api SET description = '新增操作权限（含父级、名称）', updated_at = NOW() WHERE pattern = '/center-data/backend/operation/add' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID编辑操作权限信息', updated_at = NOW() WHERE pattern = '/center-data/backend/operation/edit-by-id' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID查询操作权限详情', updated_at = NOW() WHERE pattern = '/center-data/backend/operation/get-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询操作权限树形结构', updated_at = NOW() WHERE pattern = '/center-data/backend/operation/query-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除操作权限及其关联关系', updated_at = NOW() WHERE pattern = '/center-data/backend/operation/remove-by-ids' AND http_method_id = 3;
-- ---- /center-data/backend/plat-chart ----
UPDATE backend_api SET description = '查询指定平台某榜单分类下的榜单列表', updated_at = NOW() WHERE pattern = '/center-data/backend/plat-chart/query-chart' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定平台某天某榜单的歌曲详情列表（日榜）', updated_at = NOW() WHERE pattern = '/center-data/backend/plat-chart/query-chart-detail-by-daily' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定平台某周某榜单的歌曲详情列表（周榜，周编号如2026-W31）', updated_at = NOW() WHERE pattern = '/center-data/backend/plat-chart/query-chart-detail-by-weekly' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定平台支持的榜单分类列表（如日榜/周榜/月榜）', updated_at = NOW() WHERE pattern = '/center-data/backend/plat-chart/query-chart-distinction' AND http_method_id = 1;
UPDATE backend_api SET description = '查询QQ音乐某天某榜单的歌曲详情列表（QQ日榜，含排名变化等专属字段）', updated_at = NOW() WHERE pattern = '/center-data/backend/plat-chart/query-qq-chart-detail-by-daily' AND http_method_id = 1;
UPDATE backend_api SET description = '查询QQ音乐某周某榜单的歌曲详情列表（QQ周榜，含排名变化等专属字段）', updated_at = NOW() WHERE pattern = '/center-data/backend/plat-chart/query-qq-chart-detail-by-weekly' AND http_method_id = 1;
-- ---- /center-data/backend/promote-tracks ----
UPDATE backend_api SET description = '歌曲监控查询', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/charts' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲监控榜单导出', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/charts/export' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲监控查询', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/data' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲监控查询', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲监控查询', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/list' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲监控链接管理', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/parse' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲监控链接管理', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/save' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲监控链接管理', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/status' AND http_method_id = 3;
UPDATE backend_api SET description = '歌曲监控链接管理', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/sync-crawlers' AND http_method_id = 3;
-- ---- /center-data/backend/qishui-data ----
UPDATE backend_api SET description = '汽水数据热度趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui-data/heat-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据概览', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui-data/overview' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据规模趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui-data/scale-trend' AND http_method_id = 1;
-- ---- /center-data/backend/qishui ----
UPDATE backend_api SET description = '汽水数据中心-平台概览8指标', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/overview' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-爬虫队列状态(排队/执行中/已完成+今日用户与全局请求额度)，前端请求期间轮询', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/queue-status' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-歌曲搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/search-songs' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-歌曲观众画像(汽水听众+抖音观众,缓存30天)', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/song-audience' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-歌曲详情(封面,歌名,歌手,专辑,发行公司)', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/song-detailinfo' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-歌曲列表', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/song-list' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-歌曲概览8指标', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/song-overview' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-歌曲热度趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/song-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '汽水数据中心-平台热度指数趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/qishui/statistics/trend' AND http_method_id = 1;
-- ---- /center-data/backend/qr ----
UPDATE backend_api SET description = '快链仪表盘', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/dashboard' AND http_method_id = 1;
UPDATE backend_api SET description = '快链列表', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links' AND http_method_id = 1;
UPDATE backend_api SET description = '快链新建', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links' AND http_method_id = 3;
UPDATE backend_api SET description = '快链详情', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/{id}' AND http_method_id = 1;
UPDATE backend_api SET description = '快链修改', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/{id}' AND http_method_id = 4;
UPDATE backend_api SET description = '快链访问分析', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/{id}/analytics' AND http_method_id = 1;
UPDATE backend_api SET description = '快链新增分享用户', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/{id}/shares' AND http_method_id = 3;
UPDATE backend_api SET description = '快链取消分享用户', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/{id}/shares' AND http_method_id = 6;
UPDATE backend_api SET description = '快链分享列表', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/shared-links' AND http_method_id = 1;
UPDATE backend_api SET description = '快链用户标签列表', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/tags' AND http_method_id = 1;
-- ---- /center-data/backend/role ----
UPDATE backend_api SET description = '新增角色（含父级、名称）', updated_at = NOW() WHERE pattern = '/center-data/backend/role/add' AND http_method_id = 3;
UPDATE backend_api SET description = '为指定角色分配菜单与操作权限（全量覆盖式授权）', updated_at = NOW() WHERE pattern = '/center-data/backend/role/auth' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID编辑角色信息', updated_at = NOW() WHERE pattern = '/center-data/backend/role/edit-by-id' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID查询角色详情', updated_at = NOW() WHERE pattern = '/center-data/backend/role/get-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定角色直接关联的菜单列表', updated_at = NOW() WHERE pattern = '/center-data/backend/role/query-direct-menu-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定角色直接关联的操作权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/role/query-direct-operation-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询角色树形结构（含层级关系）', updated_at = NOW() WHERE pattern = '/center-data/backend/role/query-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除角色及其关联关系', updated_at = NOW() WHERE pattern = '/center-data/backend/role/remove-by-ids' AND http_method_id = 3;
-- ---- /center-data/backend/sentiment ----
UPDATE backend_api SET description = '舆情部门删除', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/dept/delete' AND http_method_id = 3;
UPDATE backend_api SET description = '舆情部门列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/dept/list' AND http_method_id = 1;
UPDATE backend_api SET description = '舆情部门保存', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/dept/save' AND http_method_id = 3;
UPDATE backend_api SET description = '舆情关键词详情', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/keyword/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '获取关键词列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/keyword/list' AND http_method_id = 1;
UPDATE backend_api SET description = '保存舆情关键词列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/keyword/save' AND http_method_id = 3;
UPDATE backend_api SET description = '更新舆情关键词列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/keyword/status' AND http_method_id = 3;
UPDATE backend_api SET description = '舆情笔记分页列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/note/list' AND http_method_id = 1;
UPDATE backend_api SET description = '舆情笔记筛选项', updated_at = NOW() WHERE pattern = '/center-data/backend/sentiment/note/options' AND http_method_id = 1;
-- ---- /center-data/backend/show-center ----
UPDATE backend_api SET description = '演出中心 activities', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 export', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/activities/export' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 activity-link', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/activity-link' AND http_method_id = 4;
UPDATE backend_api SET description = '演出中心 activity-type', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/activity-type' AND http_method_id = 4;
UPDATE backend_api SET description = '演出中心 artists', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/artists' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 concert-artists', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/concert-artists' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 concert-associations', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/concert-associations' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 export', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/concert-associations/export' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 concert-region', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/concert-region' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 detail', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心秀动大麦比较汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/match-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 match-trend', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/match-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 platform-lookup', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/platform-lookup' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 platforms', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/platforms' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心省份字典（行政区划编码）', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/provinces' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 regions', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/regions' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 ticket-types', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/ticket-types' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 ticket-types', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/ticket-types' AND http_method_id = 4;
UPDATE backend_api SET description = '演出中心 tickets', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/tickets' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 types', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/types' AND http_method_id = 1;
UPDATE backend_api SET description = '演出中心 want-trend', updated_at = NOW() WHERE pattern = '/center-data/backend/show-center/want-trend' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-activity-detail ----
UPDATE backend_api SET description = '秀动BI演出艺人信息', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/artists' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出详情上下文', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/context' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出演出热度', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/heat' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/list' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出用户购买历史', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/purchase-history' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出历史购买艺人分页列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/purchase-history/artists' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出历史购买艺人Top100', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/purchase-history/artists/top' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出购买历史汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/purchase-history/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出销售数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/sales' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出验票数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/ticket-check' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出售票进度', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/ticket-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出秀动售票面板', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/tickets' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出订单用户画像', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/users' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出观演人画像', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/viewers' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出详情页访问来源', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/visit-sources' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出详情页访问趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/visit-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出演出运营数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity-detail/visits' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-activity ----
UPDATE backend_api SET description = '秀动活动-艺人模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity/artist-fuzzy-name' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动活动-城市树', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity/city-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动活动-活动数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity/show-activity-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动活动-场地模糊搜索', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-activity/site-fuzzy-name' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-artist ----
UPDATE backend_api SET description = '秀动BI艺人演出列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-artist/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI艺人演出摘要', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-artist/activity-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI演出类型', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-artist/activity-types' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI艺人与TDC艺人关系', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-artist/context' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI艺人粉丝数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-artist/fans' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI艺人列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-artist/list' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI艺人粉丝相似艺人', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-artist/similar-artists' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-audience ----
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/activity-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/activity-users' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/fans' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/users' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-behavior ----
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/event-options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/events' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/groups' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/sources' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/versions' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-discovery ----
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/bpm' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/first-stage' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/style' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-entity ----
UPDATE backend_api SET description = '秀动BI主办方演出列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI主办方演出摘要', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/activity-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI主办方详情上下文', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/context' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI主办方粉丝数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/fans' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI主办方列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/list' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI主办方相似数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/similar' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI主办方用户画像', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/users' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI主办方场地数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/host/venues' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地演出列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地演出摘要', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/activity-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地详情上下文', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/context' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地粉丝数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/fans' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/list' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地相似数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/similar' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地用户画像', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/users' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动BI场地场地数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-entity/site/venues' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-search ----
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/demographics' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/geography' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/hot-keys' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/keyword-trends' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/keywords' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动 BI 原生迁移只读查询', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/trend' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-operation ----
UPDATE backend_api SET description = '秀动运营 annual data', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/annual/data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 annual options', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/annual/options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 consign activities', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：consign', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/activity-options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 consign export', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/export' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 consign summary', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 consign trend', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 exposure details', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/details' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 exposure investment', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/investment' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 exposure options', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营每日销售', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/order-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 exposure orders', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/orders' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营-折线图', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/line-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 pre-order activities', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 pre-order funnel', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/funnel' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 pre-order points', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/points' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 pre-order summary', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：service-fee', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/activity-options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 service-fee details', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/details' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 service-fee options', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 service-fee summary', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 service-fee trend', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 standby activities', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：standby', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/activity-options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 standby export', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/export' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 standby summary', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 standby trend', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营-汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/summary-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 venue-map data', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/venue-map/data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 venue-map options', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/venue-map/options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 watch-together activities', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：watch-together', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/activity-options' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 watch-together behavior-summary', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/behavior-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 watch-together summary', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 watch-together trend', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动运营 watch-together versions', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/versions' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-sale ----
UPDATE backend_api SET description = '秀动销售-活动类型树', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-sale/activity-type-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动销售-管理员列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-sale/admin-user-all' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动销售-导出', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-sale/export-show-sale-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动销售-数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-sale/show-sale-data' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动销售-汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-sale/show-sale-summary' AND http_method_id = 1;
-- ---- /center-data/backend/showstart ----
UPDATE backend_api SET description = '秀动用户历史记录', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart/user/history' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动用户查询列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart/user/list' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动用户档案', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart/user/profile' AND http_method_id = 1;
UPDATE backend_api SET description = '秀动用户推荐内容', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart/user/recommendations' AND http_method_id = 1;
-- ---- /center-data/backend/sub-cp-import-mgt ----
UPDATE backend_api SET description = '新增子CP引入记录（级别、引入日期、部门类型、负责人）', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-import-mgt' AND http_method_id = 3;
UPDATE backend_api SET description = '按CP与子CP查询引入管理详情', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-import-mgt/get-by-cp-id-and-sub-cp-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按CP与子CP查询子CP基础信息', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-import-mgt/get-sub-cp' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份与CP查询子CP引入管理列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-import-mgt/query' AND http_method_id = 1;
UPDATE backend_api SET description = '查询可指派的负责人用户列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-import-mgt/query-user' AND http_method_id = 1;
-- ---- /center-data/backend/sub-cp-play-data ----
UPDATE backend_api SET description = '导出引入CP播放数据的CP维度明细Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-play-data/export-cp-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '导出引入CP播放数据的歌曲维度明细Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-play-data/export-track-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询引入CP播放数据的CP维度明细', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-play-data/query-cp-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '按月查询子CP播放量汇总（可按渠道、子CP、月份区间与引入月份区间筛选）', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-play-data/query-mth-play-cnt' AND http_method_id = 1;
UPDATE backend_api SET description = '查询引入CP播放数据可用的渠道（SP）ID列表', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-play-data/query-sp-id' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询引入CP播放数据的歌曲维度明细', updated_at = NOW() WHERE pattern = '/center-data/backend/sub-cp-play-data/query-track-detail' AND http_method_id = 1;
-- ---- /center-data/backend/task-center ----
UPDATE backend_api SET description = '任务中心-添加任务', updated_at = NOW() WHERE pattern = '/center-data/backend/task-center/add' AND http_method_id = 3;
UPDATE backend_api SET description = '任务中心-下载', updated_at = NOW() WHERE pattern = '/center-data/backend/task-center/download' AND http_method_id = 1;
UPDATE backend_api SET description = '任务中心-分页查询', updated_at = NOW() WHERE pattern = '/center-data/backend/task-center/query-by-page' AND http_method_id = 1;
UPDATE backend_api SET description = '任务中心-统计', updated_at = NOW() WHERE pattern = '/center-data/backend/task-center/stats' AND http_method_id = 1;
UPDATE backend_api SET description = '任务中心-任务类型列表', updated_at = NOW() WHERE pattern = '/center-data/backend/task-center/task-types' AND http_method_id = 1;
-- ---- /center-data/backend/tools ----
UPDATE backend_api SET description = '从 Ceph 下载 Chrome 浏览器扩展插件 ZIP', updated_at = NOW() WHERE pattern = '/center-data/backend/tools/chrome-extensions/download' AND http_method_id = 1;
-- ---- /center-data/backend/track-data-daily-audit ----
UPDATE backend_api SET description = '提交歌曲数据日审核（按使用日期与审核类型）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-data-daily-audit/audit' AND http_method_id = 3;
UPDATE backend_api SET description = '查询全量表歌曲数据的最大使用日期', updated_at = NOW() WHERE pattern = '/center-data/backend/track-data-daily-audit/get-all-max-use-date' AND http_method_id = 1;
UPDATE backend_api SET description = '查询精准表（清洗后）歌曲数据的最大使用日期', updated_at = NOW() WHERE pattern = '/center-data/backend/track-data-daily-audit/get-final-max-use-date' AND http_method_id = 1;
UPDATE backend_api SET description = '按使用日期查询歌曲数据日审核信息', updated_at = NOW() WHERE pattern = '/center-data/backend/track-data-daily-audit/query-track-data-audit' AND http_method_id = 1;
-- ---- /center-data/backend/track-mkt-kpi ----
UPDATE backend_api SET description = '新增新歌营销KPI记录', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new' AND http_method_id = 3;
UPDATE backend_api SET description = '按asset_id编辑新歌营销KPI记录（平台曲目、营销日期、推广费用）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/edit-by-asset-id' AND http_method_id = 4;
UPDATE backend_api SET description = '导出新歌营销KPI数据Excel（不限年份）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-data' AND http_method_id = 1;
UPDATE backend_api SET description = '导出新歌营销单曲KPI明细Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '导出指定年份的新歌营销KPI数据Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-year-data' AND http_method_id = 1;
UPDATE backend_api SET description = '导出指定年份的新歌营销单曲KPI详情Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-year-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '按asset_id查询新歌营销KPI单条记录', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-by-asset-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按idx序号查询新歌营销歌曲的单条KPI明细', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '查询新歌营销歌曲的营销日期范围数量统计', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-mkt-date-range-cnt' AND http_method_id = 1;
UPDATE backend_api SET description = '按asset_id查询新歌营销基础信息（不含KPI指标）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-track-mkt-by-asset-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询单曲的新歌营销KPI详情', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-year-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '查询新歌营销账号明细列表', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-acct-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '不限年份查询新歌营销KPI数据列表（平台整体统计口径）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-data' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询新歌营销KPI管理列表（可管理/编辑视图）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-mgt' AND http_method_id = 1;
UPDATE backend_api SET description = '不限年份查询新歌营销KPI完成度进度', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-prog' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询新歌营销KPI数据列表（可按平台、歌曲名、部门筛选）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-year-data' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询新歌营销KPI完成度进度（含进度比例等汇总统计）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-year-prog' AND http_method_id = 1;
UPDATE backend_api SET description = '删除新歌营销账号明细', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/remove-acct-detail' AND http_method_id = 6;
UPDATE backend_api SET description = '按asset_id数组批量删除新歌营销KPI记录', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/remove-by-asset-id-arr' AND http_method_id = 6;
UPDATE backend_api SET description = '上传新歌营销账号明细文件', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/new/upload-acct-detail' AND http_method_id = 3;
UPDATE backend_api SET description = '新增老歌营销KPI记录', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old' AND http_method_id = 3;
UPDATE backend_api SET description = '按asset_id编辑老歌营销KPI记录（平台曲目、营销日期、推广费用）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/edit-by-asset-id' AND http_method_id = 4;
UPDATE backend_api SET description = '导出老歌营销KPI数据Excel（不限年份）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-data' AND http_method_id = 1;
UPDATE backend_api SET description = '导出老歌营销单曲KPI明细Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '导出指定年份的老歌营销KPI数据Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-year-data' AND http_method_id = 1;
UPDATE backend_api SET description = '导出指定年份的老歌营销单曲KPI详情Excel', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-year-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '按asset_id查询老歌营销KPI单条记录', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-by-asset-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按idx序号查询老歌营销歌曲的单条KPI明细', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '查询老歌营销歌曲的营销日期范围数量统计', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-mkt-date-range-cnt' AND http_method_id = 1;
UPDATE backend_api SET description = '按asset_id查询老歌营销基础信息（不含KPI指标）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-track-mkt-by-asset-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询单曲的老歌营销KPI详情', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-year-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '查询老歌营销账号明细列表', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-acct-detail' AND http_method_id = 1;
UPDATE backend_api SET description = '不限年份查询老歌营销KPI数据列表（平台整体统计口径）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-data' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询老歌营销KPI管理列表（可管理/编辑视图）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-mgt' AND http_method_id = 1;
UPDATE backend_api SET description = '不限年份查询老歌营销KPI完成度进度', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-prog' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询老歌营销KPI数据列表（可按平台、歌曲名、部门筛选）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-year-data' AND http_method_id = 1;
UPDATE backend_api SET description = '按年份查询老歌营销KPI完成度进度（含进度比例等汇总统计）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-year-prog' AND http_method_id = 1;
UPDATE backend_api SET description = '删除老歌营销账号明细', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/remove-acct-detail' AND http_method_id = 6;
UPDATE backend_api SET description = '按asset_id数组批量删除老歌营销KPI记录', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/remove-by-asset-id-arr' AND http_method_id = 6;
UPDATE backend_api SET description = '上传老歌营销账号明细文件', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/old/upload-acct-detail' AND http_method_id = 3;
UPDATE backend_api SET description = '查询营销KPI可用的部门下拉列表', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/query-dept' AND http_method_id = 1;
UPDATE backend_api SET description = '按asset_id与平台查询第三方歌曲信息', updated_at = NOW() WHERE pattern = '/center-data/backend/track-mkt-kpi/query-third-track-by-asset-id-and-plat-id' AND http_method_id = 1;
-- ---- /center-data/backend/track-tools ----
UPDATE backend_api SET description = 'TME云图榜单查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/bifa-chart/list' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲上榜导出', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/chart-mapping/export' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲上榜查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/chart-mapping/list' AND http_method_id = 1;
UPDATE backend_api SET description = '公司榜单导出', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/company/export' AND http_method_id = 1;
UPDATE backend_api SET description = '公司榜单查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/company/list' AND http_method_id = 1;
UPDATE backend_api SET description = '公司榜单查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/company/options' AND http_method_id = 1;
UPDATE backend_api SET description = '公司榜单查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/company/tracks' AND http_method_id = 1;
UPDATE backend_api SET description = '平台榜单导出', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/export' AND http_method_id = 1;
UPDATE backend_api SET description = '平台榜单查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/list' AND http_method_id = 1;
UPDATE backend_api SET description = '平台榜单查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/platforms' AND http_method_id = 1;
UPDATE backend_api SET description = '平台榜单查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'QQ歌单分析查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/playlist/artists' AND http_method_id = 1;
UPDATE backend_api SET description = 'QQ歌单分析查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/playlist/tracks' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME曲库导出', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/tme-catalog/export' AND http_method_id = 3;
UPDATE backend_api SET description = 'TME曲库查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/tme-catalog/search' AND http_method_id = 3;
UPDATE backend_api SET description = 'TME趋势查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/tme-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '网易趋势查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/wy-trend' AND http_method_id = 1;
-- ---- /center-data/backend/trend-hotspot ----
UPDATE backend_api SET description = '百度贴吧话题', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/baidu/tb' AND http_method_id = 1;
UPDATE backend_api SET description = '百度网页热点', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/baidu/web' AND http_method_id = 1;
UPDATE backend_api SET description = '抖音热点', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/douyin/hotspot' AND http_method_id = 1;
UPDATE backend_api SET description = '热搜详情趋势（折线图）', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/hotspot/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '热搜数据列表（分页）', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/hotspot/list' AND http_method_id = 1;
UPDATE backend_api SET description = '热搜来源下拉', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/hotspot/source-list' AND http_method_id = 1;
UPDATE backend_api SET description = '音乐平台热搜', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/search/hot' AND http_method_id = 1;
UPDATE backend_api SET description = '微博热搜', updated_at = NOW() WHERE pattern = '/center-data/backend/trend-hotspot/weibo/hot' AND http_method_id = 1;
-- ---- /center-data/backend/user ----
UPDATE backend_api SET description = '新增后端用户账号', updated_at = NOW() WHERE pattern = '/center-data/backend/user/add' AND http_method_id = 3;
UPDATE backend_api SET description = '为指定用户分配用户组、角色、菜单与操作权限（全量覆盖式授权）', updated_at = NOW() WHERE pattern = '/center-data/backend/user/auth' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID数组批量禁用后台用户', updated_at = NOW() WHERE pattern = '/center-data/backend/user/disabled-by-ids' AND http_method_id = 3;
UPDATE backend_api SET description = '发送邮箱验证码（登录/重置密码用）', updated_at = NOW() WHERE pattern = '/center-data/backend/user/email-captcha' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量启用后台用户', updated_at = NOW() WHERE pattern = '/center-data/backend/user/enabled-by-ids' AND http_method_id = 3;
UPDATE backend_api SET description = '查询当前登录用户的详细信息（含用户名、邮箱、手机号、头像与访问令牌）', updated_at = NOW() WHERE pattern = '/center-data/backend/user/get' AND http_method_id = 1;
UPDATE backend_api SET description = '判断当前登录用户是否拥有指定角色', updated_at = NOW() WHERE pattern = '/center-data/backend/user/has-role' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询后台用户列表，可按用户名筛选', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接所属的用户组列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-group-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接关联的菜单列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-menu-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接关联的操作权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-operation-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接关联的角色列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-role-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除后台用户', updated_at = NOW() WHERE pattern = '/center-data/backend/user/remove-by-ids' AND http_method_id = 3;
UPDATE backend_api SET description = '当前登录用户重置自己的密码', updated_at = NOW() WHERE pattern = '/center-data/backend/user/reset-pwd' AND http_method_id = 3;
UPDATE backend_api SET description = '按用户ID重置指定用户的密码', updated_at = NOW() WHERE pattern = '/center-data/backend/user/reset-pwd-by-id' AND http_method_id = 3;
-- ---- /center-data/dmh-victor-whitelist ----
UPDATE backend_api SET description = 'DMH Victor 白名单登记（歌曲资产授权白名单）', updated_at = NOW() WHERE pattern = '/center-data/dmh-victor-whitelist' AND http_method_id = 3;
-- ---- /center-data/tdc-ar/add-tdc-ar-artist-fans ----
UPDATE backend_api SET description = 'TDC-AR 艺人粉丝数据上报', updated_at = NOW() WHERE pattern = '/center-data/tdc-ar/add-tdc-ar-artist-fans' AND http_method_id = 3;
-- ---- /center-data/tdc-ar/error-user ----
UPDATE backend_api SET description = 'TDC-AR 异常用户标记上报', updated_at = NOW() WHERE pattern = '/center-data/tdc-ar/error-user' AND http_method_id = 3;
-- ---- /center-data/tdc-ar/tdc-ar-msg-log ----
UPDATE backend_api SET description = 'TDC-AR 私信消息日志上报', updated_at = NOW() WHERE pattern = '/center-data/tdc-ar/tdc-ar-msg-log' AND http_method_id = 3;
-- ---- /center-data/tdc-short-url ----
UPDATE backend_api SET description = '短链服务获取详情', updated_at = NOW() WHERE pattern = '/center-data/tdc-short-url' AND http_method_id = 1;
UPDATE backend_api SET description = '短链服务创建短链', updated_at = NOW() WHERE pattern = '/center-data/tdc-short-url' AND http_method_id = 3;
UPDATE backend_api SET description = '锻炼服务修改短链', updated_at = NOW() WHERE pattern = '/center-data/tdc-short-url' AND http_method_id = 4;
-- ---- /center-data/tdc-short-url/query-by-user-id ----
UPDATE backend_api SET description = '短链服务基于用户ID获取短链列表', updated_at = NOW() WHERE pattern = '/center-data/tdc-short-url/query-by-user-id' AND http_method_id = 1;
-- ---- /center-data/tdc-short-url/stat ----
UPDATE backend_api SET description = '短链服务获取短链统计数据', updated_at = NOW() WHERE pattern = '/center-data/tdc-short-url/stat' AND http_method_id = 1;
-- ---- /center-data/tdc/user ----
UPDATE backend_api SET description = '按角色名查询TDC系统用户列表', updated_at = NOW() WHERE pattern = '/center-data/tdc/user/query-by-role-name' AND http_method_id = 1;
-- ---- /center-data/wechat/articles ----
UPDATE backend_api SET description = '微信公众号文章列表查询（按公众号/关键词/时间范围）', updated_at = NOW() WHERE pattern = '/center-data/wechat/articles' AND http_method_id = 1;
UPDATE backend_api SET description = '微信公众号文章详情（按文章ID）', updated_at = NOW() WHERE pattern = '/center-data/wechat/articles/{article_id}' AND http_method_id = 1;
-- ---- /copyright/new-track-monitor/search-by-name-and-plat ----
UPDATE backend_api SET description = '曲库基于歌曲名获取平台歌曲链接', updated_at = NOW() WHERE pattern = '/copyright/new-track-monitor/search-by-name-and-plat' AND http_method_id = 1;
-- ---- /gateway/tools/get_chart_catalog ----
UPDATE backend_api SET description = '榜单数据', updated_at = NOW() WHERE pattern = '/gateway/tools/get_chart_catalog' AND http_method_id = 1;
-- ---- /gateway/tools/get_chart_detail ----
UPDATE backend_api SET description = '榜单数据详情', updated_at = NOW() WHERE pattern = '/gateway/tools/get_chart_detail' AND http_method_id = 1;
-- ---- /gateway/tools/get_chart_summary ----
UPDATE backend_api SET description = '榜单数据摘要', updated_at = NOW() WHERE pattern = '/gateway/tools/get_chart_summary' AND http_method_id = 1;
-- ---- /gateway/tools/get_chart_track_history ----
UPDATE backend_api SET description = '获取榜单歌曲历史数据', updated_at = NOW() WHERE pattern = '/gateway/tools/get_chart_track_history' AND http_method_id = 1;
-- ---- /gateway/tools/get_showstart_activity_breakdown ----
UPDATE backend_api SET description = '秀动数据按演出查看', updated_at = NOW() WHERE pattern = '/gateway/tools/get_showstart_activity_breakdown' AND http_method_id = 1;
-- ---- /gateway/tools/get_showstart_business_summary ----
UPDATE backend_api SET description = '秀动数据获取业务摘要', updated_at = NOW() WHERE pattern = '/gateway/tools/get_showstart_business_summary' AND http_method_id = 1;
-- ---- /gateway/tools/get_showstart_dimension_breakdown ----
UPDATE backend_api SET description = '秀动数据维度查询', updated_at = NOW() WHERE pattern = '/gateway/tools/get_showstart_dimension_breakdown' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_settlement_by_sp ----
UPDATE backend_api SET description = '版权歌曲结算数据按渠道查询', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_settlement_by_sp' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_settlement_by_track ----
UPDATE backend_api SET description = '版权歌曲结算数据按歌曲查询', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_settlement_by_track' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_settlement_monthly_series ----
UPDATE backend_api SET description = '版权歌曲结算数据月度series', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_settlement_monthly_series' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_settlement_sale_type_breakdown ----
UPDATE backend_api SET description = '版权歌曲结算数据按业务类型拆分', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_settlement_sale_type_breakdown' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_settlement_summary ----
UPDATE backend_api SET description = '版权歌曲结算数据摘要', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_settlement_summary' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_trend_series ----
UPDATE backend_api SET description = '版权歌曲趋势数据series', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_trend_series' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_usage_by_sp ----
UPDATE backend_api SET description = '版权歌曲趋势数据按渠道查询', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_usage_by_sp' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_usage_by_track ----
UPDATE backend_api SET description = '版权歌曲趋势数据按歌曲查询', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_usage_by_track' AND http_method_id = 1;
-- ---- /gateway/tools/get_track_usage_summary ----
UPDATE backend_api SET description = '版权歌曲趋势数据', updated_at = NOW() WHERE pattern = '/gateway/tools/get_track_usage_summary' AND http_method_id = 1;
-- ---- /gateway/tools/list_showstart_activity_property_values ----
UPDATE backend_api SET description = '秀动数据列出属性类型', updated_at = NOW() WHERE pattern = '/gateway/tools/list_showstart_activity_property_values' AND http_method_id = 1;
-- ---- /gateway/tools/search_artist_candidates ----
UPDATE backend_api SET description = '版权歌曲曲库艺人查询', updated_at = NOW() WHERE pattern = '/gateway/tools/search_artist_candidates' AND http_method_id = 1;
-- ---- /gateway/tools/search_filter_entities ----
UPDATE backend_api SET description = '版权歌曲曲库对象查询', updated_at = NOW() WHERE pattern = '/gateway/tools/search_filter_entities' AND http_method_id = 1;
-- ---- /gateway/tools/search_showstart_entities ----
UPDATE backend_api SET description = '秀动数据查找对象', updated_at = NOW() WHERE pattern = '/gateway/tools/search_showstart_entities' AND http_method_id = 1;
-- ---- /gateway/tools/search_track_details ----
UPDATE backend_api SET description = '版权歌曲曲库查询', updated_at = NOW() WHERE pattern = '/gateway/tools/search_track_details' AND http_method_id = 1;

-- ---------- 执行后验证 ----------
-- 1) 空描述应为 0(或远小于执行前):
-- SELECT COUNT(*) FROM backend_api WHERE description IS NULL OR description = '';
-- 2) 抽查同步效果(每条应返回测试库同款描述):
SELECT pattern, http_method_id, description FROM backend_api
WHERE pattern IN ('/center-data/backend/user/get',
                  '/center-data/backend/showstart-bi-activity-detail/sales',
                  '/center-data/backend/ai-agents/conversations/{id}');
