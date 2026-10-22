-- ============================================================================
-- AI-TDC 菜单注册脚本（生产环境在 center_data 库执行，幂等，可重复执行）
--
-- 执行顺序（严格按步骤，同表 SQL 各只有一处）：
--   第 1 步  backend_menu       菜单表：在顶层「AI」目录（path=/ai）下插 6 个子菜单
--   第 2 步  backend_auth       权限挂点表：菜单必须写 auth 表（type=1）
--   第 3 步  backend_role_auth  角色绑定表：admin（role_id=1）绑定全部菜单权限
--   第 4 步  遗留清理：已删除的 scheduler（定时任务）菜单
--   第 5 步  验证查询
--
-- 菜单可见性链路（同接口权限链一致）：
--   backend_role_auth.auth_id → backend_auth.id (type=1)
--   → backend_auth.item_id → backend_menu.id
--   即 auth_id 指向 backend_auth.id（不是 menu.id！）。
--
-- 说明：
--   1) /ai/tdc/scheduler（定时任务）功能已删除（2026-09-23 确认代码不存在），
--      不初始化，历史脏数据在第 4 步清理
--   2) icon 存不带 Outlined 后缀的名称，前端 app.tsx 自动拼装
--   3) 后续给其他用户/角色授权时，在后台把对应 backend_auth 行绑到目标角色即可
-- ============================================================================

SET @ai_parent_id = (SELECT id FROM backend_menu WHERE name = 'AI' AND parent_id = 0 LIMIT 1);

-- ============================================================================
-- 第 1 步：backend_menu 菜单表（6 个子菜单，全项目仅此一处插入）
--   position 从 5 开始；8 号位留空属定时任务已删除
-- ============================================================================
INSERT INTO backend_menu (parent_id, name, path, icon, is_leaf, position, description)
SELECT @ai_parent_id, m.name, m.path, m.icon, 1, m.position, m.description
FROM (
    SELECT '智能对话'       AS name, '/ai/tdc/chat'       AS path, 'message'  AS icon, 5  AS position, 'AI-TDC 智能对话（流式问答/工具调用/知识库）' AS description UNION ALL
    SELECT '企业知识库',           '/ai/tdc/knowledge',   'book',    6,  'AI-TDC 企业知识库管理' UNION ALL
    SELECT '技能广场',             '/ai/tdc/skills',      'appstore', 7,  'AI-TDC Skill 社区与已安装技能管理' UNION ALL
    SELECT '每日自省',             '/ai/tdc/reflection',  'audit',   9,  'AI-TDC 每日自省报告与技能草稿审核' UNION ALL
    SELECT 'AI 数据库管理',        '/ai/tdc/db-manage',   'database', 10, 'AI-TDC 表元数据维护与向量重建' UNION ALL
    SELECT 'AI 工具管理',          '/ai/tdc/tool-manage', 'tool',    11, 'AI-TDC 工具注册中心：描述/关键词/参数说明维护与检索试跑'
) m
WHERE @ai_parent_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM backend_menu bm WHERE bm.path = m.path);

-- ============================================================================
-- 第 2 步：backend_auth 权限挂点表（菜单必须写 auth 表 type=1，否则无法授权）
-- ============================================================================
INSERT INTO backend_auth (item_id, type)
SELECT bm.id, 1
FROM backend_menu bm
WHERE bm.path IN ('/ai/tdc/chat', '/ai/tdc/knowledge', '/ai/tdc/skills',
                  '/ai/tdc/reflection', '/ai/tdc/db-manage', '/ai/tdc/tool-manage')
  AND NOT EXISTS (
      SELECT 1 FROM backend_auth ba WHERE ba.item_id = bm.id AND ba.type = 1
  );

-- ============================================================================
-- 第 3 步：backend_role_auth 角色绑定表（admin 绑全部菜单权限，auth_id → auth.id）
-- ============================================================================
INSERT INTO backend_role_auth (role_id, auth_id)
SELECT 1, ba.id
FROM backend_auth ba
JOIN backend_menu bm ON bm.id = ba.item_id
WHERE ba.type = 1
  AND bm.path IN ('/ai/tdc/chat', '/ai/tdc/knowledge', '/ai/tdc/skills',
                  '/ai/tdc/reflection', '/ai/tdc/db-manage', '/ai/tdc/tool-manage')
  AND NOT EXISTS (
      SELECT 1 FROM backend_role_auth ra
      WHERE ra.role_id = 1 AND ra.auth_id = ba.id
  );

-- ============================================================================
-- 第 4 步：遗留清理（幂等）：已删除的「定时任务」菜单连同 auth/角色绑定一并删除
-- ============================================================================
DELETE ra
FROM backend_role_auth ra
JOIN backend_auth ba ON ba.id = ra.auth_id AND ba.type = 1
JOIN backend_menu bm ON bm.id = ba.item_id
WHERE bm.path = '/ai/tdc/scheduler';

DELETE FROM backend_auth
WHERE item_id = (SELECT id FROM backend_menu WHERE path = '/ai/tdc/scheduler') AND type = 1;

DELETE FROM backend_menu WHERE path = '/ai/tdc/scheduler';

-- ============================================================================
-- 第 5 步：验证查询
--   期望：6 行 ai-tdc 子菜单 + 每行各有 1 条 type=1 auth + admin_bound=1
--   （parent 下若挂有其他业务菜单会一并查出，核对 path 前缀 /ai/tdc/ 即可）
-- ============================================================================
SELECT bm.id, bm.parent_id, bm.name, bm.path, bm.icon, bm.position,
       ba.id AS auth_id,
       (SELECT COUNT(*) FROM backend_role_auth ra
         WHERE ra.auth_id = ba.id AND ra.role_id = 1) AS admin_bound
FROM backend_menu bm
LEFT JOIN backend_auth ba ON ba.item_id = bm.id AND ba.type = 1
WHERE bm.parent_id = @ai_parent_id
ORDER BY bm.position;
