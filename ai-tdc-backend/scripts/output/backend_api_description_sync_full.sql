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

-- =====================================================================
-- 【2026-10-23 修订】71 行以下已按线上库实际状态重建(只读核对,本次未对线上做任何写操作):
--   · 原 633 条中剔除: 302 条线上描述已一致 / 24 条线上无此行(测试库才有) /
--     165 条线上已有合理或更优描述(保留线上现值,含 show-center、秀动BI、qishui 参数说明等);
--   · 保留 142 条: 131 条线上描述为空 + 11 条线上描述与接口语义不符
--     (artist-manager 3 / sentiment-dept 3 / quick-links POST 1 / activity-options 4,已经代码核对);
--   · 定位/幂等不变: WHERE pattern + http_method_id,匹配不到空跑无副作用;
--   · 线上 10 条 * 已修正(全库 *=0),pattern 依赖已满足,可直接从下行起执行。
-- =====================================================================

-- ---- /center-data/backend/artist-manager ----
UPDATE backend_api SET description = '艺人详情当前周评分', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/latest/scorecard' AND http_method_id = 1;
UPDATE backend_api SET description = '重点艺人获取专辑趋势详情', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/music-work-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '获取重点艺人演出', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-manager/detail/performances' AND http_method_id = 1;
-- ---- /center-data/backend/auth ----
UPDATE backend_api SET description = '查询当前登录用户拥有的权限标识集合', updated_at = NOW() WHERE pattern = '/center-data/backend/auth/query' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定操作权限关联的接口列表', updated_at = NOW() WHERE pattern = '/center-data/backend/auth/query-api' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定权限名称下的子权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/auth/query-children' AND http_method_id = 1;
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
UPDATE backend_api SET description = '新增当前用户快捷入口', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links' AND http_method_id = 3;
-- ---- /center-data/backend/menu ----
UPDATE backend_api SET description = '新增菜单（含父级、名称）', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/add' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID编辑菜单信息', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/edit-by-id' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID查询菜单详情', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/get-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询当前登录用户可见的菜单树（用于前端导航）', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/query-current-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '查询全部菜单树形结构', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/query-tree' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除菜单及其关联关系', updated_at = NOW() WHERE pattern = '/center-data/backend/menu/remove-by-ids' AND http_method_id = 3;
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
UPDATE backend_api SET description = '查询监控歌曲在日期区间内的榜单数据', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/charts' AND http_method_id = 1;
UPDATE backend_api SET description = '歌曲监控榜单导出', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/charts/export' AND http_method_id = 1;
UPDATE backend_api SET description = '查询监控歌曲在指定平台歌曲与日期的数据', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/data' AND http_method_id = 1;
UPDATE backend_api SET description = '查询单个监控歌曲详情', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询监控歌曲列表（可按关键词与状态筛选）', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/list' AND http_method_id = 1;
UPDATE backend_api SET description = '解析歌曲链接（识别平台与歌曲信息）', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/parse' AND http_method_id = 3;
UPDATE backend_api SET description = '新增监控歌曲', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/save' AND http_method_id = 3;
UPDATE backend_api SET description = '修改监控歌曲状态', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/status' AND http_method_id = 3;
UPDATE backend_api SET description = '触发监控歌曲爬虫数据同步', updated_at = NOW() WHERE pattern = '/center-data/backend/promote-tracks/sync-crawlers' AND http_method_id = 3;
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
-- ---- /center-data/backend/showstart-operation ----
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：consign', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/activity-options' AND http_method_id = 1;
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：service-fee', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/activity-options' AND http_method_id = 1;
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：standby', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/activity-options' AND http_method_id = 1;
UPDATE backend_api SET description = '演出名称搜索及已选演出回填：watch-together', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/activity-options' AND http_method_id = 1;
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
UPDATE backend_api SET description = '公司榜单分页列表（按平台、榜单、关键词与日期区间筛选）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/company/list' AND http_method_id = 1;
UPDATE backend_api SET description = '公司榜单筛选项（榜单选项，按日期区间）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/company/options' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定公司的上榜歌曲分页列表', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/company/tracks' AND http_method_id = 1;
UPDATE backend_api SET description = '平台榜单导出', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/export' AND http_method_id = 1;
UPDATE backend_api SET description = '平台榜单歌曲分页列表（按平台、榜单、日期区间筛选，可仅看太合歌曲）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/list' AND http_method_id = 1;
UPDATE backend_api SET description = '平台榜单覆盖的平台列表（按日期区间）', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/platforms' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定歌曲在平台榜单上的趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/platform-charts/trend' AND http_method_id = 1;
UPDATE backend_api SET description = 'QQ歌单分析查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/playlist/artists' AND http_method_id = 1;
UPDATE backend_api SET description = 'QQ歌单分析查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/playlist/tracks' AND http_method_id = 1;
UPDATE backend_api SET description = 'TME曲库导出', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/tme-catalog/export' AND http_method_id = 3;
UPDATE backend_api SET description = 'TME曲库查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/tme-catalog/search' AND http_method_id = 3;
UPDATE backend_api SET description = 'TME趋势查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/tme-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '网易趋势查询', updated_at = NOW() WHERE pattern = '/center-data/backend/track-tools/wy-trend' AND http_method_id = 1;
-- ---- /center-data/backend/user ----
UPDATE backend_api SET description = '为指定用户分配用户组、角色、菜单与操作权限（全量覆盖式授权）', updated_at = NOW() WHERE pattern = '/center-data/backend/user/auth' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID数组批量禁用后台用户', updated_at = NOW() WHERE pattern = '/center-data/backend/user/disabled-by-ids' AND http_method_id = 3;
UPDATE backend_api SET description = '按ID数组批量启用后台用户', updated_at = NOW() WHERE pattern = '/center-data/backend/user/enabled-by-ids' AND http_method_id = 3;
UPDATE backend_api SET description = '查询当前登录用户的详细信息（含用户名、邮箱、手机号、头像与访问令牌）', updated_at = NOW() WHERE pattern = '/center-data/backend/user/get' AND http_method_id = 1;
UPDATE backend_api SET description = '判断当前登录用户是否拥有指定角色', updated_at = NOW() WHERE pattern = '/center-data/backend/user/has-role' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询后台用户列表，可按用户名筛选', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接所属的用户组列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-group-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接关联的菜单列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-menu-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接关联的操作权限列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-operation-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定用户直接关联的角色列表', updated_at = NOW() WHERE pattern = '/center-data/backend/user/query-direct-role-by-id' AND http_method_id = 1;
UPDATE backend_api SET description = '按ID数组批量删除后台用户', updated_at = NOW() WHERE pattern = '/center-data/backend/user/remove-by-ids' AND http_method_id = 3;

-- =====================================================================
-- 【2026-10-23 二次修订】线上 backend_api id 511-612 复查(只读核对,未写线上):
--   142 条段已于当日在线上执行完毕(id 511-612 中 #531-534、#587-612 已是新值);
--   本段修 72 条语义不清晰描述(线上均有值但为通用戳,上轮被判"线上现值更优"有误):
--   · 50 条秀动通用戳(#511-530 BI / #535-564 运营):「秀动原生页面只读接口 xxx」
--     /「秀动运营 consign trend」URL 尾段拼接,测试库同为通用戳,无法搬运,
--     已由子代理逐个读 ShowstartBi*/ShowstartOperation* Controller 核对后重写;
--   · 20 条 artist-tools 同戳(#566-585):「艺人采集查询」×4 等批量共用,
--     已读 ArtistToolsHeat/ArtistCrawler/ArtistFans/TaiheLabel Controller 重写;
--   · 1 条 dmh-track(#565):直接采用测试库更优描述;
--   · #587-612、#531-534 线上已是精确值,不重复覆盖;
--   定位/幂等不变: WHERE pattern + http_method_id,匹配不到空跑无副作用。
-- =====================================================================

-- ---- /center-data/backend/artist-tools ----
UPDATE backend_api SET description = '分页查询网易云音乐艺人热度指数列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/list' AND http_method_id = 1;
UPDATE backend_api SET description = '查询网易云音乐艺人热度逐日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '批量查询网易云音乐艺人播放数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/play-data' AND http_method_id = 1;
UPDATE backend_api SET description = '导出网易云音乐艺人热度趋势表格', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/netease-heat/export' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询艺人数据采集任务列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/list' AND http_method_id = 1;
UPDATE backend_api SET description = '查询艺人数据采集任务详情', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '查询艺人采集任务批次结果数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/data' AND http_method_id = 1;
UPDATE backend_api SET description = '校验艺人采集任务是否重复创建', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/duplicate' AND http_method_id = 1;
UPDATE backend_api SET description = '新建艺人数据采集任务', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/save' AND http_method_id = 3;
UPDATE backend_api SET description = '重跑指定艺人数据采集任务', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/rerun' AND http_method_id = 3;
UPDATE backend_api SET description = '修改艺人采集任务采集频率', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/crawler/frequency' AND http_method_id = 3;
UPDATE backend_api SET description = '分页查询艺人粉丝数据列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/list' AND http_method_id = 3;
UPDATE backend_api SET description = '导出艺人粉丝数据表格', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/export' AND http_method_id = 3;
UPDATE backend_api SET description = '查询艺人粉丝详情', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/detail' AND http_method_id = 1;
UPDATE backend_api SET description = '查询指定粉丝收藏歌曲列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/favorite-songs' AND http_method_id = 1;
UPDATE backend_api SET description = '保存艺人粉丝补充信息（等级与联系方式）', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/fans/save' AND http_method_id = 3;
UPDATE backend_api SET description = '查询太合厂牌列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/list' AND http_method_id = 1;
UPDATE backend_api SET description = '查询太合厂牌数据总览', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/overview' AND http_method_id = 1;
UPDATE backend_api SET description = '查询太合厂牌播放汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/play-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '查询太合厂牌播放艺人列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/play-artists' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询太合厂牌播放歌曲列表', updated_at = NOW() WHERE pattern = '/center-data/backend/artist-tools/labels/play-tracks' AND http_method_id = 1;
-- ---- /center-data/backend/lab-dmh-data/dmh-track ----
UPDATE backend_api SET description = 'DMH曲库歌曲查询（附分发记录），用于TME/网易/汽水版权歌曲比对', updated_at = NOW() WHERE pattern = '/center-data/backend/lab-dmh-data/dmh-track/list' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-audience ----
UPDATE backend_api SET description = '分页查询秀动BI观众用户列表（支持场次艺人城市筛选）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/users' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI多场次观众重合汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/activity-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询秀动BI指定场次观众用户列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/activity-users' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI多艺人粉丝重合人数', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-audience/fans' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-behavior ----
UPDATE backend_api SET description = '分页查询秀动BI埋点事件明细列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/events' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI埋点事件量逐日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI埋点事件来源渠道分布', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/sources' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI埋点事件分组统计数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/groups' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI埋点事件筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/event-options' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI埋点版本筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-behavior/versions' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-discovery ----
UPDATE backend_api SET description = '分页查询秀动BI艺人首秀列表（含场次总数）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/first-stage' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI发现模块筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/options' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI艺人曲风标签占比', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/style' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI艺人歌曲节拍（BPM）分布', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-discovery/bpm' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-bi-search ----
UPDATE backend_api SET description = '分页查询秀动BI搜索关键词列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/keywords' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI搜索量逐日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI各关键词逐日搜索趋势对比', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/keyword-trends' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI搜索用户地域分布', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/geography' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI搜索用户画像分布', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/demographics' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动BI指定关键词热搜数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-bi-search/hot-keys' AND http_method_id = 1;
-- ---- /center-data/backend/showstart-operation ----
UPDATE backend_api SET description = '查询秀动运营年度大盘数据（支持按年汇总）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/annual/data' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营年度大盘筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/annual/options' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询秀动运营代投活动列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营代投汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营代投逐日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '导出秀动运营代投数据表格', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/consign/export' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营曝光投放分组占比数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/investment' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营曝光转化明细报告', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/details' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营曝光订单转化汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/orders' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营曝光订单逐日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/order-trend' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营曝光活动类型筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/exposure/options' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营服务费汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营服务费区间趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询秀动运营服务费明细列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/details' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营服务费筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/service-fee/options' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询秀动运营预订活动列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营预订汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营预订成功与取消积分汇总', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/points' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营预订转化漏斗数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/pre-order/funnel' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询秀动运营候补活动列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营候补汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营候补逐日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '导出秀动运营候补数据表格', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/standby/export' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营场地地图分布数据（含票房）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/venue-map/data' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营场地地图筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/venue-map/options' AND http_method_id = 1;
UPDATE backend_api SET description = '分页查询秀动运营一起看活动列表', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/activities' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营一起看汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/summary' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营一起看逐日趋势', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/trend' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营一起观演行为汇总数据', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/behavior-summary' AND http_method_id = 1;
UPDATE backend_api SET description = '查询秀动运营一起看版本筛选项（下拉选项）', updated_at = NOW() WHERE pattern = '/center-data/backend/showstart-operation/watch-together/versions' AND http_method_id = 1;
