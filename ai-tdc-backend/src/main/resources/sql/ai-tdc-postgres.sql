-- ============================================================================
-- AI-TDC PostgreSQL 建表脚本
-- 数据库: ai_tdc (42.192.210.146:5432)
-- 包含: pgvector扩展、RAG文档向量、对话历史、MCP工具日志
-- 创建者: ai-tdc
-- 创建日期: 2026-07-07
-- ============================================================================

-- pgvector 扩展（需超级用户权限，Docker 镜像 pgvector/pgvector 已预装）
CREATE EXTENSION IF NOT EXISTS vector;

-- ============================================================================
-- RAG 文档向量存储表（使用 pgvector vector(1536) 类型）
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_rag_document (
    id          BIGSERIAL PRIMARY KEY,
    content     TEXT NOT NULL,
    source      VARCHAR(255) DEFAULT 'unknown',
    chunk_index INT DEFAULT 0,
    embedding   vector(1536),
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- HNSW 索引加速余弦相似度检索
CREATE INDEX IF NOT EXISTS idx_rag_embedding
    ON ai_td_rag_document USING hnsw (embedding vector_cosine_ops);

COMMENT ON TABLE ai_td_rag_document IS 'RAG文档向量存储表';
COMMENT ON COLUMN ai_td_rag_document.id IS '主键ID';
COMMENT ON COLUMN ai_td_rag_document.content IS '文本内容';
COMMENT ON COLUMN ai_td_rag_document.source IS '来源文件名';
COMMENT ON COLUMN ai_td_rag_document.chunk_index IS '分块索引';
COMMENT ON COLUMN ai_td_rag_document.embedding IS '嵌入向量(1536维)';
COMMENT ON COLUMN ai_td_rag_document.created_at IS '创建时间';

-- ============================================================================
-- 对话历史记录表
-- ============================================================================
-- content 为 JSONB，对标 OpenAI/Anthropic 消息结构：{"text":"消息文本", "toolCalls":[...]}
-- 每条消息独立一行，role 区分 user/assistant/system，session_id 维度归并对话
CREATE TABLE IF NOT EXISTS ai_td_chat_history (
    id          BIGSERIAL PRIMARY KEY,
    session_id  VARCHAR(128) NOT NULL,
    role        VARCHAR(20) NOT NULL,
    content     JSONB NOT NULL,
    user_id     BIGINT,
    model       VARCHAR(64),
    tokens      INTEGER,
    tool_calls  TEXT,
    metadata    JSONB,
    is_deleted  SMALLINT NOT NULL DEFAULT 0,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 联合索引：按会话查询历史 + 按用户列会话
CREATE INDEX IF NOT EXISTS idx_chat_session_id ON ai_td_chat_history (session_id);
CREATE INDEX IF NOT EXISTS idx_chat_created_at ON ai_td_chat_history (created_at);
CREATE INDEX IF NOT EXISTS idx_chat_user_session ON ai_td_chat_history (user_id, session_id, is_deleted);
CREATE INDEX IF NOT EXISTS idx_chat_session_created ON ai_td_chat_history (session_id, is_deleted, created_at);

COMMENT ON TABLE ai_td_chat_history IS 'AI对话历史记录';
COMMENT ON COLUMN ai_td_chat_history.id IS '主键ID';
COMMENT ON COLUMN ai_td_chat_history.session_id IS '会话ID';
COMMENT ON COLUMN ai_td_chat_history.role IS '角色：user/assistant/system';
COMMENT ON COLUMN ai_td_chat_history.content IS '消息内容(JSONB): {"text":"消息文本", "toolCalls":[...]}';
COMMENT ON COLUMN ai_td_chat_history.user_id IS '用户ID';
COMMENT ON COLUMN ai_td_chat_history.model IS 'AI模型名';
COMMENT ON COLUMN ai_td_chat_history.tokens IS 'token消耗';
COMMENT ON COLUMN ai_td_chat_history.tool_calls IS '工具调用记录JSON(冗余字段,主数据在content.toolCalls)';
COMMENT ON COLUMN ai_td_chat_history.metadata IS '元数据(JSONB)';
COMMENT ON COLUMN ai_td_chat_history.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_chat_history.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_chat_history.updated_at IS '更新时间';

-- ============================================================================
-- 会话事件日志表
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_agent_session_event (
    id            BIGSERIAL PRIMARY KEY,
    session_id    VARCHAR(128) NOT NULL,
    turn_id       VARCHAR(64) NOT NULL,
    user_id       BIGINT,
    event_type    VARCHAR(64) NOT NULL,
    event_payload JSONB NOT NULL,
    is_deleted    SMALLINT NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_session_event_session
    ON ai_td_agent_session_event (session_id, created_at);
CREATE INDEX IF NOT EXISTS idx_agent_session_event_turn
    ON ai_td_agent_session_event (turn_id, created_at);

COMMENT ON TABLE ai_td_agent_session_event IS 'AI会话事件日志';
COMMENT ON COLUMN ai_td_agent_session_event.id IS '主键ID';
COMMENT ON COLUMN ai_td_agent_session_event.session_id IS '会话ID';
COMMENT ON COLUMN ai_td_agent_session_event.turn_id IS '单轮对话ID';
COMMENT ON COLUMN ai_td_agent_session_event.user_id IS '用户ID';
COMMENT ON COLUMN ai_td_agent_session_event.event_type IS '事件类型';
COMMENT ON COLUMN ai_td_agent_session_event.event_payload IS '事件负载(JSONB)';
COMMENT ON COLUMN ai_td_agent_session_event.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_agent_session_event.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_agent_session_event.updated_at IS '更新时间';

-- ============================================================================
-- MCP工具调用日志表
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_mcp_tool_log (
    id            BIGSERIAL PRIMARY KEY,
    tool_name     VARCHAR(128) NOT NULL,
    input_params  TEXT,
    output_result TEXT,
    status        VARCHAR(20) NOT NULL DEFAULT 'success',
    duration_ms   BIGINT,
    caller        VARCHAR(128),
    error_msg     TEXT,
    session_id    VARCHAR(128),
    turn_id       VARCHAR(64),
    is_deleted    SMALLINT NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_mcp_tool_name ON ai_td_mcp_tool_log (tool_name);
CREATE INDEX IF NOT EXISTS idx_mcp_created_at ON ai_td_mcp_tool_log (created_at);
CREATE INDEX IF NOT EXISTS idx_mcp_turn ON ai_td_mcp_tool_log (turn_id);

COMMENT ON TABLE ai_td_mcp_tool_log IS 'MCP工具调用日志';
COMMENT ON COLUMN ai_td_mcp_tool_log.id IS '主键ID';
COMMENT ON COLUMN ai_td_mcp_tool_log.tool_name IS '工具名称';
COMMENT ON COLUMN ai_td_mcp_tool_log.input_params IS '输入参数JSON';
COMMENT ON COLUMN ai_td_mcp_tool_log.output_result IS '输出结果JSON';
COMMENT ON COLUMN ai_td_mcp_tool_log.status IS '调用状态：success/failed';
COMMENT ON COLUMN ai_td_mcp_tool_log.duration_ms IS '调用耗时毫秒';
COMMENT ON COLUMN ai_td_mcp_tool_log.caller IS '调用者标识';
COMMENT ON COLUMN ai_td_mcp_tool_log.error_msg IS '错误信息';
COMMENT ON COLUMN ai_td_mcp_tool_log.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_mcp_tool_log.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_mcp_tool_log.updated_at IS '更新时间';

-- ============================================================================
-- 数据沙箱 - 数据集主表（AI 对话中抓取的任意 URL 数据，结构化落库于此）
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_sandbox_dataset (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    source_url  VARCHAR(500),
    remark      VARCHAR(255),
    creator     VARCHAR(100),
    is_deleted  SMALLINT NOT NULL DEFAULT 0,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sandbox_dataset_name ON ai_td_sandbox_dataset (name);

COMMENT ON TABLE ai_td_sandbox_dataset IS '数据沙箱数据集主表';
COMMENT ON COLUMN ai_td_sandbox_dataset.id IS '主键ID';
COMMENT ON COLUMN ai_td_sandbox_dataset.name IS '数据集名称';
COMMENT ON COLUMN ai_td_sandbox_dataset.source_url IS '数据来源URL';
COMMENT ON COLUMN ai_td_sandbox_dataset.remark IS '备注';
COMMENT ON COLUMN ai_td_sandbox_dataset.creator IS '创建者';
COMMENT ON COLUMN ai_td_sandbox_dataset.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_sandbox_dataset.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_sandbox_dataset.updated_at IS '更新时间';

-- ============================================================================
-- 数据沙箱 - 数据行表（每条抓取的结构化数据，JSON 存储任意字段）
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_sandbox_record (
    id           BIGSERIAL PRIMARY KEY,
    dataset_id   BIGINT NOT NULL,
    content_json TEXT NOT NULL,
    created_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sandbox_record_dataset_id ON ai_td_sandbox_record (dataset_id);

COMMENT ON TABLE ai_td_sandbox_record IS '数据沙箱数据行表';
COMMENT ON COLUMN ai_td_sandbox_record.id IS '主键ID';
COMMENT ON COLUMN ai_td_sandbox_record.dataset_id IS '所属数据集ID';
COMMENT ON COLUMN ai_td_sandbox_record.content_json IS '结构化数据内容(JSON格式)';
COMMENT ON COLUMN ai_td_sandbox_record.created_at IS '创建时间';

-- ============================================================================
-- 定时任务配置表（对话驱动的定时抓取/任务）
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_scheduled_task (
    id                BIGSERIAL PRIMARY KEY,
    name              VARCHAR(100) NOT NULL,
    task_type         VARCHAR(30) NOT NULL,
    cron              VARCHAR(50) NOT NULL,
    target_url        VARCHAR(500),
    target_dataset_id BIGINT,
    save_data         BOOLEAN NOT NULL DEFAULT TRUE,
    user_id           INTEGER,
    remark            VARCHAR(255),
    status            VARCHAR(20) NOT NULL DEFAULT 'enabled',
    last_run_at       TIMESTAMP,
    created_by        VARCHAR(100),
    is_deleted        SMALLINT NOT NULL DEFAULT 0,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_scheduled_task_status ON ai_td_scheduled_task (status);
CREATE INDEX IF NOT EXISTS idx_scheduled_task_user ON ai_td_scheduled_task (user_id);

COMMENT ON TABLE ai_td_scheduled_task IS '定时任务配置表';
COMMENT ON COLUMN ai_td_scheduled_task.id IS '主键ID';
COMMENT ON COLUMN ai_td_scheduled_task.name IS '任务名称';
COMMENT ON COLUMN ai_td_scheduled_task.task_type IS '任务类型：crawl_show(抓取展示)/crawl_save(抓取入库沙箱)';
COMMENT ON COLUMN ai_td_scheduled_task.cron IS 'cron表达式(5段)';
COMMENT ON COLUMN ai_td_scheduled_task.target_url IS '目标抓取URL';
COMMENT ON COLUMN ai_td_scheduled_task.target_dataset_id IS '目标数据集ID(入库时)';
COMMENT ON COLUMN ai_td_scheduled_task.save_data IS '是否保存抓取数据：true入库数据沙箱，false仅飞书推送不落库';
COMMENT ON COLUMN ai_td_scheduled_task.user_id IS '归属用户ID，NULL 表示历史遗留任务';
COMMENT ON COLUMN ai_td_scheduled_task.remark IS '任务备注';
COMMENT ON COLUMN ai_td_scheduled_task.status IS '任务状态：enabled启用/disabled停用';
COMMENT ON COLUMN ai_td_scheduled_task.last_run_at IS '最近执行时间';
COMMENT ON COLUMN ai_td_scheduled_task.created_by IS '创建者';
COMMENT ON COLUMN ai_td_scheduled_task.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_scheduled_task.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_scheduled_task.updated_at IS '更新时间';

-- ============================================================================
-- 对话生成文档附件表（AI 调用文档生成工具产出的 Word/Excel/PDF 元数据）
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_chat_attachment (
    id          BIGSERIAL PRIMARY KEY,
    session_id  VARCHAR(128),
    turn_id     VARCHAR(64),
    user_id     BIGINT,
    file_name   VARCHAR(256) NOT NULL,
    file_type   VARCHAR(20) NOT NULL,
    file_path   VARCHAR(512) NOT NULL,
    file_size   BIGINT,
    status      VARCHAR(20) NOT NULL DEFAULT 'success',
    is_deleted  SMALLINT NOT NULL DEFAULT 0,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_attachment_user ON ai_td_chat_attachment (user_id, is_deleted, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_attachment_session ON ai_td_chat_attachment (session_id, is_deleted);

COMMENT ON TABLE ai_td_chat_attachment IS 'AI对话生成文档附件表';
COMMENT ON COLUMN ai_td_chat_attachment.id IS '主键ID';
COMMENT ON COLUMN ai_td_chat_attachment.session_id IS '会话ID(工具线程无法获取时可空)';
COMMENT ON COLUMN ai_td_chat_attachment.turn_id IS '单轮对话ID(工具线程无法获取时可空)';
COMMENT ON COLUMN ai_td_chat_attachment.user_id IS '归属用户ID(下载鉴权依据)';
COMMENT ON COLUMN ai_td_chat_attachment.file_name IS '文件名(展示用,已清洗非法字符)';
COMMENT ON COLUMN ai_td_chat_attachment.file_type IS '文件类型:docx/xlsx/pdf';
COMMENT ON COLUMN ai_td_chat_attachment.file_path IS '磁盘存储相对路径(相对存储根目录)';
COMMENT ON COLUMN ai_td_chat_attachment.file_size IS '文件大小(字节)';
COMMENT ON COLUMN ai_td_chat_attachment.status IS '状态:success/failed';
COMMENT ON COLUMN ai_td_chat_attachment.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_chat_attachment.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_chat_attachment.updated_at IS '更新时间';
