-- ============================================================================
-- AI-TDC 自定义看板 菜单注册脚本（center_data 库执行，幂等，可重复执行）
--
-- 执行顺序：
--   第 1 步  backend_menu       菜单表：「AI」目录下插「我的看板」子菜单
--   第 2 步  backend_auth       权限挂点表（type=1，菜单必须写 auth 表）
--   第 3 步  backend_role_auth  admin（role_id=1）绑定菜单权限
--   第 4 步  验证查询
--
-- 说明：
--   1) 看板功能全公司登录用户均可使用（搭建无独立权限点，数据权限在
--      卡片执行链路内按表授权/接口权限实时校验）；菜单可见性仍走角色
--      绑定，其他用户/角色的菜单可见授权由管理员在后台按需绑定
--   2) 后端接口均在 /ai-tdc/dashboard/** 前缀下，ai-tdc SecurityConfig
--      对 /ai-tdc/** 登录即放行，无需注册 backend_api/operation
--   3) 详情路由 /ai/tdc/dashboard/:id 为隐藏路由，复用本菜单权限
-- ============================================================================

SET @ai_parent_id = (SELECT id FROM backend_menu WHERE name = 'AI' AND parent_id = 0 LIMIT 1);

-- 第 1 步：backend_menu 菜单表
INSERT INTO backend_menu (parent_id, name, path, icon, is_leaf, position, description)
SELECT @ai_parent_id, '我的看板', '/ai/tdc/dashboard', 'dashboard', 1, 12,
       'AI-TDC 自定义看板：与 AI 对话搭建个人数据看板（全员可搭，分享按创建者权限执行）'
WHERE @ai_parent_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM backend_menu bm WHERE bm.path = '/ai/tdc/dashboard');

-- 第 2 步：backend_auth 权限挂点表（type=1）
INSERT INTO backend_auth (item_id, type)
SELECT bm.id, 1
FROM backend_menu bm
WHERE bm.path = '/ai/tdc/dashboard'
  AND NOT EXISTS (
      SELECT 1 FROM backend_auth ba WHERE ba.item_id = bm.id AND ba.type = 1
  );

-- 第 3 步：backend_role_auth admin 绑定（auth_id → backend_auth.id）
INSERT INTO backend_role_auth (role_id, auth_id)
SELECT 1, ba.id
FROM backend_auth ba
JOIN backend_menu bm ON bm.id = ba.item_id
WHERE ba.type = 1
  AND bm.path = '/ai/tdc/dashboard'
  AND NOT EXISTS (
      SELECT 1 FROM backend_role_auth ra
      WHERE ra.role_id = 1 AND ra.auth_id = ba.id
  );

-- 第 4 步：验证查询（应返回 1 行，admin_bound=1）
SELECT bm.id AS menu_id, bm.name, bm.path,
       EXISTS (SELECT 1 FROM backend_role_auth ra
               JOIN backend_auth ba ON ba.id = ra.auth_id AND ba.type = 1
               WHERE ba.item_id = bm.id AND ra.role_id = 1) AS admin_bound
FROM backend_menu bm
WHERE bm.path = '/ai/tdc/dashboard';
