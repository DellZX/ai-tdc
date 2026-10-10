-- ============================================================
-- 工具元数据注册中心（Tool Registry）— v2 新结构
-- 库：ai-tdc PostgreSQL（aiTdcDataSource，10.10.101.17:5432/ai_tdc）
-- 说明：
--   1. 注册中心只存动态工具（tool_key=dynamic:<apiId>，与 backend_api 一小时同步），
--      静态工具不进表（检索走 ToolCatalog 词法，启动自愈 deleteStaticEntries 兜底）
--   2. tool_key/tool_type 冗余列退役：唯一冲突键改 api_id，类型区分由
--      source（auto_dynamic/manual/ai）承担
--   3. 新列 http_method/path/operation_names：动态工具运行时调用依据
--      （method+path 发请求，operation_names 做权限判定）
--   4. embedding 为可选增强：为空时 search_tools 自动降级纯词法检索
-- 幂等：全新库 / 旧结构库 / 重复执行三种场景均可直接跑；
--       后端启动自愈 DDL（ToolRegistryStore.onApplicationReady）与本文件同构
-- ============================================================

-- 1) 新结构兜底建表（全新库直接建成 v2；旧库已有表则跳过，走下面迁移）
CREATE TABLE IF NOT EXISTS ai_td_tool_registry (
    id              BIGSERIAL PRIMARY KEY,
    api_id          INTEGER       NOT NULL,                  -- backend_api.id，表内唯一冲突键
    tool_name       VARCHAR(160)  NOT NULL DEFAULT '',       -- 运行时工具名（generateToolName slug）
    description     VARCHAR(2000) NOT NULL DEFAULT '',       -- 检索主文本（权重 3）
    keywords        VARCHAR(500)  NOT NULL DEFAULT '',       -- 用户语言关键词（如"演出/秀动/大麦/对比"）
    param_desc      JSONB         DEFAULT '{}',              -- {"参数名":"中文描述"}，调用阶段注入 schema
    status          VARCHAR(16)   NOT NULL DEFAULT 'enabled', -- enabled / disabled
    source          VARCHAR(16)   NOT NULL DEFAULT 'auto_dynamic', -- auto_dynamic / ai / manual
    http_method     VARCHAR(8)    NOT NULL DEFAULT '',       -- GET/POST/...（运行时调用依据）
    path            VARCHAR(512)  NOT NULL DEFAULT '',       -- backend_api.pattern 原样（含 {param} 占位）
    operation_names VARCHAR(2000) NOT NULL DEFAULT '',       -- 关联权限 operation 名集合（逗号分隔）
    embedding       vector(1536),
    created_at      TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2) 旧结构迁移（tool_type 列存在才执行，保证全新库不报错）
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_name = 'ai_td_tool_registry' AND column_name = 'tool_type') THEN
        -- 清退静态行：注册中心只存动态工具
        DELETE FROM ai_td_tool_registry WHERE tool_type = 'static';
        DELETE FROM ai_td_tool_registry WHERE api_id IS NULL;
        -- 删冗余列与旧索引
        ALTER TABLE ai_td_tool_registry DROP COLUMN IF EXISTS tool_key;
        ALTER TABLE ai_td_tool_registry DROP COLUMN IF EXISTS tool_type;
        DROP INDEX IF EXISTS idx_tool_registry_type_status;
        DROP INDEX IF EXISTS idx_tool_registry_api_id;
    END IF;
END $$;

-- 3) 唯一冲突键：api_id（upsert 的 ON CONFLICT 依据，manual 行防覆盖）
CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_registry_api_id
    ON ai_td_tool_registry (api_id);

-- 4) 状态过滤索引（检索侧 WHERE status='enabled'）
CREATE INDEX IF NOT EXISTS idx_tool_registry_status
    ON ai_td_tool_registry (status);

-- 5) 语义向量索引（HNSW，余弦距离）
CREATE INDEX IF NOT EXISTS idx_tool_registry_embedding
    ON ai_td_tool_registry USING hnsw (embedding vector_cosine_ops);

-- 6) 旧库列补齐（已建 v2 表时为空操作；老版本中途升级兜底）
ALTER TABLE ai_td_tool_registry ADD COLUMN IF NOT EXISTS http_method VARCHAR(8) NOT NULL DEFAULT '';
ALTER TABLE ai_td_tool_registry ADD COLUMN IF NOT EXISTS path VARCHAR(512) NOT NULL DEFAULT '';
ALTER TABLE ai_td_tool_registry ADD COLUMN IF NOT EXISTS operation_names VARCHAR(2000) NOT NULL DEFAULT '';
