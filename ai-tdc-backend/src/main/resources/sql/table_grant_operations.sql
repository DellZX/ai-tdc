-- ============================================================================
-- AI-TDC 表级授权运维脚本（直接连 PostgreSQL 执行，全部幂等、可重复跑）
-- 数据库: ai_tdc @ 10.10.101.17:5432
-- 执行方式: psql -h 10.10.101.17 -p 5432 -U admin -d ai_tdc -f 本文件
--           （或用 DBeaver 等工具选中要执行的段落运行）
--
-- 可见性口径: 用户可见表 = whitelisted=true 基线 ∪ 部门授权 ∪ 角色授权
--   即某表关闭「对AI开放」开关(whitelisted=false)后，仅被授权的部门/角色可见；
--   给某组/角色授权后，该组用户在 AI 检索中就能看到这张表。
--
-- 授权对象 id 到 MySQL center_data 库查:
--   部门: SELECT id, name FROM center_data.backend_group WHERE is_deleted = 0;
--   角色: SELECT id, name FROM center_data.backend_role ORDER BY id;   -- admin = 1
--
-- 注意: 授权/撤销后 60 秒内生效（可见性缓存 TTL），页面上立即操作会即时生效。
-- 创建日期: 2026-10-15
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1.【给某个部门授权全部表】把 123 换成目标部门 id，去掉行首 "-- " 后整段执行
--    幂等：重复执行不会产生重复授权行
-- ---------------------------------------------------------------------------
-- INSERT INTO ai_td_table_grant (database_name, table_name, grant_type, grant_id)
-- SELECT m.database_name, m.table_name, 'group', 123
-- FROM ai_td_table_meta m
-- ON CONFLICT (database_name, table_name, grant_type, grant_id) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 2.【给某个角色授权全部表】把 27 换成目标角色 id，去掉行首 "-- " 后整段执行
-- ---------------------------------------------------------------------------
-- INSERT INTO ai_td_table_grant (database_name, table_name, grant_type, grant_id)
-- SELECT m.database_name, m.table_name, 'role', 27
-- FROM ai_td_table_meta m
-- ON CONFLICT (database_name, table_name, grant_type, grant_id) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 3.【给某个部门/角色授权单张表】库名/表名/id 按需替换
-- ---------------------------------------------------------------------------
-- INSERT INTO ai_td_table_grant (database_name, table_name, grant_type, grant_id)
-- VALUES ('view_data', 'dmh_track_play_log_day_final', 'group', 123)
-- ON CONFLICT (database_name, table_name, grant_type, grant_id) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 4.【撤销授权】
-- ---------------------------------------------------------------------------
-- 撤销某部门的全部授权:
-- DELETE FROM ai_td_table_grant WHERE grant_type = 'group' AND grant_id = 123;
-- 撤销某角色的全部授权:
-- DELETE FROM ai_td_table_grant WHERE grant_type = 'role' AND grant_id = 27;
-- 撤销某张表的全部授权:
-- DELETE FROM ai_td_table_grant WHERE database_name = 'view_data' AND table_name = '表名';
-- 按授权记录 id 精确撤销（id 从下方查询 5 拿）:
-- DELETE FROM ai_td_table_grant WHERE id = 42;

-- ---------------------------------------------------------------------------
-- 5.【核对查询】
-- ---------------------------------------------------------------------------
-- 当前全部授权记录:
-- SELECT id, database_name, table_name, grant_type, grant_id, to_char(created_at, 'YYYY-MM-DD HH24:MI:SS') AS created_at
-- FROM ai_td_table_grant ORDER BY grant_type, grant_id, database_name, table_name;
-- 某角色可见哪些表（示例 admin=1）:
-- SELECT database_name, table_name FROM ai_td_table_grant
-- WHERE grant_type = 'role' AND grant_id = 1 ORDER BY 1, 2;

-- ---------------------------------------------------------------------------
-- 6. 已初始化的授权（幂等；新增表元数据后重跑本段即可为全部对象补齐新表）
--    部门 id 对照: 84=临时使用组；角色 id 对照: 1=admin
-- ---------------------------------------------------------------------------
-- 6.1 admin 角色（id=1）可见全部表
INSERT INTO ai_td_table_grant (database_name, table_name, grant_type, grant_id)
SELECT m.database_name, m.table_name, 'role', 1
FROM ai_td_table_meta m
ON CONFLICT (database_name, table_name, grant_type, grant_id) DO NOTHING;

-- 6.2 临时使用组（部门 id=84）可见全部表
INSERT INTO ai_td_table_grant (database_name, table_name, grant_type, grant_id)
SELECT m.database_name, m.table_name, 'group', 84
FROM ai_td_table_meta m
ON CONFLICT (database_name, table_name, grant_type, grant_id) DO NOTHING;
