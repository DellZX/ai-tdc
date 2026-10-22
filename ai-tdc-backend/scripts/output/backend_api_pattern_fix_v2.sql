-- =====================================================================
-- backend_api.pattern 通配符规范化 v2:pattern_fix(30 行)之后新增的 5 行
-- 来源: HomeQuickLinkController.java / AiAgentsController.java,
--       路径参数经代码核对均为 {id}(2026-10-22)
-- 执行库: center_data(测试库与线上库都要执行;幂等,按旧 * 写法定位)
-- 附带: ai-agents 3 条描述原文全部为「数据分析师原生页面」,顺手精修
-- =====================================================================

-- ---------- 执行前核对(应返回 5 行) ----------
SELECT id, http_method_id, pattern, description FROM backend_api WHERE pattern LIKE '%*%';

UPDATE backend_api SET pattern = '/center-data/backend/home/quick-links/{id}', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links/*' AND http_method_id = 4;
UPDATE backend_api SET pattern = '/center-data/backend/home/quick-links/{id}', updated_at = NOW() WHERE pattern = '/center-data/backend/home/quick-links/*' AND http_method_id = 6;
UPDATE backend_api SET pattern = '/center-data/backend/ai-agents/conversations/{id}/messages', description = '查询数据分析师会话的消息列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/*/messages' AND http_method_id = 1;
UPDATE backend_api SET pattern = '/center-data/backend/ai-agents/conversations/{id}/messages', description = '保存数据分析师会话的消息', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/*/messages' AND http_method_id = 3;
UPDATE backend_api SET pattern = '/center-data/backend/ai-agents/conversations/{id}', description = '删除数据分析师会话', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations/*' AND http_method_id = 6;

-- ---------- 附:ai-agents 无参 3 行占位文案精修(幂等,按 pattern 定位) ----------
UPDATE backend_api SET description = '查询数据分析师智能体列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/agents' AND http_method_id = 1;
UPDATE backend_api SET description = '查询数据分析师会话列表', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations' AND http_method_id = 1;
UPDATE backend_api SET description = '新建数据分析师会话', updated_at = NOW() WHERE pattern = '/center-data/backend/ai-agents/conversations' AND http_method_id = 3;

-- ---------- 执行后验证 ----------
-- 1) 应返回 0 行(无 * 残留):
SELECT id, http_method_id, pattern FROM backend_api WHERE pattern LIKE '%*%';
-- 2) 修正行抽查(应返回 5 行, pattern 均含 {id}):
SELECT pattern, http_method_id, description FROM backend_api
WHERE pattern IN ('/center-data/backend/home/quick-links/{id}',
                  '/center-data/backend/ai-agents/conversations/{id}',
                  '/center-data/backend/ai-agents/conversations/{id}/messages')
ORDER BY pattern, http_method_id;
