-- =====================================================================
-- backend_api.pattern 通配符规范化:  * -> {参数名}
-- 与本地代码 Controller 的 @PathVariable 参数名逐一核对对齐(2026-10-10)
-- 目的: 让 /backend/api-metadata/list 反射元数据能按 pattern 精确命中,
--       动态工具 schema 输出真实参数名(替代 __wildcard_0)与精确参数定义
-- 执行库: center_data(MySQL, backend_api 表; 注意不是 Java 包名 centerdata)
-- 定位方式(2026-10-22 改写): WHERE 旧 pattern(带 *)+ http_method_id,
--       禁止按 id(线上库 id 与测试库不一致)。测试库已于 2026-10-10 执行,
--       线上从未执行过,旧行仍是 * 写法可精确命中;若某行线上已是新写法则
--       该条空跑,无害。ai-tdc 12 条在线上为规范写法新注册,天然空跑。
-- 使用方式: ① 先跑"执行前核对"确认存在 * 写法行(测试库基线为 30 行)
--           ② 执行 UPDATE 块  ③ 跑"执行后验证"
-- =====================================================================

-- ---------- 执行前核对(应返回 30 行 * 写法行,以线上实际为准; ai-tdc 新注册行不含 *) ----------
SELECT id, http_method_id, pattern
FROM backend_api
WHERE pattern LIKE '%*%'
ORDER BY id;

-- =====================================================================
-- 一、center-data 快链接口(5 条)  来源: QrController.java
-- =====================================================================
-- QrController.java:98  @GetMapping("links/{id}")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/*' AND http_method_id = 1;
-- QrController.java:103 @PutMapping("links/{id}")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/*' AND http_method_id = 4;
-- QrController.java:109 @PostMapping("links/{id}/shares")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}/shares', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/*/shares' AND http_method_id = 3;
-- QrController.java:116 @DeleteMapping("links/{id}/shares")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}/shares', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/*/shares' AND http_method_id = 6;
-- QrController.java:130 @GetMapping("links/{id}/analytics")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}/analytics', updated_at = NOW() WHERE pattern = '/center-data/backend/qr/links/*/analytics' AND http_method_id = 1;

-- =====================================================================
-- 二、ai-tdc mcp / user-profile(2 条)
-- =====================================================================
-- McpController.java:81        @GetMapping("/tool-logs/{toolName}")
UPDATE backend_api SET pattern = '/ai-tdc/mcp/tool-logs/{toolName}', updated_at = NOW() WHERE pattern = '/ai-tdc/mcp/tool-logs/*' AND http_method_id = 1;
-- UserProfileController.java:88 @DeleteMapping("/facts/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/user-profile/facts/{id}', updated_at = NOW() WHERE pattern = '/ai-tdc/user-profile/facts/*' AND http_method_id = 6;

-- =====================================================================
-- 三、ai-tdc chat(3 条)
-- =====================================================================
-- ChatController.java:159 @DeleteMapping("/sessions/{sessionId}")
UPDATE backend_api SET pattern = '/ai-tdc/chat/sessions/{sessionId}', updated_at = NOW() WHERE pattern = '/ai-tdc/chat/sessions/*' AND http_method_id = 6;
-- ChatController.java:176 @GetMapping("/trace/{sessionId}")
UPDATE backend_api SET pattern = '/ai-tdc/chat/trace/{sessionId}', updated_at = NOW() WHERE pattern = '/ai-tdc/chat/trace/*' AND http_method_id = 1;
-- AttachmentController.java:61 @GetMapping("/{id}/download")
UPDATE backend_api SET pattern = '/ai-tdc/chat/attachments/{id}/download', updated_at = NOW() WHERE pattern = '/ai-tdc/chat/attachments/*/download' AND http_method_id = 1;

-- =====================================================================
-- 四、ai-tdc rag 知识库(7 条)  来源: RagController.java
-- =====================================================================
-- RagController.java:98  @PostMapping("/kb/{id}/update")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/update', updated_at = NOW() WHERE pattern = '/ai-tdc/rag/kb/*/update' AND http_method_id = 3;
-- RagController.java:106 @DeleteMapping("/kb/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}', updated_at = NOW() WHERE pattern = '/ai-tdc/rag/kb/*' AND http_method_id = 6;
-- RagController.java:114 @GetMapping("/kb/{id}/docs")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/docs', updated_at = NOW() WHERE pattern = '/ai-tdc/rag/kb/*/docs' AND http_method_id = 1;
-- RagController.java:126 @GetMapping("/kb/{id}/doc/content")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/doc/content', updated_at = NOW() WHERE pattern = '/ai-tdc/rag/kb/*/doc/content' AND http_method_id = 1;
-- RagController.java:140 @GetMapping("/kb/{id}/doc/download")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/doc/download', updated_at = NOW() WHERE pattern = '/ai-tdc/rag/kb/*/doc/download' AND http_method_id = 1;
-- RagController.java:150 @DeleteMapping("/kb/{id}/doc")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/doc', updated_at = NOW() WHERE pattern = '/ai-tdc/rag/kb/*/doc' AND http_method_id = 6;
-- RagController.java:161 @PostMapping("/kb/{id}/upload")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/upload', updated_at = NOW() WHERE pattern = '/ai-tdc/rag/kb/*/upload' AND http_method_id = 3;

-- =====================================================================
-- 五、ai-tdc skills(6 条)  来源: SkillController.java
-- =====================================================================
-- SkillController.java:93  @GetMapping("/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}', updated_at = NOW() WHERE pattern = '/ai-tdc/skills/*' AND http_method_id = 1;
-- SkillController.java:128 @DeleteMapping("/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}', updated_at = NOW() WHERE pattern = '/ai-tdc/skills/*' AND http_method_id = 6;
-- SkillController.java:102 @PostMapping("/{id}/install")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/install', updated_at = NOW() WHERE pattern = '/ai-tdc/skills/*/install' AND http_method_id = 3;
-- SkillController.java:115 @PostMapping("/{id}/uninstall")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/uninstall', updated_at = NOW() WHERE pattern = '/ai-tdc/skills/*/uninstall' AND http_method_id = 3;
-- SkillController.java:241 @GetMapping("/{id}/files")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/files', updated_at = NOW() WHERE pattern = '/ai-tdc/skills/*/files' AND http_method_id = 1;
-- SkillController.java:257 @GetMapping("/{id}/download")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/download', updated_at = NOW() WHERE pattern = '/ai-tdc/skills/*/download' AND http_method_id = 1;

-- =====================================================================
-- 六、ai-tdc reflection(7 条)  来源: ReflectionController.java
-- =====================================================================
-- ReflectionController.java:82  @PostMapping("/skill-drafts/{id}/publish")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/skill-drafts/{id}/publish', updated_at = NOW() WHERE pattern = '/ai-tdc/reflection/skill-drafts/*/publish' AND http_method_id = 3;
-- ReflectionController.java:91  @PostMapping("/skill-drafts/{id}/reject")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/skill-drafts/{id}/reject', updated_at = NOW() WHERE pattern = '/ai-tdc/reflection/skill-drafts/*/reject' AND http_method_id = 3;
-- ReflectionController.java:121 @PostMapping("/memory/{id}/adopt")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/memory/{id}/adopt', updated_at = NOW() WHERE pattern = '/ai-tdc/reflection/memory/*/adopt' AND http_method_id = 3;
-- ReflectionController.java:130 @PostMapping("/memory/{id}/archive")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/memory/{id}/archive', updated_at = NOW() WHERE pattern = '/ai-tdc/reflection/memory/*/archive' AND http_method_id = 3;
-- ReflectionController.java:139 @DeleteMapping("/memory/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/memory/{id}', updated_at = NOW() WHERE pattern = '/ai-tdc/reflection/memory/*' AND http_method_id = 6;
-- ReflectionController.java:169 @PutMapping("/page-contexts/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/page-contexts/{id}', updated_at = NOW() WHERE pattern = '/ai-tdc/reflection/page-contexts/*' AND http_method_id = 4;
-- ReflectionController.java:185 @DeleteMapping("/page-contexts/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/page-contexts/{id}', updated_at = NOW() WHERE pattern = '/ai-tdc/reflection/page-contexts/*' AND http_method_id = 6;

-- ---------- 执行后验证 ----------
-- 1) 应返回 0 行(不再有 * 写法):
SELECT id, http_method_id, pattern FROM backend_api WHERE pattern LIKE '%*%';
-- 2) 抽查已更新行(应返回 30 行, pattern 均含 {参数名}):
SELECT pattern, http_method_id, updated_at
FROM backend_api
WHERE pattern IN (
    '/ai-tdc/chat/attachments/{id}/download',
    '/ai-tdc/chat/sessions/{sessionId}',
    '/ai-tdc/chat/trace/{sessionId}',
    '/ai-tdc/mcp/tool-logs/{toolName}',
    '/ai-tdc/rag/kb/{id}',
    '/ai-tdc/rag/kb/{id}/doc',
    '/ai-tdc/rag/kb/{id}/doc/content',
    '/ai-tdc/rag/kb/{id}/doc/download',
    '/ai-tdc/rag/kb/{id}/docs',
    '/ai-tdc/rag/kb/{id}/update',
    '/ai-tdc/rag/kb/{id}/upload',
    '/ai-tdc/reflection/memory/{id}',
    '/ai-tdc/reflection/memory/{id}/adopt',
    '/ai-tdc/reflection/memory/{id}/archive',
    '/ai-tdc/reflection/page-contexts/{id}',
    '/ai-tdc/reflection/skill-drafts/{id}/publish',
    '/ai-tdc/reflection/skill-drafts/{id}/reject',
    '/ai-tdc/skills/{id}',
    '/ai-tdc/skills/{id}/download',
    '/ai-tdc/skills/{id}/files',
    '/ai-tdc/skills/{id}/install',
    '/ai-tdc/skills/{id}/uninstall',
    '/ai-tdc/user-profile/facts/{id}',
    '/center-data/backend/qr/links/{id}',
    '/center-data/backend/qr/links/{id}/analytics',
    '/center-data/backend/qr/links/{id}/shares'
)
ORDER BY pattern, http_method_id;

-- =====================================================================
-- 附注(不在本 SQL 修改范围):
-- 1) 已有 {参数名} 写法的 9 条(id 152/157/163/164/166/179/180/181/256)经核对与代码
--    @PathVariable 名称完全一致, 无需修改。
--    其中 256 /center-activity/activity-merge/{id} 属演出中心独立服务, 本地无源码, 维持现状。
-- 2) 执行后 ai-tdc 进程内 callbackCache 仍持有旧 pattern, 需重启 ai-tdc(或触发
--    DynamicToolService.invalidateAllCache())后生效。
-- =====================================================================
