-- 工具可用性探活结果表（第 9 项：元数据回归探活）
-- 应用启动时会自动幂等建表（ToolHealthStore.onApplicationReady），本脚本用于手工初始化/对照
CREATE TABLE IF NOT EXISTS ai_td_tool_health (
    api_id      INTEGER PRIMARY KEY,
    tool_name   VARCHAR(160) NOT NULL DEFAULT '',
    path        VARCHAR(500) NOT NULL DEFAULT '',
    status      VARCHAR(16)  NOT NULL DEFAULT 'unknown',
    http_status INTEGER,
    error_msg   VARCHAR(500),
    latency_ms  INTEGER,
    fail_count  INTEGER      NOT NULL DEFAULT 0,
    checked_at  TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP    NOT NULL DEFAULT now()
);

COMMENT ON TABLE ai_td_tool_health IS '工具可用性探活结果（每日抽样真实调用，异常优先展示）';
COMMENT ON COLUMN ai_td_tool_health.status IS 'healthy/unavailable/no_permission/error/unknown';
COMMENT ON COLUMN ai_td_tool_health.fail_count IS '连续失败次数，成功清零';
