-- ============================================================================
-- AI-TDC API 权限注册脚本（生产环境在 center_data 库执行，幂等，可重复执行）
--
-- 执行顺序（严格按步骤，同表 SQL 各只有一处，无散落）：
--   第 0 步  遗留数据清理（music 下线 / 通配符 API / scheduler 已删模块 / workflow 已删接口）
--   第 1 步  backend_operation        操作表：根节点 + 15 个模块（含 2 个纯权限码）
--   第 2 步  backend_api              接口表：全部 103 个接口一次性插入
--   第 3 步  backend_auth             权限挂点表：operation 需要（type=2），API 不需要
--   第 4 步  backend_api_operation    接口-操作关联表：按 URL 前缀一次刷全
--   第 5 步  backend_role_auth        角色绑定表：admin 绑全部 + 清理误绑
--   第 6 步  验证查询
--
-- 鉴权链路（为什么第 3 步必须有）：
--   请求匹配 backend_api.pattern → 经 backend_api_operation 找到 operation
--   → 用户 authorities 来源：backend_role_auth.auth_id → backend_auth.id (type=2)
--     → backend_auth.item_id → backend_operation → 叶子操作名 = authority
--   即 auth_id 必须指向 backend_auth.id（不是 operation.id！），
--   backend_auth 里没有 type=2 行，任何角色都拿不到该操作权限。
--
-- 注意：
--   1) /ai-tdc/auth/** 为公开登录接口，不注册权限
--   2) 所有 pattern 均为具体路径，路径参数统一写 {参数名}（与代码 @PathVariable 同名，
--      供 /backend/api-metadata/list 反射元数据精确匹配，禁止再用 * 写法）
--   3) http_method_id 映射: GET=1, POST=3, PUT=4, DELETE=6
--   4) 前提唯一键：backend_api(pattern, http_method_id)、
--      backend_operation(name)、backend_api_operation(api_id, operation_id)
-- ============================================================================

-- ============================================================================
-- 第 0 步：遗留数据清理（幂等）
-- ============================================================================
-- 0.1 清理最早期的 ai-tdc:access 单层结构及其 API 关联
DELETE bo, bao
FROM backend_operation bo
LEFT JOIN backend_api_operation bao ON bao.operation_id = bo.id
WHERE bo.name = 'ai-tdc:access';

-- 0.2 清理通配符 API 记录（** 多段通配符鉴权引擎不认）
DELETE bao
FROM backend_api_operation bao
JOIN backend_api a ON a.id = bao.api_id
WHERE a.pattern IN ('/ai-tdc/agent/**', '/ai-tdc/music/**', '/ai-tdc/mcp/**');

DELETE FROM backend_api
WHERE pattern IN ('/ai-tdc/agent/**', '/ai-tdc/music/**', '/ai-tdc/mcp/**');

-- 0.3 清理已下线的 music 模块（AI 音乐能力整体下线，含对话工具）
DELETE bao, bo
FROM backend_operation bo
LEFT JOIN backend_api_operation bao ON bao.operation_id = bo.id
WHERE bo.name = 'ai-tdc:music';

--     status 路径兼容新旧两种参数写法（* 为历史遗留, {id} 为规范写法, 该模块已下线一律删）
DELETE FROM backend_api
WHERE pattern IN ('/ai-tdc/music/generate', '/ai-tdc/music/status/*', '/ai-tdc/music/status/{id}',
                  '/ai-tdc/music/history');

-- 0.4 清理已删除的 scheduler 模块（代码不存在，关联行先删、操作行最后删）
DELETE ra
FROM backend_role_auth ra
JOIN backend_auth ba ON ba.id = ra.auth_id AND ba.type = 2
JOIN backend_operation o ON o.id = ba.item_id
WHERE o.name = 'ai-tdc:scheduler';

DELETE FROM backend_auth
WHERE item_id = (SELECT id FROM backend_operation WHERE name = 'ai-tdc:scheduler') AND type = 2;

DELETE FROM backend_api_operation
WHERE operation_id = (SELECT id FROM backend_operation WHERE name = 'ai-tdc:scheduler');

DELETE FROM backend_operation WHERE name = 'ai-tdc:scheduler';

-- 0.5 清理已删除的 workflow 接口（DataAnalysisController 仅剩 data-analysis/agents，workflow/run 代码已不存在）
DELETE bao
FROM backend_api_operation bao
JOIN backend_api a ON a.id = bao.api_id
WHERE a.pattern = '/ai-tdc/agent/workflow/run' AND a.http_method_id = 3;

DELETE FROM backend_api
WHERE pattern = '/ai-tdc/agent/workflow/run' AND http_method_id = 3;

-- 0.6 清理 table-meta 早期遗留接口（big-tables/status/sync 代码均已不存在，2026-10-22 与测试库核对确认）
DELETE bao
FROM backend_api_operation bao
JOIN backend_api a ON a.id = bao.api_id
WHERE a.pattern IN ('/ai-tdc/table-meta/big-tables', '/ai-tdc/table-meta/status', '/ai-tdc/table-meta/sync');

DELETE FROM backend_api
WHERE pattern IN ('/ai-tdc/table-meta/big-tables', '/ai-tdc/table-meta/status', '/ai-tdc/table-meta/sync');

-- ============================================================================
-- 第 1 步：backend_operation 操作表（根节点 + 15 个模块，全项目仅此两处插入）
-- ============================================================================
-- 1.1 根节点
INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
VALUES (0, 'ai-tdc', 'AI-TDC 智能助手服务', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = VALUES(description), updated_at = NOW();

-- 1.2 模块操作（parent 指向根节点；第 3/5.2 步的挂点/绑定条件显式含根节点，见对应注释）
--     其中 kb-enterprise / kb-department 为纯权限码：不绑定任何 API（第 4 步前缀匹配不到），
--     仅作为 authorities 供业务层判断（企业/部门知识库的创建与管理权，可指派给任意角色）
INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT r.id, m.name, m.description, NOW(), NOW()
FROM backend_operation r
JOIN (
    SELECT 'ai-tdc:chat'          AS name, 'AI-TDC 对话模块'         AS description UNION ALL
    SELECT 'ai-tdc:agent',        'AI-TDC 智能体模块'               UNION ALL
    SELECT 'ai-tdc:mcp',          'AI-TDC MCP 工具模块'             UNION ALL
    SELECT 'ai-tdc:rag',          'AI-TDC 知识库模块'               UNION ALL
    SELECT 'ai-tdc:capabilities', 'AI-TDC 能力展示模块'             UNION ALL
    SELECT 'ai-tdc:feishu',       'AI-TDC 飞书推送模块'             UNION ALL
    SELECT 'ai-tdc:user-profile', 'AI-TDC 用户画像模块'             UNION ALL
    SELECT 'ai-tdc:reflection',   'AI-TDC 每日自省模块'             UNION ALL
    SELECT 'ai-tdc:table-meta',   'AI-TDC 表元数据模块'             UNION ALL
    SELECT 'ai-tdc:skills',       'AI-TDC 技能市场模块'             UNION ALL
    SELECT 'ai-tdc:tool-trace',   'AI-TDC 工具调用追踪模块'         UNION ALL
    SELECT 'ai-tdc:kb-enterprise', 'AI-TDC 企业知识库管理权限（创建/管理全公司可见库）' UNION ALL
    SELECT 'ai-tdc:kb-department', 'AI-TDC 部门知识库管理权限（创建/管理部门挂载库）' UNION ALL
    SELECT 'ai-tdc:fab',           'AI-TDC 悬浮球功能点模块' UNION ALL
    SELECT 'ai-tdc:tool-registry', 'AI-TDC 工具注册中心模块'
) m
WHERE r.name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = VALUES(description), updated_at = NOW();

-- ============================================================================
-- 第 2 步：backend_api 接口表（全部 103 个接口，全项目仅此一处插入）
--   唯一键 (pattern, http_method_id)，同 pattern 不同 HTTP 方法各占一行
-- ============================================================================
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
-- === chat 对话模块（15 个） ===
SELECT '/ai-tdc/chat/send', 3, '对话消息流式发送 (SSE)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/stop', 3, '停止一轮进行中的对话生成', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/active-generations', 1, '查询当前用户进行中的对话生成列表（停止按钮状态）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/models', 1, '对话模型列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/history', 1, '历史消息列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/sessions', 1, '会话列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/sessions/locate', 1, '定位会话', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/sessions/{sessionId}', 6, '删除会话 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/sessions/{sessionId}/read', 3, '上报会话已读水位 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/trace/{sessionId}', 1, '会话调用链 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/replay', 3, '会话回放', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/fork', 3, '会话分叉', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/context/usage', 1, '上下文用量查询', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/context/compact', 3, '上下文压缩', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/attachments/{id}/download', 1, '附件下载 (路径参数)', NOW(), NOW() UNION ALL
-- === agent 智能体模块（2 个） ===
SELECT '/ai-tdc/agent/data-analysis', 3, '数据分析 (SSE)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/agent/agents', 1, '智能体列表', NOW(), NOW() UNION ALL
-- === mcp 工具模块（4 个） ===
SELECT '/ai-tdc/mcp/tools', 1, 'MCP 工具列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/mcp/tool-logs', 1, 'MCP 工具日志列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/mcp/tool-logs/{toolName}', 1, '单个 MCP 工具日志 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/mcp/stats', 1, 'MCP 统计信息', NOW(), NOW() UNION ALL
-- === rag 知识库模块（18 个） ===
SELECT '/ai-tdc/rag/upload', 3, '上传知识库文档', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/upload-text', 3, '上传知识库文本', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/chat', 3, '知识库问答 (SSE)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/status', 1, '知识库状态', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/clear', 6, '清空知识库', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/reindex', 3, 'RAG 全量重灌向量 (切换 embedding 模型后执行)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/groups', 1, '部门组织树 (创建部门知识库时选择挂载部门)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/list', 1, '知识库列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/create', 3, '创建知识库', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/seed/refresh', 3, '刷新种子知识库内容 (重灌企业/示例手册)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/{id}/update', 3, '更新知识库 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/{id}', 6, '删除知识库 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/{id}/docs', 1, '知识库文档列表 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/{id}/doc/content', 1, '知识库文档内容 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/{id}/doc/download', 1, '知识库文档下载 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/{id}/doc', 6, '删除知识库文档 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/{id}/upload', 3, '上传知识库文档 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/example/preview', 1, '示例知识库预览', NOW(), NOW() UNION ALL
-- === capabilities 能力展示模块（2 个） ===
SELECT '/ai-tdc/capabilities/my-apis', 1, '获取当前用户有权限的后端接口列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/capabilities/my-tools', 1, '获取当前用户可用的 MCP 工具列表', NOW(), NOW() UNION ALL
-- === feishu 飞书推送模块（2 个） ===
SELECT '/ai-tdc/feishu/notify', 3, '飞书默认通知推送', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/feishu/send', 3, '飞书消息发送到指定接收者', NOW(), NOW() UNION ALL
-- === user-profile 用户画像模块（4 个） ===
SELECT '/ai-tdc/user-profile/facts', 1, '查看当前用户画像事实', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/user-profile/facts', 3, '新增/更新画像事实', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/user-profile/facts/{id}', 6, '删除画像事实 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/user-profile/extract', 3, '手动触发画像提炼', NOW(), NOW() UNION ALL
-- === reflection 每日自省模块（15 个） ===
SELECT '/ai-tdc/reflection/reports', 1, '自省报告列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/skill-drafts', 1, '待审核 Skill 草稿列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/skill-drafts/{id}/publish', 3, '发布 Skill 草稿', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/skill-drafts/{id}/reject', 3, '驳回 Skill 草稿', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/run', 3, '手动触发每日自省', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/coverage-check', 3, '手动触发工具覆盖率校验', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory', 1, '经验规则列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory', 3, '手动新增经验规则草稿', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory/{id}/adopt', 3, '采纳经验规则 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory/{id}/archive', 3, '废弃经验规则 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory/{id}', 6, '删除经验规则草稿 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts', 1, '页面上下文字典列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts', 3, '新增页面上下文', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts/{id}', 4, '更新页面上下文 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts/{id}', 6, '删除页面上下文 (路径参数)', NOW(), NOW() UNION ALL
-- === skills 技能市场模块（13 个） ===
SELECT '/ai-tdc/skills', 1, '技能列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills', 3, '创建技能', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/search', 1, '技能搜索', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/leaderboard', 1, '技能排行榜', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/installed', 1, '已安装技能列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/upload-by-package', 3, '按技能包上传', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/parse-package', 3, '解析技能包', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/{id}', 1, '技能详情 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/{id}', 6, '删除技能 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/{id}/install', 3, '安装技能 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/{id}/uninstall', 3, '卸载技能 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/{id}/files', 1, '技能文件列表 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/{id}/download', 1, '技能下载 (路径参数)', NOW(), NOW() UNION ALL
-- === table-meta 表元数据模块（12 个，AI 数据库管理页） ===
SELECT '/ai-tdc/table-meta/manage/list', 1, '表元数据分页列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/detail', 1, '表元数据详情', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/update', 3, '更新表元数据可维护字段', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/add', 3, '新增表元数据 (查CH结构+LLM草稿)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/regenerate', 3, '单表重新生成元数据草稿', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/rebuild', 3, '批量重建表元数据向量', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/whitelist', 3, '单表白名单开关', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/domains', 1, '业务域清单', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/grants', 1, '表授权列表（按库/表筛选）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/grant', 3, '新增表授权（授予用户/组/角色查询权限）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/revoke', 3, '撤销表授权', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/manage/grant-options', 1, '表授权可选项（用户/组/角色清单）', NOW(), NOW() UNION ALL
-- === fab 悬浮球功能点模块（4 个） ===
SELECT '/ai-tdc/fab/actions', 1, '悬浮球功能点展示列表（登录即可见）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/fab/actions/all', 1, '悬浮球功能点全量列表（含隐藏项，管理用）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/fab/actions', 3, '新增悬浮球功能点（需 fab-manage 权限）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/fab/actions/{id}', 6, '删除悬浮球功能点 (路径参数，需 fab-manage 权限)', NOW(), NOW() UNION ALL
-- === tool-registry 工具注册中心模块（11 个，AI 工具管理页） ===
SELECT '/ai-tdc/tool-registry/list', 1, '工具注册表分页列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/detail', 1, '工具详情', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/update', 3, '人工维护工具描述/关键词/参数说明', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/sync-dynamic', 3, '手动触发动态工具同步（自 center-data backend_api）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/ai-generate', 3, 'AI 生成/补全工具描述与参数说明', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/rebuild-embeddings', 3, '重建工具检索向量', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/search-test', 1, '工具检索试跑（验证描述/关键词效果）', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/cache-refresh', 3, '刷新工具缓存', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/page-api-rel/list', 1, '页面-接口关联列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/page-api-rel/save', 3, '保存页面-接口关联', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-registry/page-api-rel/delete', 6, '删除页面-接口关联', NOW(), NOW() UNION ALL
-- === tool-trace 工具追踪模块（1 个） ===
SELECT '/ai-tdc/tool-trace/stats', 1, '工具调用统计', NOW(), NOW()
ON DUPLICATE KEY UPDATE description = VALUES(description), updated_at = NOW();

-- ============================================================================
-- 第 3 步：backend_auth 权限挂点表
--   结论：operation 必须写 auth 表（type=2），否则任何角色都拿不到该操作权限；
--         API 不写 auth 表（API 通过第 4 步关联到 operation，鉴权只认操作名）
--   根节点也必须写：角色授权页勾选父节点授权时，后端 editByRoleIdAndSetItemId
--   按 operation.id 查 auth 后直接取 id（无 null 保护），根节点缺 auth 行会导致
--   整次角色授权保存 NPE 失败。根节点有 auth 行对鉴权无副作用（叶子展开结果不变）
-- ============================================================================
INSERT INTO backend_auth (item_id, type)
SELECT o.id, 2
FROM backend_operation o
WHERE (o.name = 'ai-tdc' OR o.name LIKE 'ai-tdc:%')
  AND NOT EXISTS (
      SELECT 1 FROM backend_auth ba WHERE ba.item_id = o.id AND ba.type = 2
  );

-- ============================================================================
-- 第 4 步：backend_api_operation 接口-操作关联表（按 URL 前缀一次刷全，
--         全项目仅此一处关联；skills 根路径需单独等值条件，LIKE 不匹配无斜杠尾）
-- ============================================================================
INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON (
       (o.name = 'ai-tdc:chat'         AND a.pattern LIKE '/ai-tdc/chat/%')
    OR (o.name = 'ai-tdc:agent'        AND a.pattern LIKE '/ai-tdc/agent/%')
    OR (o.name = 'ai-tdc:mcp'          AND a.pattern LIKE '/ai-tdc/mcp/%')
    OR (o.name = 'ai-tdc:rag'          AND a.pattern LIKE '/ai-tdc/rag/%')
    OR (o.name = 'ai-tdc:capabilities' AND a.pattern LIKE '/ai-tdc/capabilities/%')
    OR (o.name = 'ai-tdc:feishu'       AND a.pattern LIKE '/ai-tdc/feishu/%')
    OR (o.name = 'ai-tdc:user-profile' AND a.pattern LIKE '/ai-tdc/user-profile/%')
    OR (o.name = 'ai-tdc:reflection'   AND a.pattern LIKE '/ai-tdc/reflection/%')
    OR (o.name = 'ai-tdc:table-meta'   AND a.pattern LIKE '/ai-tdc/table-meta/%')
    OR (o.name = 'ai-tdc:skills'       AND (a.pattern = '/ai-tdc/skills' OR a.pattern LIKE '/ai-tdc/skills/%'))
    OR (o.name = 'ai-tdc:fab'          AND a.pattern LIKE '/ai-tdc/fab/%')
    OR (o.name = 'ai-tdc:tool-registry' AND a.pattern LIKE '/ai-tdc/tool-registry/%')
    OR (o.name = 'ai-tdc:tool-trace'   AND a.pattern LIKE '/ai-tdc/tool-trace/%')
)
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- ============================================================================
-- 第 5 步：backend_role_auth 角色绑定表（权限一律绑 admin 角色 role_id=1）
-- ============================================================================
-- 5.1 清理历史错误绑定行（旧版本 bug：auth_id 直接写成 operation.id）
DELETE ra
FROM backend_role_auth ra
JOIN backend_operation o ON o.id = ra.auth_id
WHERE o.name LIKE 'ai-tdc%';

-- 5.2 admin（role_id=1）绑定全部 ai-tdc 操作权限（auth_id 指向 backend_auth.id）
INSERT INTO backend_role_auth (role_id, auth_id, created_at, updated_at)
SELECT 1, ba.id, NOW(), NOW()
FROM backend_auth ba
JOIN backend_operation o ON o.id = ba.item_id
WHERE ba.type = 2
  AND (o.name = 'ai-tdc' OR o.name LIKE 'ai-tdc:%')
  AND NOT EXISTS (
      SELECT 1 FROM backend_role_auth ra
      WHERE ra.role_id = 1 AND ra.auth_id = ba.id
  );

-- 5.3 非 admin 角色（业务角色误分配）一律清理
DELETE ra
FROM backend_role_auth ra
JOIN backend_auth ba ON ba.id = ra.auth_id
JOIN backend_operation o ON o.id = ba.item_id
WHERE ba.type = 2
  AND o.name LIKE 'ai-tdc%'
  AND ra.role_id <> 1;

-- ============================================================================
-- 第 6 步：验证查询（执行后人工核对）
--   查询1 期望：16 行（根节点 + 15 个模块，含 2 个纯权限码），每行 auth_id 非空且 admin_bound=1
--     admin_bound 为"有效授权"口径（直接绑定或父节点绑定均算 1，详见 6.1 注释），
--     因 UI 授权保存会同步删除未勾选绑定，admin 的绑定形态可能随页面操作在两种等价形态间切换
--   查询2 期望：0 行（无未关联操作的接口）
--   查询3 期望：103 行（接口总数与代码一致）
-- ============================================================================

-- 6.1 操作 → auth 挂点 → admin 有效授权 全链核对
--     admin_bound=1 条件：该操作的 auth 被 admin 直接绑定，或其父节点（根节点）的 auth 被 admin 绑定，
--     两者任一成立即为 1——UI 授权树全选时只提交最顶层节点（role_auth 可能仅存根节点 1 条），
--     "全部直接绑定（SQL 5.2 形态）"与"仅绑根节点（UI 形态）"两种状态权限等价，均应判 1
SELECT o.id AS op_id, o.name,
       ba.id AS auth_id,
       EXISTS (SELECT 1 FROM backend_role_auth ra
                JOIN backend_auth ba2 ON ba2.id = ra.auth_id AND ba2.type = 2
                WHERE ra.role_id = 1
                  AND ba2.item_id IN (o.id, o.parent_id)) AS admin_bound
FROM backend_operation o
LEFT JOIN backend_auth ba ON ba.item_id = o.id AND ba.type = 2
WHERE (o.name = 'ai-tdc' OR o.name LIKE 'ai-tdc:%')
ORDER BY o.id;

-- 6.2 接口 → 操作关联核对（期望无 NULL operation_name）
SELECT a.pattern, a.http_method_id, o.name AS operation_name
FROM backend_api a
LEFT JOIN backend_api_operation bao ON bao.api_id = a.id
LEFT JOIN backend_operation o ON o.id = bao.operation_id
WHERE a.pattern LIKE '/ai-tdc/%' AND o.id IS NULL;

-- 6.3 接口总数核对（期望 103）
SELECT COUNT(*) AS api_count FROM backend_api WHERE pattern LIKE '/ai-tdc/%';
