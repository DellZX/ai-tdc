-- ============================================================================
-- 悬浮球功能点管理权限注册（在 center_data 库执行，幂等，可重复执行）
--
-- 注册权限码 ai-tdc:fab-manage（纯权限码，不绑定 API）：
--   backend_operation.name = 'ai-tdc:fab-manage'
--   → backend_auth (item_id=operation.id, type=2)
--   → backend_role_auth (role_id=1 admin)
--
-- 链路生效方式：admin 或被授予该权限码的用户登录后 authorities 含
-- ai-tdc:fab-manage，前端 access.hasAuthority 控制悬浮球「+」显隐，
-- 后端 FabActionController.requireManagePermission 校验写操作。
-- ============================================================================

-- 第 1 步：backend_operation 操作表（parent 指向 ai-tdc 根节点，纯权限码不绑 API）
INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT r.id, 'ai-tdc:fab-manage', 'AI-TDC 悬浮球功能点管理权限（动态增删改环形功能点）', NOW(), NOW()
FROM backend_operation r
WHERE r.name = 'ai-tdc'
  AND NOT EXISTS (
      SELECT 1 FROM backend_operation bo WHERE bo.name = 'ai-tdc:fab-manage'
  );

-- 第 2 步：backend_auth 权限挂点（type=2 操作）
INSERT INTO backend_auth (item_id, type)
SELECT bo.id, 2
FROM backend_operation bo
WHERE bo.name = 'ai-tdc:fab-manage'
  AND NOT EXISTS (
      SELECT 1 FROM backend_auth ba WHERE ba.item_id = bo.id AND ba.type = 2
  );

-- 第 3 步：backend_role_auth 绑定 admin 角色（role_id=1）
INSERT INTO backend_role_auth (role_id, auth_id)
SELECT 1, ba.id
FROM backend_auth ba
JOIN backend_operation bo ON bo.id = ba.item_id
WHERE bo.name = 'ai-tdc:fab-manage' AND ba.type = 2
  AND NOT EXISTS (
      SELECT 1 FROM backend_role_auth ra WHERE ra.role_id = 1 AND ra.auth_id = ba.id
  );

-- 验证：应返回 1 行 fab-manage 权限，且 admin 已绑定
SELECT bo.name AS operation_name, bo.description,
       (SELECT COUNT(1) FROM backend_role_auth ra
         JOIN backend_auth ba2 ON ba2.id = ra.auth_id
        WHERE ba2.item_id = bo.id AND ba2.type = 2 AND ra.role_id = 1) AS admin_bound
FROM backend_operation bo
WHERE bo.name = 'ai-tdc:fab-manage';
