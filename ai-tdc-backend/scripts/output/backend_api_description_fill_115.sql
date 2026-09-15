-- backend_api.description 补全脚本（2026-09-15）
-- 范围：仅 description 为空的 115 条（id 1-100, 247-254, 345-346, 402, 405-408）
-- 依据：逐个阅读 center-data Controller 源码（BackendUser/Group/Role/Menu/Operation/Api/AuthController、
--       SubCpImportMgt/SubCpPlayData/TrackMktKpi/PlatChart/ArtistManager/DmhTrackData/TrackDataDailyAudit Controller）
--       及 ai-tdc 静态工具（ChartTools/TrackMktKpiTools）中已精修的同接口描述撰写
-- 已有描述的 407 条短描述行不覆盖
-- 备份：backend_api_backup_20260915.csv（全表 574 行，执行前导出）

-- ============ 用户管理 user（1-11）============
UPDATE backend_api SET description = '查询当前登录用户的详细信息（含用户名、邮箱、手机号、头像与访问令牌）' WHERE id = 1;
UPDATE backend_api SET description = '分页查询后台用户列表，可按用户名筛选' WHERE id = 2;
UPDATE backend_api SET description = '按ID数组批量启用后台用户' WHERE id = 3;
UPDATE backend_api SET description = '按ID数组批量禁用后台用户' WHERE id = 4;
UPDATE backend_api SET description = '按ID数组批量删除后台用户' WHERE id = 5;
UPDATE backend_api SET description = '查询指定用户直接所属的用户组列表' WHERE id = 6;
UPDATE backend_api SET description = '查询指定用户直接关联的角色列表' WHERE id = 7;
UPDATE backend_api SET description = '查询指定用户直接关联的菜单列表' WHERE id = 8;
UPDATE backend_api SET description = '查询指定用户直接关联的操作权限列表' WHERE id = 9;
UPDATE backend_api SET description = '为指定用户分配用户组、角色、菜单与操作权限（全量覆盖式授权）' WHERE id = 10;
UPDATE backend_api SET description = '判断当前登录用户是否拥有指定角色' WHERE id = 11;

-- ============ 用户组 group（12-20）============
UPDATE backend_api SET description = '按ID查询用户组详情' WHERE id = 12;
UPDATE backend_api SET description = '查询用户组树形结构（含层级关系）' WHERE id = 13;
UPDATE backend_api SET description = '按ID数组批量删除用户组及其关联关系' WHERE id = 14;
UPDATE backend_api SET description = '新增用户组（含父级、名称、描述）' WHERE id = 15;
UPDATE backend_api SET description = '按ID编辑用户组信息' WHERE id = 16;
UPDATE backend_api SET description = '查询指定用户组直接关联的角色列表' WHERE id = 17;
UPDATE backend_api SET description = '查询指定用户组直接关联的菜单列表' WHERE id = 18;
UPDATE backend_api SET description = '查询指定用户组直接关联的操作权限列表' WHERE id = 19;
UPDATE backend_api SET description = '为指定用户组分配角色、菜单与操作权限（全量覆盖式授权）' WHERE id = 20;

-- ============ 角色 role（21-28）============
UPDATE backend_api SET description = '按ID查询角色详情' WHERE id = 21;
UPDATE backend_api SET description = '查询角色树形结构（含层级关系）' WHERE id = 22;
UPDATE backend_api SET description = '按ID数组批量删除角色及其关联关系' WHERE id = 23;
UPDATE backend_api SET description = '新增角色（含父级、名称）' WHERE id = 24;
UPDATE backend_api SET description = '按ID编辑角色信息' WHERE id = 25;
UPDATE backend_api SET description = '查询指定角色直接关联的菜单列表' WHERE id = 26;
UPDATE backend_api SET description = '查询指定角色直接关联的操作权限列表' WHERE id = 27;
UPDATE backend_api SET description = '为指定角色分配菜单与操作权限（全量覆盖式授权）' WHERE id = 28;

-- ============ 菜单 menu（29-34）============
UPDATE backend_api SET description = '查询当前登录用户可见的菜单树（用于前端导航）' WHERE id = 29;
UPDATE backend_api SET description = '按ID查询菜单详情' WHERE id = 30;
UPDATE backend_api SET description = '查询全部菜单树形结构' WHERE id = 31;
UPDATE backend_api SET description = '按ID数组批量删除菜单及其关联关系' WHERE id = 32;
UPDATE backend_api SET description = '新增菜单（含父级、名称）' WHERE id = 33;
UPDATE backend_api SET description = '按ID编辑菜单信息' WHERE id = 34;

-- ============ 操作权限 operation（35-39）============
UPDATE backend_api SET description = '按ID查询操作权限详情' WHERE id = 35;
UPDATE backend_api SET description = '查询操作权限树形结构' WHERE id = 36;
UPDATE backend_api SET description = '按ID数组批量删除操作权限及其关联关系' WHERE id = 37;
UPDATE backend_api SET description = '新增操作权限（含父级、名称）' WHERE id = 38;
UPDATE backend_api SET description = '按ID编辑操作权限信息' WHERE id = 39;

-- ============ 接口管理 api（40-44, 99, 100）============
UPDATE backend_api SET description = '分页查询接口清单，可按URL路径与HTTP方法筛选' WHERE id = 40;
UPDATE backend_api SET description = '按ID数组批量删除接口记录' WHERE id = 41;
UPDATE backend_api SET description = '新增接口记录（URL路径、HTTP方法、描述）' WHERE id = 42;
UPDATE backend_api SET description = '查询指定接口关联的操作权限列表' WHERE id = 43;
UPDATE backend_api SET description = '为指定接口分配操作权限（全量覆盖式授权）' WHERE id = 44;
UPDATE backend_api SET description = '按ID查询接口详情' WHERE id = 99;
UPDATE backend_api SET description = '查询HTTP方法枚举字典（1=GET、2=HEAD、3=POST、4=PUT、5=PATCH、6=DELETE、7=OPTIONS）' WHERE id = 100;

-- ============ 子CP引入管理 sub-cp-import-mgt（45-49）============
UPDATE backend_api SET description = '按年份与CP查询子CP引入管理列表' WHERE id = 45;
UPDATE backend_api SET description = '按CP与子CP查询引入管理详情' WHERE id = 46;
UPDATE backend_api SET description = '按CP与子CP查询子CP基础信息' WHERE id = 47;
UPDATE backend_api SET description = '新增子CP引入记录（级别、引入日期、部门类型、负责人）' WHERE id = 48;
UPDATE backend_api SET description = '查询可指派的负责人用户列表' WHERE id = 49;

-- ============ 引入CP播放数据 sub-cp-play-data（50-55）============
UPDATE backend_api SET description = '查询引入CP播放数据可用的渠道（SP）ID列表' WHERE id = 50;
UPDATE backend_api SET description = '按月查询子CP播放量汇总（可按渠道、子CP、月份区间与引入月份区间筛选）' WHERE id = 51;
UPDATE backend_api SET description = '分页查询引入CP播放数据的CP维度明细' WHERE id = 52;
UPDATE backend_api SET description = '分页查询引入CP播放数据的歌曲维度明细' WHERE id = 53;
UPDATE backend_api SET description = '导出引入CP播放数据的CP维度明细Excel' WHERE id = 54;
UPDATE backend_api SET description = '导出引入CP播放数据的歌曲维度明细Excel' WHERE id = 55;

-- ============ 新歌营销KPI track-mkt-kpi/new（56-75）============
UPDATE backend_api SET description = '按年份查询新歌营销KPI数据列表（可按平台、歌曲名、部门筛选）' WHERE id = 56;
UPDATE backend_api SET description = '不限年份查询新歌营销KPI数据列表（平台整体统计口径）' WHERE id = 57;
UPDATE backend_api SET description = '按年份查询新歌营销KPI完成度进度（含进度比例等汇总统计）' WHERE id = 58;
UPDATE backend_api SET description = '不限年份查询新歌营销KPI完成度进度' WHERE id = 59;
UPDATE backend_api SET description = '导出指定年份的新歌营销KPI数据Excel' WHERE id = 60;
UPDATE backend_api SET description = '导出新歌营销KPI数据Excel（不限年份）' WHERE id = 61;
UPDATE backend_api SET description = '按年份查询单曲的新歌营销KPI详情' WHERE id = 62;
UPDATE backend_api SET description = '查询新歌营销歌曲的营销日期范围数量统计' WHERE id = 63;
UPDATE backend_api SET description = '按idx序号查询新歌营销歌曲的单条KPI明细' WHERE id = 64;
UPDATE backend_api SET description = '导出指定年份的新歌营销单曲KPI详情Excel' WHERE id = 65;
UPDATE backend_api SET description = '导出新歌营销单曲KPI明细Excel' WHERE id = 66;
UPDATE backend_api SET description = '按年份查询新歌营销KPI管理列表（可管理/编辑视图）' WHERE id = 67;
UPDATE backend_api SET description = '按asset_id查询新歌营销KPI单条记录' WHERE id = 68;
UPDATE backend_api SET description = '按asset_id查询新歌营销基础信息（不含KPI指标）' WHERE id = 69;
UPDATE backend_api SET description = '按asset_id数组批量删除新歌营销KPI记录' WHERE id = 70;
UPDATE backend_api SET description = '按asset_id编辑新歌营销KPI记录（平台曲目、营销日期、推广费用）' WHERE id = 71;
UPDATE backend_api SET description = '新增新歌营销KPI记录' WHERE id = 72;
UPDATE backend_api SET description = '上传新歌营销账号明细文件' WHERE id = 73;
UPDATE backend_api SET description = '删除新歌营销账号明细' WHERE id = 74;
UPDATE backend_api SET description = '查询新歌营销账号明细列表' WHERE id = 75;

-- ============ 老歌营销KPI track-mkt-kpi/old（76-95）============
UPDATE backend_api SET description = '按年份查询老歌营销KPI数据列表（可按平台、歌曲名、部门筛选）' WHERE id = 76;
UPDATE backend_api SET description = '不限年份查询老歌营销KPI数据列表（平台整体统计口径）' WHERE id = 77;
UPDATE backend_api SET description = '按年份查询老歌营销KPI完成度进度（含进度比例等汇总统计）' WHERE id = 78;
UPDATE backend_api SET description = '不限年份查询老歌营销KPI完成度进度' WHERE id = 79;
UPDATE backend_api SET description = '导出指定年份的老歌营销KPI数据Excel' WHERE id = 80;
UPDATE backend_api SET description = '导出老歌营销KPI数据Excel（不限年份）' WHERE id = 81;
UPDATE backend_api SET description = '按年份查询单曲的老歌营销KPI详情' WHERE id = 82;
UPDATE backend_api SET description = '查询老歌营销歌曲的营销日期范围数量统计' WHERE id = 83;
UPDATE backend_api SET description = '按idx序号查询老歌营销歌曲的单条KPI明细' WHERE id = 84;
UPDATE backend_api SET description = '导出指定年份的老歌营销单曲KPI详情Excel' WHERE id = 85;
UPDATE backend_api SET description = '导出老歌营销单曲KPI明细Excel' WHERE id = 86;
UPDATE backend_api SET description = '按年份查询老歌营销KPI管理列表（可管理/编辑视图）' WHERE id = 87;
UPDATE backend_api SET description = '按asset_id查询老歌营销KPI单条记录' WHERE id = 88;
UPDATE backend_api SET description = '按asset_id查询老歌营销基础信息（不含KPI指标）' WHERE id = 89;
UPDATE backend_api SET description = '按asset_id数组批量删除老歌营销KPI记录' WHERE id = 90;
UPDATE backend_api SET description = '按asset_id编辑老歌营销KPI记录（平台曲目、营销日期、推广费用）' WHERE id = 91;
UPDATE backend_api SET description = '新增老歌营销KPI记录' WHERE id = 92;
UPDATE backend_api SET description = '上传老歌营销账号明细文件' WHERE id = 93;
UPDATE backend_api SET description = '删除老歌营销账号明细' WHERE id = 94;
UPDATE backend_api SET description = '查询老歌营销账号明细列表' WHERE id = 95;

-- ============ 营销KPI通用（96-97）============
UPDATE backend_api SET description = '按asset_id与平台查询第三方歌曲信息' WHERE id = 96;
UPDATE backend_api SET description = '查询营销KPI可用的部门下拉列表' WHERE id = 97;

-- ============ 鉴权 auth（98, 247, 248）============
UPDATE backend_api SET description = '查询当前登录用户拥有的权限标识集合' WHERE id = 98;
UPDATE backend_api SET description = '查询指定权限名称下的子权限列表' WHERE id = 247;
UPDATE backend_api SET description = '查询指定操作权限关联的接口列表' WHERE id = 248;

-- ============ 平台榜单 plat-chart（249-254）============
UPDATE backend_api SET description = '查询指定平台某天某榜单的歌曲详情列表（日榜）' WHERE id = 249;
UPDATE backend_api SET description = '查询指定平台某周某榜单的歌曲详情列表（周榜，周编号如2026-W31）' WHERE id = 250;
UPDATE backend_api SET description = '查询QQ音乐某天某榜单的歌曲详情列表（QQ日榜，含排名变化等专属字段）' WHERE id = 251;
UPDATE backend_api SET description = '查询QQ音乐某周某榜单的歌曲详情列表（QQ周榜，含排名变化等专属字段）' WHERE id = 252;
UPDATE backend_api SET description = '查询指定平台支持的榜单分类列表（如日榜/周榜/月榜）' WHERE id = 253;
UPDATE backend_api SET description = '查询指定平台某榜单分类下的榜单列表' WHERE id = 254;

-- ============ 重点艺人 artist-manager（345-346）============
UPDATE backend_api SET description = '查询艺人歌曲上榜概况汇总（可按平台与日期区间筛选，返回Top N摘要）' WHERE id = 345;
UPDATE backend_api SET description = '分页查询艺人热搜记录（可按平台与日期区间筛选）' WHERE id = 346;

-- ============ 歌曲数据 dmh-track-data（402）============
UPDATE backend_api SET description = '查询歌曲数据工作台可用数据的最大日期' WHERE id = 402;

-- ============ 歌曲数据日审核 track-data-daily-audit（405-408）============
UPDATE backend_api SET description = '按使用日期查询歌曲数据日审核信息' WHERE id = 405;
UPDATE backend_api SET description = '提交歌曲数据日审核（按使用日期与审核类型）' WHERE id = 406;
UPDATE backend_api SET description = '查询精准表（清洗后）歌曲数据的最大使用日期' WHERE id = 407;
UPDATE backend_api SET description = '查询全量表歌曲数据的最大使用日期' WHERE id = 408;
