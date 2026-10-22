-- backend_api.description 补全脚本(2026-09-15 撰写,2026-10-22 改为按 (pattern, http_method_id) 定位)
-- 范围:仅 description 为空的 115 条系统接口(center-data 用户/组/角色/菜单/操作/接口/权限管理、
--       子CP引入、营销KPI、平台榜单、重点艺人、歌曲数据日审核等)
-- 定位方式:WHERE pattern + http_method_id(线上库 id 与测试库不一致,禁止按 id);
--           唯一键 (pattern, http_method_id) 精确命中一行
-- 守卫:仅当当前 description 为空/NULL 才写入,不覆盖线上可能已有的人工描述;
--       已补过的行重跑时空跑,幂等
-- 依据:逐个阅读 center-data Controller 源码及 ai-tdc 静态工具中已精修的同接口描述撰写
-- 映射校验:转换时已用 backend_api_backup_20260915.csv 逐条核对 id->pattern 并反向
--           校验描述文本一致(115/115 通过)

-- ============ 用户管理 user（1-11）============
UPDATE backend_api SET description = '查询当前登录用户的详细信息（含用户名、邮箱、手机号、头像与访问令牌）' WHERE pattern = '/center-data/backend/user/get' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '分页查询后台用户列表，可按用户名筛选' WHERE pattern = '/center-data/backend/user/query' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量启用后台用户' WHERE pattern = '/center-data/backend/user/enabled-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量禁用后台用户' WHERE pattern = '/center-data/backend/user/disabled-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量删除后台用户' WHERE pattern = '/center-data/backend/user/remove-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定用户直接所属的用户组列表' WHERE pattern = '/center-data/backend/user/query-direct-group-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定用户直接关联的角色列表' WHERE pattern = '/center-data/backend/user/query-direct-role-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定用户直接关联的菜单列表' WHERE pattern = '/center-data/backend/user/query-direct-menu-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定用户直接关联的操作权限列表' WHERE pattern = '/center-data/backend/user/query-direct-operation-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '为指定用户分配用户组、角色、菜单与操作权限（全量覆盖式授权）' WHERE pattern = '/center-data/backend/user/auth' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '判断当前登录用户是否拥有指定角色' WHERE pattern = '/center-data/backend/user/has-role' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 用户组 group（12-20）============
UPDATE backend_api SET description = '按ID查询用户组详情' WHERE pattern = '/center-data/backend/group/get-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询用户组树形结构（含层级关系）' WHERE pattern = '/center-data/backend/group/query-tree' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量删除用户组及其关联关系' WHERE pattern = '/center-data/backend/group/remove-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增用户组（含父级、名称、描述）' WHERE pattern = '/center-data/backend/group/add' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID编辑用户组信息' WHERE pattern = '/center-data/backend/group/edit-by-id' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定用户组直接关联的角色列表' WHERE pattern = '/center-data/backend/group/query-direct-role-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定用户组直接关联的菜单列表' WHERE pattern = '/center-data/backend/group/query-direct-menu-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定用户组直接关联的操作权限列表' WHERE pattern = '/center-data/backend/group/query-direct-operation-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '为指定用户组分配角色、菜单与操作权限（全量覆盖式授权）' WHERE pattern = '/center-data/backend/group/auth' AND http_method_id = 3 AND (description IS NULL OR description = '');

-- ============ 角色 role（21-28）============
UPDATE backend_api SET description = '按ID查询角色详情' WHERE pattern = '/center-data/backend/role/get-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询角色树形结构（含层级关系）' WHERE pattern = '/center-data/backend/role/query-tree' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量删除角色及其关联关系' WHERE pattern = '/center-data/backend/role/remove-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增角色（含父级、名称）' WHERE pattern = '/center-data/backend/role/add' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID编辑角色信息' WHERE pattern = '/center-data/backend/role/edit-by-id' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定角色直接关联的菜单列表' WHERE pattern = '/center-data/backend/role/query-direct-menu-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定角色直接关联的操作权限列表' WHERE pattern = '/center-data/backend/role/query-direct-operation-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '为指定角色分配菜单与操作权限（全量覆盖式授权）' WHERE pattern = '/center-data/backend/role/auth' AND http_method_id = 3 AND (description IS NULL OR description = '');

-- ============ 菜单 menu（29-34）============
UPDATE backend_api SET description = '查询当前登录用户可见的菜单树（用于前端导航）' WHERE pattern = '/center-data/backend/menu/query-current-tree' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID查询菜单详情' WHERE pattern = '/center-data/backend/menu/get-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询全部菜单树形结构' WHERE pattern = '/center-data/backend/menu/query-tree' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量删除菜单及其关联关系' WHERE pattern = '/center-data/backend/menu/remove-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增菜单（含父级、名称）' WHERE pattern = '/center-data/backend/menu/add' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID编辑菜单信息' WHERE pattern = '/center-data/backend/menu/edit-by-id' AND http_method_id = 3 AND (description IS NULL OR description = '');

-- ============ 操作权限 operation（35-39）============
UPDATE backend_api SET description = '按ID查询操作权限详情' WHERE pattern = '/center-data/backend/operation/get-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询操作权限树形结构' WHERE pattern = '/center-data/backend/operation/query-tree' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量删除操作权限及其关联关系' WHERE pattern = '/center-data/backend/operation/remove-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增操作权限（含父级、名称）' WHERE pattern = '/center-data/backend/operation/add' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID编辑操作权限信息' WHERE pattern = '/center-data/backend/operation/edit-by-id' AND http_method_id = 3 AND (description IS NULL OR description = '');

-- ============ 接口管理 api（40-44, 99, 100）============
UPDATE backend_api SET description = '分页查询接口清单，可按URL路径与HTTP方法筛选' WHERE pattern = '/center-data/backend/api/query' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID数组批量删除接口记录' WHERE pattern = '/center-data/backend/api/remove-by-ids' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增接口记录（URL路径、HTTP方法、描述）' WHERE pattern = '/center-data/backend/api/add' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定接口关联的操作权限列表' WHERE pattern = '/center-data/backend/api/query-operation-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '为指定接口分配操作权限（全量覆盖式授权）' WHERE pattern = '/center-data/backend/api/auth' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按ID查询接口详情' WHERE pattern = '/center-data/backend/api/get-by-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询HTTP方法枚举字典（1=GET、2=HEAD、3=POST、4=PUT、5=PATCH、6=DELETE、7=OPTIONS）' WHERE pattern = '/center-data/backend/api/query-http-method' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 子CP引入管理 sub-cp-import-mgt（45-49）============
UPDATE backend_api SET description = '按年份与CP查询子CP引入管理列表' WHERE pattern = '/center-data/backend/sub-cp-import-mgt/query' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按CP与子CP查询引入管理详情' WHERE pattern = '/center-data/backend/sub-cp-import-mgt/get-by-cp-id-and-sub-cp-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按CP与子CP查询子CP基础信息' WHERE pattern = '/center-data/backend/sub-cp-import-mgt/get-sub-cp' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增子CP引入记录（级别、引入日期、部门类型、负责人）' WHERE pattern = '/center-data/backend/sub-cp-import-mgt' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询可指派的负责人用户列表' WHERE pattern = '/center-data/backend/sub-cp-import-mgt/query-user' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 引入CP播放数据 sub-cp-play-data（50-55）============
UPDATE backend_api SET description = '查询引入CP播放数据可用的渠道（SP）ID列表' WHERE pattern = '/center-data/backend/sub-cp-play-data/query-sp-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按月查询子CP播放量汇总（可按渠道、子CP、月份区间与引入月份区间筛选）' WHERE pattern = '/center-data/backend/sub-cp-play-data/query-mth-play-cnt' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '分页查询引入CP播放数据的CP维度明细' WHERE pattern = '/center-data/backend/sub-cp-play-data/query-cp-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '分页查询引入CP播放数据的歌曲维度明细' WHERE pattern = '/center-data/backend/sub-cp-play-data/query-track-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出引入CP播放数据的CP维度明细Excel' WHERE pattern = '/center-data/backend/sub-cp-play-data/export-cp-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出引入CP播放数据的歌曲维度明细Excel' WHERE pattern = '/center-data/backend/sub-cp-play-data/export-track-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 新歌营销KPI track-mkt-kpi/new（56-75）============
UPDATE backend_api SET description = '按年份查询新歌营销KPI数据列表（可按平台、歌曲名、部门筛选）' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-year-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '不限年份查询新歌营销KPI数据列表（平台整体统计口径）' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按年份查询新歌营销KPI完成度进度（含进度比例等汇总统计）' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-year-prog' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '不限年份查询新歌营销KPI完成度进度' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-prog' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出指定年份的新歌营销KPI数据Excel' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-year-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出新歌营销KPI数据Excel（不限年份）' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按年份查询单曲的新歌营销KPI详情' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-year-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询新歌营销歌曲的营销日期范围数量统计' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-mkt-date-range-cnt' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按idx序号查询新歌营销歌曲的单条KPI明细' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出指定年份的新歌营销单曲KPI详情Excel' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-year-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出新歌营销单曲KPI明细Excel' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/export-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按年份查询新歌营销KPI管理列表（可管理/编辑视图）' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-mgt' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id查询新歌营销KPI单条记录' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-by-asset-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id查询新歌营销基础信息（不含KPI指标）' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/get-track-mkt-by-asset-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id数组批量删除新歌营销KPI记录' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/remove-by-asset-id-arr' AND http_method_id = 6 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id编辑新歌营销KPI记录（平台曲目、营销日期、推广费用）' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/edit-by-asset-id' AND http_method_id = 4 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增新歌营销KPI记录' WHERE pattern = '/center-data/backend/track-mkt-kpi/new' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '上传新歌营销账号明细文件' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/upload-acct-detail' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '删除新歌营销账号明细' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/remove-acct-detail' AND http_method_id = 6 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询新歌营销账号明细列表' WHERE pattern = '/center-data/backend/track-mkt-kpi/new/query-acct-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 老歌营销KPI track-mkt-kpi/old（76-95）============
UPDATE backend_api SET description = '按年份查询老歌营销KPI数据列表（可按平台、歌曲名、部门筛选）' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-year-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '不限年份查询老歌营销KPI数据列表（平台整体统计口径）' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按年份查询老歌营销KPI完成度进度（含进度比例等汇总统计）' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-year-prog' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '不限年份查询老歌营销KPI完成度进度' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-prog' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出指定年份的老歌营销KPI数据Excel' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-year-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出老歌营销KPI数据Excel（不限年份）' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-data' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按年份查询单曲的老歌营销KPI详情' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-year-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询老歌营销歌曲的营销日期范围数量统计' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-mkt-date-range-cnt' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按idx序号查询老歌营销歌曲的单条KPI明细' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出指定年份的老歌营销单曲KPI详情Excel' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-year-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '导出老歌营销单曲KPI明细Excel' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/export-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按年份查询老歌营销KPI管理列表（可管理/编辑视图）' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-mgt' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id查询老歌营销KPI单条记录' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-by-asset-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id查询老歌营销基础信息（不含KPI指标）' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/get-track-mkt-by-asset-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id数组批量删除老歌营销KPI记录' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/remove-by-asset-id-arr' AND http_method_id = 6 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '按asset_id编辑老歌营销KPI记录（平台曲目、营销日期、推广费用）' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/edit-by-asset-id' AND http_method_id = 4 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '新增老歌营销KPI记录' WHERE pattern = '/center-data/backend/track-mkt-kpi/old' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '上传老歌营销账号明细文件' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/upload-acct-detail' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '删除老歌营销账号明细' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/remove-acct-detail' AND http_method_id = 6 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询老歌营销账号明细列表' WHERE pattern = '/center-data/backend/track-mkt-kpi/old/query-acct-detail' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 营销KPI通用（96-97）============
UPDATE backend_api SET description = '按asset_id与平台查询第三方歌曲信息' WHERE pattern = '/center-data/backend/track-mkt-kpi/query-third-track-by-asset-id-and-plat-id' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询营销KPI可用的部门下拉列表' WHERE pattern = '/center-data/backend/track-mkt-kpi/query-dept' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 鉴权 auth（98, 247, 248）============
UPDATE backend_api SET description = '查询当前登录用户拥有的权限标识集合' WHERE pattern = '/center-data/backend/auth/query' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定权限名称下的子权限列表' WHERE pattern = '/center-data/backend/auth/query-children' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定操作权限关联的接口列表' WHERE pattern = '/center-data/backend/auth/query-api' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 平台榜单 plat-chart（249-254）============
UPDATE backend_api SET description = '查询指定平台某天某榜单的歌曲详情列表（日榜）' WHERE pattern = '/center-data/backend/plat-chart/query-chart-detail-by-daily' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定平台某周某榜单的歌曲详情列表（周榜，周编号如2026-W31）' WHERE pattern = '/center-data/backend/plat-chart/query-chart-detail-by-weekly' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询QQ音乐某天某榜单的歌曲详情列表（QQ日榜，含排名变化等专属字段）' WHERE pattern = '/center-data/backend/plat-chart/query-qq-chart-detail-by-daily' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询QQ音乐某周某榜单的歌曲详情列表（QQ周榜，含排名变化等专属字段）' WHERE pattern = '/center-data/backend/plat-chart/query-qq-chart-detail-by-weekly' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定平台支持的榜单分类列表（如日榜/周榜/月榜）' WHERE pattern = '/center-data/backend/plat-chart/query-chart-distinction' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询指定平台某榜单分类下的榜单列表' WHERE pattern = '/center-data/backend/plat-chart/query-chart' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 重点艺人 artist-manager（345-346）============
UPDATE backend_api SET description = '查询艺人歌曲上榜概况汇总（可按平台与日期区间筛选，返回Top N摘要）' WHERE pattern = '/center-data/backend/artist-manager/detail/chart-ranking-summary' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '分页查询艺人热搜记录（可按平台与日期区间筛选）' WHERE pattern = '/center-data/backend/artist-manager/detail/hot-search' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 歌曲数据 dmh-track-data（402）============
UPDATE backend_api SET description = '查询歌曲数据工作台可用数据的最大日期' WHERE pattern = '/center-data/backend/dmh-track-data/workbench-date-meta' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============ 歌曲数据日审核 track-data-daily-audit（405-408）============
UPDATE backend_api SET description = '按使用日期查询歌曲数据日审核信息' WHERE pattern = '/center-data/backend/track-data-daily-audit/query-track-data-audit' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '提交歌曲数据日审核（按使用日期与审核类型）' WHERE pattern = '/center-data/backend/track-data-daily-audit/audit' AND http_method_id = 3 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询精准表（清洗后）歌曲数据的最大使用日期' WHERE pattern = '/center-data/backend/track-data-daily-audit/get-final-max-use-date' AND http_method_id = 1 AND (description IS NULL OR description = '');
UPDATE backend_api SET description = '查询全量表歌曲数据的最大使用日期' WHERE pattern = '/center-data/backend/track-data-daily-audit/get-all-max-use-date' AND http_method_id = 1 AND (description IS NULL OR description = '');

-- ============================================================================
-- 执行核对(改为按 pattern 定位后)
-- 执行前: 先数全库空描述基线
--   SELECT COUNT(*) FROM backend_api WHERE description IS NULL OR description = '';
-- 执行后: 本查询应返回 115(目标行描述全部非空);
--         再数一次空描述数, 与基线差值应为 115(线上空描述基线与测试库一致时)
-- ============================================================================
SELECT COUNT(*) AS filled_count
FROM backend_api
WHERE description IS NOT NULL AND description <> ''
  AND (pattern, http_method_id) IN (
    ('/center-data/backend/user/get', 1),
    ('/center-data/backend/user/query', 1),
    ('/center-data/backend/user/enabled-by-ids', 3),
    ('/center-data/backend/user/disabled-by-ids', 3),
    ('/center-data/backend/user/remove-by-ids', 3),
    ('/center-data/backend/user/query-direct-group-by-id', 1),
    ('/center-data/backend/user/query-direct-role-by-id', 1),
    ('/center-data/backend/user/query-direct-menu-by-id', 1),
    ('/center-data/backend/user/query-direct-operation-by-id', 1),
    ('/center-data/backend/user/auth', 3),
    ('/center-data/backend/user/has-role', 1),
    ('/center-data/backend/group/get-by-id', 1),
    ('/center-data/backend/group/query-tree', 1),
    ('/center-data/backend/group/remove-by-ids', 3),
    ('/center-data/backend/group/add', 3),
    ('/center-data/backend/group/edit-by-id', 3),
    ('/center-data/backend/group/query-direct-role-by-id', 1),
    ('/center-data/backend/group/query-direct-menu-by-id', 1),
    ('/center-data/backend/group/query-direct-operation-by-id', 1),
    ('/center-data/backend/group/auth', 3),
    ('/center-data/backend/role/get-by-id', 1),
    ('/center-data/backend/role/query-tree', 1),
    ('/center-data/backend/role/remove-by-ids', 3),
    ('/center-data/backend/role/add', 3),
    ('/center-data/backend/role/edit-by-id', 3),
    ('/center-data/backend/role/query-direct-menu-by-id', 1),
    ('/center-data/backend/role/query-direct-operation-by-id', 1),
    ('/center-data/backend/role/auth', 3),
    ('/center-data/backend/menu/query-current-tree', 1),
    ('/center-data/backend/menu/get-by-id', 1),
    ('/center-data/backend/menu/query-tree', 1),
    ('/center-data/backend/menu/remove-by-ids', 3),
    ('/center-data/backend/menu/add', 3),
    ('/center-data/backend/menu/edit-by-id', 3),
    ('/center-data/backend/operation/get-by-id', 1),
    ('/center-data/backend/operation/query-tree', 1),
    ('/center-data/backend/operation/remove-by-ids', 3),
    ('/center-data/backend/operation/add', 3),
    ('/center-data/backend/operation/edit-by-id', 3),
    ('/center-data/backend/api/query', 1),
    ('/center-data/backend/api/remove-by-ids', 3),
    ('/center-data/backend/api/add', 3),
    ('/center-data/backend/api/query-operation-by-id', 1),
    ('/center-data/backend/api/auth', 3),
    ('/center-data/backend/api/get-by-id', 1),
    ('/center-data/backend/api/query-http-method', 1),
    ('/center-data/backend/sub-cp-import-mgt/query', 1),
    ('/center-data/backend/sub-cp-import-mgt/get-by-cp-id-and-sub-cp-id', 1),
    ('/center-data/backend/sub-cp-import-mgt/get-sub-cp', 1),
    ('/center-data/backend/sub-cp-import-mgt', 3),
    ('/center-data/backend/sub-cp-import-mgt/query-user', 1),
    ('/center-data/backend/sub-cp-play-data/query-sp-id', 1),
    ('/center-data/backend/sub-cp-play-data/query-mth-play-cnt', 1),
    ('/center-data/backend/sub-cp-play-data/query-cp-detail', 1),
    ('/center-data/backend/sub-cp-play-data/query-track-detail', 1),
    ('/center-data/backend/sub-cp-play-data/export-cp-detail', 1),
    ('/center-data/backend/sub-cp-play-data/export-track-detail', 1),
    ('/center-data/backend/track-mkt-kpi/new/query-year-data', 1),
    ('/center-data/backend/track-mkt-kpi/new/query-data', 1),
    ('/center-data/backend/track-mkt-kpi/new/query-year-prog', 1),
    ('/center-data/backend/track-mkt-kpi/new/query-prog', 1),
    ('/center-data/backend/track-mkt-kpi/new/export-year-data', 1),
    ('/center-data/backend/track-mkt-kpi/new/export-data', 1),
    ('/center-data/backend/track-mkt-kpi/new/get-year-detail', 1),
    ('/center-data/backend/track-mkt-kpi/new/get-mkt-date-range-cnt', 1),
    ('/center-data/backend/track-mkt-kpi/new/get-detail', 1),
    ('/center-data/backend/track-mkt-kpi/new/export-year-detail', 1),
    ('/center-data/backend/track-mkt-kpi/new/export-detail', 1),
    ('/center-data/backend/track-mkt-kpi/new/query-mgt', 1),
    ('/center-data/backend/track-mkt-kpi/new/get-by-asset-id', 1),
    ('/center-data/backend/track-mkt-kpi/new/get-track-mkt-by-asset-id', 1),
    ('/center-data/backend/track-mkt-kpi/new/remove-by-asset-id-arr', 6),
    ('/center-data/backend/track-mkt-kpi/new/edit-by-asset-id', 4),
    ('/center-data/backend/track-mkt-kpi/new', 3),
    ('/center-data/backend/track-mkt-kpi/new/upload-acct-detail', 3),
    ('/center-data/backend/track-mkt-kpi/new/remove-acct-detail', 6),
    ('/center-data/backend/track-mkt-kpi/new/query-acct-detail', 1),
    ('/center-data/backend/track-mkt-kpi/old/query-year-data', 1),
    ('/center-data/backend/track-mkt-kpi/old/query-data', 1),
    ('/center-data/backend/track-mkt-kpi/old/query-year-prog', 1),
    ('/center-data/backend/track-mkt-kpi/old/query-prog', 1),
    ('/center-data/backend/track-mkt-kpi/old/export-year-data', 1),
    ('/center-data/backend/track-mkt-kpi/old/export-data', 1),
    ('/center-data/backend/track-mkt-kpi/old/get-year-detail', 1),
    ('/center-data/backend/track-mkt-kpi/old/get-mkt-date-range-cnt', 1),
    ('/center-data/backend/track-mkt-kpi/old/get-detail', 1),
    ('/center-data/backend/track-mkt-kpi/old/export-year-detail', 1),
    ('/center-data/backend/track-mkt-kpi/old/export-detail', 1),
    ('/center-data/backend/track-mkt-kpi/old/query-mgt', 1),
    ('/center-data/backend/track-mkt-kpi/old/get-by-asset-id', 1),
    ('/center-data/backend/track-mkt-kpi/old/get-track-mkt-by-asset-id', 1),
    ('/center-data/backend/track-mkt-kpi/old/remove-by-asset-id-arr', 6),
    ('/center-data/backend/track-mkt-kpi/old/edit-by-asset-id', 4),
    ('/center-data/backend/track-mkt-kpi/old', 3),
    ('/center-data/backend/track-mkt-kpi/old/upload-acct-detail', 3),
    ('/center-data/backend/track-mkt-kpi/old/remove-acct-detail', 6),
    ('/center-data/backend/track-mkt-kpi/old/query-acct-detail', 1),
    ('/center-data/backend/track-mkt-kpi/query-third-track-by-asset-id-and-plat-id', 1),
    ('/center-data/backend/track-mkt-kpi/query-dept', 1),
    ('/center-data/backend/auth/query', 1),
    ('/center-data/backend/auth/query-children', 1),
    ('/center-data/backend/auth/query-api', 1),
    ('/center-data/backend/plat-chart/query-chart-detail-by-daily', 1),
    ('/center-data/backend/plat-chart/query-chart-detail-by-weekly', 1),
    ('/center-data/backend/plat-chart/query-qq-chart-detail-by-daily', 1),
    ('/center-data/backend/plat-chart/query-qq-chart-detail-by-weekly', 1),
    ('/center-data/backend/plat-chart/query-chart-distinction', 1),
    ('/center-data/backend/plat-chart/query-chart', 1),
    ('/center-data/backend/artist-manager/detail/chart-ranking-summary', 1),
    ('/center-data/backend/artist-manager/detail/hot-search', 1),
    ('/center-data/backend/dmh-track-data/workbench-date-meta', 1),
    ('/center-data/backend/track-data-daily-audit/query-track-data-audit', 1),
    ('/center-data/backend/track-data-daily-audit/audit', 3),
    ('/center-data/backend/track-data-daily-audit/get-final-max-use-date', 1),
    ('/center-data/backend/track-data-daily-audit/get-all-max-use-date', 1)
  );
