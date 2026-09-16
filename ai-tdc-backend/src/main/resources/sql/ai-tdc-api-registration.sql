-- ============================================================================
-- ai-tdc API 权限注册脚本（两层结构）
--
-- 结构：
--   第一层  ai-tdc              (parent_id = 0, 根节点)
--   第二层  ai-tdc:chat         (chat 模块操作)
--           ai-tdc:agent        (agent 模块操作)
--           ai-tdc:mcp          (mcp 模块操作)
--           ai-tdc:rag          (rag 模块操作)
--
-- 注意：auth 模块 (/ai-tdc/auth/**) 为公开接口，不注册权限。
-- 注意：所有 pattern 均为具体路径，不使用 ** 通配符。
--       对于路径参数端点，使用单段 * (Ant 单段匹配，非 ** 多段通配)。
--
-- http_method_id 映射: GET=1, POST=3, DELETE=6
--
-- 幂等：可重复执行 (使用 ON DUPLICATE KEY UPDATE)
-- 前提：
--   backend_api           唯一键 (pattern, http_method_id)
--   backend_operation     唯一键 (name)
--   backend_api_operation 唯一键 (api_id, operation_id)
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 0. 清理旧的 ai-tdc:access 单层结构及其关联（如果存在）
-- ---------------------------------------------------------------------------
DELETE bo, bao
FROM backend_operation bo
LEFT JOIN backend_api_operation bao ON bao.operation_id = bo.id
WHERE bo.name = 'ai-tdc:access';

-- 同时清理旧的通配符 API 记录（/ai-tdc/agent/** 等）
DELETE bao
FROM backend_api_operation bao
JOIN backend_api a ON a.id = bao.api_id
WHERE a.pattern IN ('/ai-tdc/agent/**', '/ai-tdc/music/**', '/ai-tdc/mcp/**');

DELETE FROM backend_api
WHERE pattern IN ('/ai-tdc/agent/**', '/ai-tdc/music/**', '/ai-tdc/mcp/**');

-- 清理已下线的 music 模块注册数据（AI 音乐能力整体下线，含对话工具）
DELETE bao, bo
FROM backend_operation bo
LEFT JOIN backend_api_operation bao ON bao.operation_id = bo.id
WHERE bo.name = 'ai-tdc:music';

DELETE FROM backend_api
WHERE pattern IN ('/ai-tdc/music/generate', '/ai-tdc/music/status/*', '/ai-tdc/music/history');

-- ---------------------------------------------------------------------------
-- 1. 第一层：ai-tdc 根节点
-- ---------------------------------------------------------------------------
INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
VALUES (0, 'ai-tdc', 'AI-TDC 智能助手服务', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = 'AI-TDC 智能助手服务', updated_at = NOW();

-- ---------------------------------------------------------------------------
-- 2. 第二层：模块操作（parent_id 指向 ai-tdc 根节点）
-- ---------------------------------------------------------------------------
INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:chat', 'AI-TDC 对话模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 对话模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:agent', 'AI-TDC 智能体模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 智能体模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:mcp', 'AI-TDC MCP 工具模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC MCP 工具模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:rag', 'AI-TDC 知识库模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 知识库模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:capabilities', 'AI-TDC 能力展示模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 能力展示模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:feishu', 'AI-TDC 飞书推送模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 飞书推送模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:user-profile', 'AI-TDC 用户画像模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 用户画像模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:reflection', 'AI-TDC 每日自省模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 每日自省模块', updated_at = NOW();

-- ---------------------------------------------------------------------------
-- 3. 注册 backend_api 记录（具体路径，无 ** 通配符）
-- ---------------------------------------------------------------------------

-- === chat 模块 ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/chat/send', 3, '对话消息流式发送 (SSE)', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '对话消息流式发送 (SSE)', updated_at = NOW();

-- === agent 模块 ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/agent/data-analysis', 3, '数据分析 (SSE)', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '数据分析 (SSE)', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/agent/agents', 1, '智能体列表', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '智能体列表', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/agent/workflow/run', 3, '工作流执行', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '工作流执行', updated_at = NOW();

-- === mcp 模块 ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/mcp/tools', 1, 'MCP 工具列表', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = 'MCP 工具列表', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/mcp/tool-logs', 1, 'MCP 工具日志列表', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = 'MCP 工具日志列表', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/mcp/tool-logs/*', 1, '单个 MCP 工具日志 (路径参数)', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '单个 MCP 工具日志 (路径参数)', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/mcp/stats', 1, 'MCP 统计信息', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = 'MCP 统计信息', updated_at = NOW();

-- === rag 模块 ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/rag/upload', 3, '上传知识库文档', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '上传知识库文档', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/rag/upload-text', 3, '上传知识库文本', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '上传知识库文本', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/rag/chat', 3, '知识库问答 (SSE)', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '知识库问答 (SSE)', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/rag/status', 1, '知识库状态', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '知识库状态', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/rag/clear', 6, '清空知识库', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '清空知识库', updated_at = NOW();

-- === capabilities 模块 ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/capabilities/my-apis', 1, '获取当前用户有权限的后端接口列表', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '获取当前用户有权限的后端接口列表', updated_at = NOW();

-- === feishu 模块 ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/feishu/notify', 3, '飞书默认通知推送', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '飞书默认通知推送', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/feishu/send', 3, '飞书消息发送到指定接收者', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '飞书消息发送到指定接收者', updated_at = NOW();

-- === user-profile 模块（问题2：用户画像） ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/user-profile/facts', 1, '查看当前用户画像事实', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '查看当前用户画像事实', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/user-profile/facts', 3, '新增/更新画像事实', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '新增/更新画像事实', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/user-profile/facts/*', 6, '删除画像事实 (路径参数)', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '删除画像事实 (路径参数)', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/user-profile/extract', 3, '手动触发画像提炼', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '手动触发画像提炼', updated_at = NOW();

-- === reflection 模块（问题3：每日自省） ===
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/reflection/reports', 1, '自省报告列表', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '自省报告列表', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/reflection/skill-drafts', 1, '待审核 Skill 草稿列表', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '待审核 Skill 草稿列表', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/reflection/skill-drafts/*/publish', 3, '发布 Skill 草稿', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '发布 Skill 草稿', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/reflection/skill-drafts/*/reject', 3, '驳回 Skill 草稿', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '驳回 Skill 草稿', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/reflection/run', 3, '手动触发每日自省', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '手动触发每日自省', updated_at = NOW();

INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/reflection/coverage-check', 3, '手动触发工具覆盖率校验', NOW(), NOW())
ON DUPLICATE KEY UPDATE description = '手动触发工具覆盖率校验', updated_at = NOW();

-- ---------------------------------------------------------------------------
-- 4. 关联 API 与操作 (backend_api_operation)
-- ---------------------------------------------------------------------------
INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:chat'
WHERE a.pattern = '/ai-tdc/chat/send'
ON DUPLICATE KEY UPDATE updated_at = NOW();

INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:agent'
WHERE a.pattern IN ('/ai-tdc/agent/data-analysis', '/ai-tdc/agent/agents', '/ai-tdc/agent/workflow/run')
ON DUPLICATE KEY UPDATE updated_at = NOW();

INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:mcp'
WHERE a.pattern IN ('/ai-tdc/mcp/tools', '/ai-tdc/mcp/tool-logs', '/ai-tdc/mcp/tool-logs/*', '/ai-tdc/mcp/stats')
ON DUPLICATE KEY UPDATE updated_at = NOW();

INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:rag'
WHERE a.pattern IN ('/ai-tdc/rag/upload', '/ai-tdc/rag/upload-text', '/ai-tdc/rag/chat', '/ai-tdc/rag/status', '/ai-tdc/rag/clear')
ON DUPLICATE KEY UPDATE updated_at = NOW();

INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:capabilities'
WHERE a.pattern = '/ai-tdc/capabilities/my-apis'
ON DUPLICATE KEY UPDATE updated_at = NOW();

INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:feishu'
WHERE a.pattern IN ('/ai-tdc/feishu/notify', '/ai-tdc/feishu/send')
ON DUPLICATE KEY UPDATE updated_at = NOW();

INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:user-profile'
WHERE (a.pattern = '/ai-tdc/user-profile/facts' AND a.http_method_id IN (1, 3))
   OR (a.pattern = '/ai-tdc/user-profile/facts/*' AND a.http_method_id = 6)
   OR a.pattern = '/ai-tdc/user-profile/extract'
ON DUPLICATE KEY UPDATE updated_at = NOW();

INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:reflection'
WHERE a.pattern IN ('/ai-tdc/reflection/reports', '/ai-tdc/reflection/skill-drafts',
                    '/ai-tdc/reflection/skill-drafts/*/publish', '/ai-tdc/reflection/skill-drafts/*/reject',
                    '/ai-tdc/reflection/run', '/ai-tdc/reflection/coverage-check')
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- ---------------------------------------------------------------------------
-- 5. 验证查询（可选，执行后查看结果）
-- ---------------------------------------------------------------------------
-- SELECT id, parent_id, name, description FROM backend_operation WHERE name LIKE 'ai-tdc%' ORDER BY id;
-- SELECT a.pattern, a.http_method_id, a.description, o.name AS operation_name
-- FROM backend_api a
-- JOIN backend_api_operation bao ON bao.api_id = a.id
-- JOIN backend_operation o ON o.id = bao.operation_id
-- WHERE a.pattern LIKE '/ai-tdc/%' ORDER BY a.pattern;

-- ---------------------------------------------------------------------------
-- 6. 全量补注册（对齐代码现存接口，幂等可重放）
--    新增模块：scheduler / table-meta / skills / tool-trace
--    补注册明细接口：chat 11 个、rag kb 系列 10 个、capabilities my-tools
-- ---------------------------------------------------------------------------

-- 6.1 新增模块 operation（parent_id 指向 ai-tdc 根节点）
INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:scheduler', 'AI-TDC 定时任务模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 定时任务模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:table-meta', 'AI-TDC 表元数据模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 表元数据模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:skills', 'AI-TDC 技能市场模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 技能市场模块', updated_at = NOW();

INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
SELECT id, 'ai-tdc:tool-trace', 'AI-TDC 工具调用追踪模块', NOW(), NOW()
FROM backend_operation WHERE name = 'ai-tdc'
ON DUPLICATE KEY UPDATE description = 'AI-TDC 工具调用追踪模块', updated_at = NOW();

-- 6.2 批量注册缺失的 backend_api 记录（具体路径，单段 * 匹配路径参数）
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
SELECT '/ai-tdc/chat/models', 1, '对话模型列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/history', 1, '历史消息列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/sessions', 1, '会话列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/sessions/locate', 1, '定位会话', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/sessions/*', 6, '删除会话 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/trace/*', 1, '会话调用链 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/replay', 3, '会话回放', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/fork', 3, '会话分叉', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/context/usage', 1, '上下文用量查询', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/context/compact', 3, '上下文压缩', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/chat/attachments/*/download', 1, '附件下载 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/list', 1, '知识库列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/create', 3, '创建知识库', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/*/update', 3, '更新知识库 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/*', 6, '删除知识库 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/*/docs', 1, '知识库文档列表 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/*/doc/content', 1, '知识库文档内容 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/*/doc/download', 1, '知识库文档下载 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/*/doc', 6, '删除知识库文档 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/*/upload', 3, '上传知识库文档 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/rag/kb/example/preview', 1, '示例知识库预览', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/capabilities/my-tools', 1, '获取当前用户可用的 MCP 工具列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/scheduler/tasks', 1, '定时任务列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/scheduler/tasks', 3, '新建定时任务', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/scheduler/tasks/*/disable', 3, '停用定时任务 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/scheduler/tasks/*/enable', 3, '启用定时任务 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/scheduler/tasks/*/run', 3, '手动执行定时任务 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/scheduler/tasks/*', 6, '删除定时任务 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/sync', 3, '同步表元数据', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/status', 1, '表元数据同步状态', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/table-meta/big-tables', 1, '大表清单', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills', 1, '技能列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills', 3, '创建技能', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/search', 1, '技能搜索', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/leaderboard', 1, '技能排行榜', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/installed', 1, '已安装技能列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/upload-by-package', 3, '按技能包上传', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/parse-package', 3, '解析技能包', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/*', 1, '技能详情 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/*', 6, '删除技能 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/*/install', 3, '安装技能 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/*/uninstall', 3, '卸载技能 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/*/files', 1, '技能文件列表 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/skills/*/download', 1, '技能下载 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/tool-trace/stats', 1, '工具调用统计', NOW(), NOW()
ON DUPLICATE KEY UPDATE description = VALUES(description), updated_at = NOW();

-- 6.3 全量重刷 API 与模块 operation 的关联（按 URL 前缀映射，幂等）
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
    OR (o.name = 'ai-tdc:scheduler'    AND a.pattern LIKE '/ai-tdc/scheduler/%')
    OR (o.name = 'ai-tdc:table-meta'   AND a.pattern LIKE '/ai-tdc/table-meta/%')
    OR (o.name = 'ai-tdc:skills'       AND (a.pattern = '/ai-tdc/skills' OR a.pattern LIKE '/ai-tdc/skills/%'))
    OR (o.name = 'ai-tdc:tool-trace'   AND a.pattern LIKE '/ai-tdc/tool-trace/%')
)
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- 6.4 角色-权限分配：admin 角色获得全部 ai-tdc 权限，其余角色（业务角色误分配）一律清理（幂等）
INSERT INTO backend_role_auth (role_id, auth_id, created_at, updated_at)
SELECT 1, o.id, NOW(), NOW()
FROM backend_operation o
WHERE o.name LIKE 'ai-tdc%'
  AND NOT EXISTS (
      SELECT 1 FROM backend_role_auth ra
      WHERE ra.role_id = 1 AND ra.auth_id = o.id
  );

DELETE ra FROM backend_role_auth ra
JOIN backend_operation o ON o.id = ra.auth_id
WHERE o.name LIKE 'ai-tdc%'
  AND ra.role_id <> 1;

-- ---------------------------------------------------------------------------
-- 7. 本次新增：经验规则管理 + 页面上下文管理接口（reflection 模块，幂等可重放）
--    http_method_id 映射：GET=1, POST=3, PUT=4, DELETE=6
-- ---------------------------------------------------------------------------

-- 7.1 注册 backend_api
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
SELECT '/ai-tdc/reflection/memory', 1, '经验规则列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory', 3, '手动新增经验规则草稿', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory/*/adopt', 3, '采纳经验规则 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory/*/archive', 3, '废弃经验规则 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/memory/*', 6, '删除经验规则草稿 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts', 1, '页面上下文字典列表', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts', 3, '新增页面上下文', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts/*', 4, '更新页面上下文 (路径参数)', NOW(), NOW() UNION ALL
SELECT '/ai-tdc/reflection/page-contexts/*', 6, '删除页面上下文 (路径参数)', NOW(), NOW()
ON DUPLICATE KEY UPDATE description = VALUES(description), updated_at = NOW();

-- 7.2 关联到 reflection 模块 operation
INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:reflection'
WHERE a.pattern LIKE '/ai-tdc/reflection/%'
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- 7.3 admin 角色补齐分配
INSERT INTO backend_role_auth (role_id, auth_id, created_at, updated_at)
SELECT 1, o.id, NOW(), NOW()
FROM backend_operation o
WHERE o.name LIKE 'ai-tdc%'
  AND NOT EXISTS (
      SELECT 1 FROM backend_role_auth ra
      WHERE ra.role_id = 1 AND ra.auth_id = o.id
  );

-- ---------------------------------------------------------------------------
-- 8. 本次新增：RAG 全量重灌向量接口（embedding 模型切换后调用，幂等可重放）
-- ---------------------------------------------------------------------------

-- 8.1 注册 backend_api
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
SELECT '/ai-tdc/rag/reindex', 3, 'RAG 全量重灌向量 (切换 embedding 模型后执行)', NOW(), NOW()
ON DUPLICATE KEY UPDATE description = VALUES(description), updated_at = NOW();

-- 8.2 关联到 rag 模块 operation
INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:rag'
WHERE a.pattern = '/ai-tdc/rag/reindex'
ON DUPLICATE KEY UPDATE updated_at = NOW();
