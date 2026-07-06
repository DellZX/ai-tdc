-- ============================================================================
-- ai-tdc API Registration Script
-- Registers backend_api records and links them to the "ai-tdc:access" operation.
-- Idempotent: safe to run multiple times (uses ON DUPLICATE KEY UPDATE).
--
-- Prerequisites:
--   - backend_api has a unique key on (pattern, http_method_id)
--   - backend_operation has a unique key on (name)
--   - backend_api_operation has a unique key on (api_id, operation_id)
--
-- http_method_id mapping: GET=1, POST=3
-- ============================================================================

-- 1. Insert the "ai-tdc:access" operation (root node, parent_id = 0)
INSERT INTO backend_operation (parent_id, name, description, created_at, updated_at)
VALUES (0, 'ai-tdc:access', 'Access to ai-tdc service APIs', NOW(), NOW())
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- 2. Insert backend_api records for ai-tdc endpoints

-- POST /ai-tdc/chat/send — chat SSE streaming
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/chat/send', 3, 'Send chat message (SSE streaming)', NOW(), NOW())
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- GET /ai-tdc/agent/** — agent endpoints
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/agent/**', 1, 'Agent endpoints', NOW(), NOW())
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- POST /ai-tdc/music/** — music endpoints
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/music/**', 3, 'Music endpoints', NOW(), NOW())
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- GET /ai-tdc/mcp/** — MCP server endpoints
INSERT INTO backend_api (pattern, http_method_id, description, created_at, updated_at)
VALUES ('/ai-tdc/mcp/**', 1, 'MCP server endpoints', NOW(), NOW())
ON DUPLICATE KEY UPDATE updated_at = NOW();

-- 3. Link APIs to the "ai-tdc:access" operation via backend_api_operation
INSERT INTO backend_api_operation (api_id, operation_id, created_at, updated_at)
SELECT a.id, o.id, NOW(), NOW()
FROM backend_api a
JOIN backend_operation o ON o.name = 'ai-tdc:access'
WHERE a.pattern IN (
    '/ai-tdc/chat/send',
    '/ai-tdc/agent/**',
    '/ai-tdc/music/**',
    '/ai-tdc/mcp/**'
)
ON DUPLICATE KEY UPDATE updated_at = NOW();
