-- =====================================================================
-- backend_api.pattern 通配符规范化(线上精确版):  * -> {参数名}
-- 适用库: 线上 center_data(service-centerservice-pro-mysql01.taihe.site:3316)
-- 线上实际核对(2026-10-23): 带 * 的行共 10 条, 全部为 center-data 老接口
--   (qr 5 + home/quick-links 2 + ai-agents 3);
--   ai-tdc 25 条接口在线上均为规范写法注册/由① api-registration.sql 新注册,
--   不存在 * 行, 原 pattern_fix 中 ai-tdc 25 条对线上全部空跑, 已整组移除。
--   (ai-tdc 25 条已于 2026-10-10 在测试库执行完毕;
--    本文件全部 10 条 + 6 条描述精修已于 2026-10-23 在测试库执行完毕并复核全库 * = 0,
--    测试库重跑本文件全空跑, 无害; 仅剩线上库待执行)
-- 与本地代码 Controller 的 @PathVariable 参数名逐一核对对齐(2026-10-23 复核)
-- 附带: ai-agents 6 条描述精修(3 条随 pattern 修正同行, 3 条无参行单独)
-- 目的: 让 /backend/api-metadata/list 反射元数据能按 pattern 精确命中,
--       动态工具 schema 输出真实参数名(替代 __wildcard_0)与精确参数定义
-- 执行库: center_data(MySQL, backend_api 表; 注意不是 Java 包名 centerdata)
-- 定位方式: WHERE 旧 pattern(带 *)+ http_method_id, 禁止按 id;
--       幂等, 若某行已是新写法则该条空跑, 无害。
-- 使用方式: ① 先跑"执行前核对"(期望 10 行; 若多于 10 行, 见文末附注 1)
--           ② 执行 UPDATE 块  ③ 跑"执行后验证"
-- =====================================================================

-- ---------- 执行前核对(线上期望 10 行; 若出现 ai-tdc / 其他前缀的 * 行, 见附注 1) ----------
SELECT id, http_method_id, pattern
FROM backend_api
WHERE pattern LIKE '%*%'
ORDER BY pattern, http_method_id;

-- =====================================================================
-- 一、center-data qr 快链接口(5 条)  来源: QrController.java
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
-- 二、center-data home/quick-links(2 条)  来源: HomeQuickLinkController.java
-- =====================================================================
-- HomeQuickLinkController.java:46 @PutMapping("{id}")
UPDATE backend_api SET pattern = '/center-data/backend/home/quick-links/{id}', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links/*' AND http_method_id = 4;
-- HomeQuickLinkController.java:51 @DeleteMapping("{id}")
UPDATE backend_api SET pattern = '/center-data/backend/home/quick-links/{id}', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links/*' AND http_method_id = 6;

-- =====================================================================
-- 三、center-data ai-agents(3 条 pattern + 同行描述精修)  来源: AiAgentsController.java
-- =====================================================================
-- AiAgentsController.java:27 @GetMapping("conversations/{id}/messages")  — pattern 与描述同行修正
UPDATE backend_api SET pattern = '/center-data/backend/ai-agents/conversations/{id}/messages', description = '查询数据分析师会话的消息列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/*/messages' AND http_method_id = 1;
-- AiAgentsController.java:28 @PostMapping("conversations/{id}/messages")
UPDATE backend_api SET pattern = '/center-data/backend/ai-agents/conversations/{id}/messages', description = '保存数据分析师会话的消息', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/*/messages' AND http_method_id = 3;
-- AiAgentsController.java:29 @DeleteMapping("conversations/{id}")
UPDATE backend_api SET pattern = '/center-data/backend/ai-agents/conversations/{id}', description = '删除数据分析师会话', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/*' AND http_method_id = 6;

-- ---------- 附:ai-agents 无参 3 行占位文案精修(幂等,按 pattern 定位) ----------
UPDATE backend_api SET description = '查询数据分析师智能体列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/agents' AND http_method_id = 1;
UPDATE backend_api SET description = '查询数据分析师会话列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations' AND http_method_id = 1;
UPDATE backend_api SET description = '新建数据分析师会话', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations' AND http_method_id = 3;

-- ---------- 执行后验证 ----------
-- 1) 应返回 0 行(不再有 * 写法):
SELECT id, http_method_id, pattern FROM backend_api WHERE pattern LIKE '%*%';
-- 2) 修正行抽查(应返回 10 行, pattern 均含 {参数名}):
SELECT pattern, http_method_id, updated_at
FROM backend_api
WHERE pattern IN (
    '/center-data/backend/ai-agents/conversations/{id}',
    '/center-data/backend/ai-agents/conversations/{id}/messages',
    '/center-data/backend/home/quick-links/{id}',
    '/center-data/backend/qr/links/{id}',
    '/center-data/backend/qr/links/{id}/analytics',
    '/center-data/backend/qr/links/{id}/shares'
)
ORDER BY pattern, http_method_id;

-- =====================================================================
-- 附注(不在本 SQL 修改范围):
-- 1) 本文件按"线上带 * 共 10 条"的核对结论精简;若执行前核对发现 10 条之外的
--    * 行(如 ai-tdc 前缀), 一律按同一模式补一条 UPDATE:
--      UPDATE backend_api SET pattern = '<原pattern将*替换为{参数名}>', updated_at = NOW()
--      WHERE pattern = '<旧pattern带*>' AND http_method_id = <1GET/3POST/4PUT/6DELETE>;
--    参数名以对应 Controller 的 @PathVariable 声明为准。
-- 2) 已有 {参数名} 写法的行经核对与代码 @PathVariable 名称一致, 无需修改。
-- 3) 执行后 ai-tdc 进程内 callbackCache 仍持有旧 pattern, 需重启 ai-tdc(或触发
--    DynamicToolService.invalidateAllCache())后生效。
-- =====================================================================
