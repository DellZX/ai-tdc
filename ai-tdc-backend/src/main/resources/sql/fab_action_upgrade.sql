-- ============================================================================
-- 悬浮球动态功能点 + 需求单记录（一期）
-- 说明：
--   1) ai_td_fab_action：悬浮球环形功能点配置，admin 动态增删改；
--      action_type: ai_session(AI会话) / human_bridge(拉群找人,三期) / link(外链)
--      action_config 按 type 存不同 JSON：
--        ai_session    -> {"preset":"requirement-mining","openingMessage":"开场白"}
--        human_bridge  -> {"targetUserIds":["ou_xxx"],"groupNameTemplate":"[TDC-AI] {user}-{topic}"}
--        link          -> {"url":"https://..."}
--   2) ai_td_requirement_record：submit_requirement 工具提交的需求单本地镜像，
--      供二期审批状态轮询 / 驳回通知 / 续聊锚定使用（一期只写不读流程）
-- ============================================================================

CREATE TABLE IF NOT EXISTS ai_td_fab_action (
    id            BIGSERIAL PRIMARY KEY,
    action_key    VARCHAR(64) NOT NULL,
    name          VARCHAR(50) NOT NULL,
    icon          VARCHAR(100),
    color         VARCHAR(20),
    action_type   VARCHAR(20) NOT NULL,
    action_config JSONB,
    sort_order    INT NOT NULL DEFAULT 0,
    enabled       SMALLINT NOT NULL DEFAULT 1,
    is_deleted    SMALLINT NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- action_key 唯一（仅未删除的行参与唯一约束，兼容逻辑删除后重建同名）
CREATE UNIQUE INDEX IF NOT EXISTS uk_fab_action_key
    ON ai_td_fab_action (action_key) WHERE is_deleted = 0;
-- 悬浮球列表查询：enabled 过滤 + sort_order 排序
CREATE INDEX IF NOT EXISTS idx_fab_action_list
    ON ai_td_fab_action (enabled, sort_order);

COMMENT ON TABLE ai_td_fab_action IS '悬浮球环形功能点配置';
COMMENT ON COLUMN ai_td_fab_action.id IS '主键ID';
COMMENT ON COLUMN ai_td_fab_action.action_key IS '唯一标识，如 submit-requirement';
COMMENT ON COLUMN ai_td_fab_action.name IS '展示名称，如 提需求/提Bug/找研发';
COMMENT ON COLUMN ai_td_fab_action.icon IS 'antd 图标名（如 FileAddOutlined），前端按名渲染';
COMMENT ON COLUMN ai_td_fab_action.color IS '主题色（CSS 色值，可选）';
COMMENT ON COLUMN ai_td_fab_action.action_type IS '动作类型：ai_session/human_bridge/link';
COMMENT ON COLUMN ai_td_fab_action.action_config IS '类型化配置 JSONB';
COMMENT ON COLUMN ai_td_fab_action.sort_order IS '环形排序，小的靠前';
COMMENT ON COLUMN ai_td_fab_action.enabled IS '启用：1启用/0停用';
COMMENT ON COLUMN ai_td_fab_action.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_fab_action.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_fab_action.updated_at IS '更新时间';

CREATE TABLE IF NOT EXISTS ai_td_requirement_record (
    id                BIGSERIAL PRIMARY KEY,
    user_email        VARCHAR(100) NOT NULL,
    conversation_id   VARCHAR(128) NOT NULL,
    fab_action_id     BIGINT,
    category          VARCHAR(20) NOT NULL DEFAULT 'requirement',
    title             VARCHAR(200) NOT NULL,
    content           JSONB,
    feishu_app_token  VARCHAR(64) NOT NULL,
    feishu_record_id  VARCHAR(64) NOT NULL,
    status            VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    reject_reason     VARCHAR(1000),
    is_deleted        SMALLINT NOT NULL DEFAULT 0,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 二期轮询按状态扫描 PENDING 记录
CREATE INDEX IF NOT EXISTS idx_requirement_record_status
    ON ai_td_requirement_record (status, created_at);
-- 驳回续聊按会话定位
CREATE INDEX IF NOT EXISTS idx_requirement_record_conversation
    ON ai_td_requirement_record (conversation_id);

COMMENT ON TABLE ai_td_requirement_record IS '需求单提交记录（飞书多维表格本地镜像）';
COMMENT ON COLUMN ai_td_requirement_record.id IS '主键ID';
COMMENT ON COLUMN ai_td_requirement_record.user_email IS '提交人邮箱（center-data 账号，兼飞书通知地址）';
COMMENT ON COLUMN ai_td_requirement_record.conversation_id IS '澄清会话 id，驳回续聊锚点';
COMMENT ON COLUMN ai_td_requirement_record.fab_action_id IS '来源功能点 id（冗余追踪）';
COMMENT ON COLUMN ai_td_requirement_record.category IS '类别：requirement需求/bug缺陷';
COMMENT ON COLUMN ai_td_requirement_record.title IS '需求标题';
COMMENT ON COLUMN ai_td_requirement_record.content IS '需求卡全量 JSONB：背景/场景/验收标准';
COMMENT ON COLUMN ai_td_requirement_record.feishu_app_token IS '飞书多维表格 app_token';
COMMENT ON COLUMN ai_td_requirement_record.feishu_record_id IS '飞书表格记录 id，二期轮询定位键';
COMMENT ON COLUMN ai_td_requirement_record.status IS '状态：PENDING待审批/APPROVED通过/REJECTED驳回';
COMMENT ON COLUMN ai_td_requirement_record.reject_reason IS '驳回理由（二期审批回填）';
COMMENT ON COLUMN ai_td_requirement_record.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_requirement_record.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_requirement_record.updated_at IS '更新时间';

-- 初始内置功能点（提需求/提Bug 走 requirement-mining 预设）
INSERT INTO ai_td_fab_action (action_key, name, icon, color, action_type, action_config, sort_order, enabled)
VALUES
    ('submit-requirement', '提需求', 'FileAddOutlined', '#e51717', 'ai_session',
     '{"preset":"requirement-mining","openingMessage":"你好，我是需求梳理助手。请先简单描述一下你想解决的问题或想要的功能，我会通过几轮提问帮你把需求梳理清楚，最终形成一张正式需求卡提交给研发经理审批。"}'::jsonb,
     1, 1),
    ('submit-bug', '提Bug', 'BugOutlined', '#fa8c16', 'ai_session',
     '{"preset":"requirement-mining","openingMessage":"你好，我是问题收集助手。请描述一下你遇到的 Bug：在哪个页面、做了什么操作、预期与实际结果分别是什么。我会帮你把问题整理成规范的缺陷单提交。"}'::jsonb,
     2, 1)
ON CONFLICT (action_key) WHERE is_deleted = 0 DO NOTHING;
