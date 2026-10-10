-- =====================================================================
-- backend_api.pattern 通配符规范化:  * -> {参数名}
-- 与本地代码 Controller 的 @PathVariable 参数名逐一核对对齐(2026-10-10)
-- 目的: 让 /backend/api-metadata/list 反射元数据能按 pattern 精确命中,
--       动态工具 schema 输出真实参数名(替代 __wildcard_0)与精确参数定义
-- 执行库: center_data(MySQL, backend_api 表; 注意不是 Java 包名 centerdata)
-- 使用方式: ① 先跑"执行前核对"确认 30 行仍是 * 写法
--           ② 执行 UPDATE 块  ③ 跑"执行后验证"
-- 执行记录: 2026-10-10 已执行完毕并验证(30 行更新成功, 无 * 残留)
-- =====================================================================

-- ---------- 执行前核对(应返回 30 行, pattern 均含 *) ----------
SELECT id, http_method_id, pattern
FROM backend_api
WHERE pattern LIKE '%*%'
ORDER BY id;

-- =====================================================================
-- 一、center-data 快链接口(5 条)  来源: QrController.java
-- =====================================================================
-- QrController.java:98  @GetMapping("links/{id}")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}', updated_at = NOW() WHERE id = 445;
-- QrController.java:103 @PutMapping("links/{id}")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}', updated_at = NOW() WHERE id = 446;
-- QrController.java:109 @PostMapping("links/{id}/shares")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}/shares', updated_at = NOW() WHERE id = 447;
-- QrController.java:116 @DeleteMapping("links/{id}/shares")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}/shares', updated_at = NOW() WHERE id = 448;
-- QrController.java:130 @GetMapping("links/{id}/analytics")
UPDATE backend_api SET pattern = '/center-data/backend/qr/links/{id}/analytics', updated_at = NOW() WHERE id = 450;

-- =====================================================================
-- 二、ai-tdc mcp / user-profile(2 条)
-- =====================================================================
-- McpController.java:81        @GetMapping("/tool-logs/{toolName}")
UPDATE backend_api SET pattern = '/ai-tdc/mcp/tool-logs/{toolName}', updated_at = NOW() WHERE id = 395;
-- UserProfileController.java:88 @DeleteMapping("/facts/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/user-profile/facts/{id}', updated_at = NOW() WHERE id = 469;

-- =====================================================================
-- 三、ai-tdc chat(3 条)
-- =====================================================================
-- ChatController.java:159 @DeleteMapping("/sessions/{sessionId}")
UPDATE backend_api SET pattern = '/ai-tdc/chat/sessions/{sessionId}', updated_at = NOW() WHERE id = 534;
-- ChatController.java:176 @GetMapping("/trace/{sessionId}")
UPDATE backend_api SET pattern = '/ai-tdc/chat/trace/{sessionId}', updated_at = NOW() WHERE id = 535;
-- AttachmentController.java:61 @GetMapping("/{id}/download")
UPDATE backend_api SET pattern = '/ai-tdc/chat/attachments/{id}/download', updated_at = NOW() WHERE id = 540;

-- =====================================================================
-- 四、ai-tdc rag 知识库(7 条)  来源: RagController.java
-- =====================================================================
-- RagController.java:98  @PostMapping("/kb/{id}/update")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/update', updated_at = NOW() WHERE id = 543;
-- RagController.java:106 @DeleteMapping("/kb/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}', updated_at = NOW() WHERE id = 544;
-- RagController.java:114 @GetMapping("/kb/{id}/docs")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/docs', updated_at = NOW() WHERE id = 545;
-- RagController.java:126 @GetMapping("/kb/{id}/doc/content")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/doc/content', updated_at = NOW() WHERE id = 546;
-- RagController.java:140 @GetMapping("/kb/{id}/doc/download")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/doc/download', updated_at = NOW() WHERE id = 547;
-- RagController.java:150 @DeleteMapping("/kb/{id}/doc")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/doc', updated_at = NOW() WHERE id = 548;
-- RagController.java:161 @PostMapping("/kb/{id}/upload")
UPDATE backend_api SET pattern = '/ai-tdc/rag/kb/{id}/upload', updated_at = NOW() WHERE id = 549;

-- =====================================================================
-- 五、ai-tdc skills(6 条)  来源: SkillController.java
-- =====================================================================
-- SkillController.java:93  @GetMapping("/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}', updated_at = NOW() WHERE id = 567;
-- SkillController.java:128 @DeleteMapping("/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}', updated_at = NOW() WHERE id = 568;
-- SkillController.java:102 @PostMapping("/{id}/install")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/install', updated_at = NOW() WHERE id = 569;
-- SkillController.java:115 @PostMapping("/{id}/uninstall")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/uninstall', updated_at = NOW() WHERE id = 570;
-- SkillController.java:241 @GetMapping("/{id}/files")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/files', updated_at = NOW() WHERE id = 571;
-- SkillController.java:257 @GetMapping("/{id}/download")
UPDATE backend_api SET pattern = '/ai-tdc/skills/{id}/download', updated_at = NOW() WHERE id = 572;

-- =====================================================================
-- 六、ai-tdc reflection(7 条)  来源: ReflectionController.java
-- =====================================================================
-- ReflectionController.java:82  @PostMapping("/skill-drafts/{id}/publish")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/skill-drafts/{id}/publish', updated_at = NOW() WHERE id = 473;
-- ReflectionController.java:91  @PostMapping("/skill-drafts/{id}/reject")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/skill-drafts/{id}/reject', updated_at = NOW() WHERE id = 474;
-- ReflectionController.java:121 @PostMapping("/memory/{id}/adopt")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/memory/{id}/adopt', updated_at = NOW() WHERE id = 664;
-- ReflectionController.java:130 @PostMapping("/memory/{id}/archive")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/memory/{id}/archive', updated_at = NOW() WHERE id = 665;
-- ReflectionController.java:139 @DeleteMapping("/memory/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/memory/{id}', updated_at = NOW() WHERE id = 666;
-- ReflectionController.java:169 @PutMapping("/page-contexts/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/page-contexts/{id}', updated_at = NOW() WHERE id = 669;
-- ReflectionController.java:185 @DeleteMapping("/page-contexts/{id}")
UPDATE backend_api SET pattern = '/ai-tdc/reflection/page-contexts/{id}', updated_at = NOW() WHERE id = 670;

-- ---------- 执行后验证 ----------
-- 1) 应返回 0 行(不再有 * 写法):
SELECT id, http_method_id, pattern FROM backend_api WHERE pattern LIKE '%*%';
-- 2) 抽查已更新行(应返回 30 行, pattern 均含 {参数名}):
SELECT id, http_method_id, pattern, updated_at
FROM backend_api
WHERE id IN (395,445,446,447,448,450,469,473,474,534,535,540,543,544,545,546,547,548,549,
             567,568,569,570,571,572,664,665,666,669,670)
ORDER BY id;

-- =====================================================================
-- 附注(不在本 SQL 修改范围):
-- 1) 已有 {参数名} 写法的 9 条(id 152/157/163/164/166/179/180/181/256)经核对与代码
--    @PathVariable 名称完全一致, 无需修改。
--    其中 256 /center-activity/activity-merge/{id} 属演出中心独立服务, 本地无源码, 维持现状。
-- 2) 执行后 ai-tdc 进程内 callbackCache 仍持有旧 pattern, 需重启 ai-tdc(或触发
--    DynamicToolService.invalidateAllCache())后生效。
-- =====================================================================
