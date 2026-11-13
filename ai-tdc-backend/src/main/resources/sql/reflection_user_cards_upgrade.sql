-- 自省报告用户级细化升级脚本（2026-11-11）
-- 内容：ai_td_reflection_report 增加 user_cards_json 列（用户→问题→工具调用/失败/纠偏拦截明细）
-- 幂等：可重复执行；应用启动时 ensureSchemaColumns 也会自愈补列

ALTER TABLE ai_td_reflection_report ADD COLUMN IF NOT EXISTS user_cards_json TEXT;

COMMENT ON COLUMN ai_td_reflection_report.user_cards_json IS
    '用户明细 JSON 数组：[{"user_id","user_name","question_count","questions":[{"text","tool_calls","failed_calls","guard_events","tags"}],"worst_case"}]';
