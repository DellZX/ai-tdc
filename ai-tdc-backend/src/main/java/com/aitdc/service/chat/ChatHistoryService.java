package com.aitdc.service.chat;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ChatHistoryContent;
import com.aitdc.model.ToolCallRecord;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 对话历史服务，结合 Redis 缓存与 PostgreSQL 持久化。
 *
 * <p>Redis 用于快速读取最近对话上下文（List 结构，LPUSH/LRANGE），
 * PostgreSQL 用于长期持久化存储（JSONB 结构化）。
 *
 * <p>Redis Key 设计：{@code ai_tdc:chat:{sessionId}} — List of JSON messages
 *
 * <p>对标 OpenAI/Anthropic 标准：
 * <ul>
 *   <li>每条消息独立一行</li>
 *   <li>content 为 JSONB，包含 text + toolCalls</li>
 *   <li>history 查询返回按时间正序的消息列表</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Service
public class ChatHistoryService {

    private static final String CHAT_KEY_PREFIX = "ai_tdc:chat:";
    private static final int MAX_RECENT_MESSAGES = 20;
    private static final long REDIS_TTL_HOURS = 24;

    private final ChatHistoryMapper chatHistoryMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public ChatHistoryService(ChatHistoryMapper chatHistoryMapper,
                              StringRedisTemplate redisTemplate) {
        this.chatHistoryMapper = chatHistoryMapper;
        this.redisTemplate = redisTemplate;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 保存用户消息（纯文本）。
     *
     * @param sessionId 会话ID
     * @param userId    用户ID
     * @param content   用户消息文本
     */
    public void saveUserMessage(String sessionId, Integer userId, String content) {
        ChatHistory record = buildRecord(sessionId, "user", userId, content, null, null, null, null);
        chatHistoryMapper.insert(record);
        cacheToRedis(record);
    }

    /**
     * 保存 AI 助手消息（含工具调用记录、模型信息）。
     *
     * @param sessionId  会话ID
     * @param userId     用户ID
     * @param text       AI 回复文本
     * @param toolCalls  工具调用记录（可为 null）
     * @param model      模型名（可为 null）
     * @param tokens     token 消耗数（可为 null）
     */
    public void saveAssistantMessage(String sessionId, Integer userId, String text,
                                      List<ToolCallRecord> toolCalls, String model, Integer tokens,
                                      String metadata) {
        ChatHistory record = buildRecord(sessionId, "assistant", userId, text, toolCalls, model, tokens, metadata);
        chatHistoryMapper.insert(record);
        cacheToRedis(record);
    }

    /**
     * 获取会话的历史消息（优先从 Redis 读取，回退到 PostgreSQL）。
     *
     * <p>返回的消息按时间正序排列，可直接传给 Spring AI 的 messages() API。
     *
     * @param sessionId 会话ID
     * @param limit     最大返回条数
     * @return 按时间正序排列的消息列表
     */
    public List<ChatHistory> getHistory(String sessionId, int limit) {
        String key = CHAT_KEY_PREFIX + sessionId;
        List<String> jsonMessages = redisTemplate.opsForList().range(key, 0, limit - 1);
        if (jsonMessages != null && !jsonMessages.isEmpty()) {
            return jsonMessages.stream()
                .map(this::fromJsonToChatHistory)
                .filter(java.util.Objects::nonNull)
                .toList()
                .reversed();
        }
        return chatHistoryMapper.selectBySessionId(sessionId, limit);
    }

    /**
     * 获取会话的历史消息（带用户鉴权）。
     */
    public List<ChatHistory> getHistoryByUser(String sessionId, Integer userId, int limit) {
        return chatHistoryMapper.selectBySessionIdAndUser(sessionId, userId, limit);
    }

    /**
     * 统计会话中 role=user 的消息条数（即用户提问轮数，带用户鉴权）。
     *
     * <p>用于「会话超过 N 轮提醒更换新对话」的判定。</p>
     */
    public int countUserMessages(String sessionId, Integer userId) {
        return chatHistoryMapper.countBySessionAndRole(sessionId, userId, "user");
    }

    /**
     * 分页列出用户的会话（用于历史列表展示）。
     *
     * @param keyword 搜索关键词，非空时只返回会话内任意消息命中的会话
     */
    public List<ChatHistory> listUserSessions(Integer userId, int pageNum, int pageSize, String keyword) {
        int offset = (pageNum - 1) * pageSize;
        return chatHistoryMapper.listUserSessions(userId, offset, pageSize, keyword);
    }

    /**
     * 统计用户的会话总数（与 listUserSessions 过滤口径一致）。
     */
    public long countUserSessions(Integer userId, String keyword) {
        return chatHistoryMapper.countUserSessions(userId, keyword);
    }

    /**
     * 定位某会话在用户历史列表中的页码（按最近活跃时间倒序、每页 pageSize 条）。
     *
     * <p>用于前端打开历史抽屉时直接定位到当前会话所在页。
     * 会话不存在或无可见消息时计数为 0，返回第 1 页。
     */
    public int locateSessionPage(Integer userId, String sessionId, int pageSize) {
        int beforeCount = chatHistoryMapper.countSessionsBefore(userId, sessionId);
        return beforeCount / pageSize + 1;
    }

    /**
     * 清空会话历史。
     */
    public void clearHistory(String sessionId) {
        chatHistoryMapper.deleteBySessionId(sessionId);
        redisTemplate.delete(CHAT_KEY_PREFIX + sessionId);
    }

    /**
     * 按当前用户可访问范围清空会话历史。
     */
    public void clearHistoryByUser(String sessionId, Integer userId) {
        chatHistoryMapper.deleteBySessionIdAndUser(sessionId, userId);
        redisTemplate.delete(chatKey(sessionId, userId));
    }

    /**
     * 会话 fork：把源会话最新 N 条历史复制到目标会话。
     *
     * <p>实现：
     * <ol>
     *   <li>调 {@link ChatHistoryMapper#forkSession} 在 DB 层 INSERT...SELECT 批量复制</li>
     *   <li>从源会话读 forkedCount 条历史，LPUSH 到目标会话的 Redis List</li>
     * </ol>
     *
     * <p>注意：不复制事件流（ai_td_agent_session_event），新会话的事件从 fork 那一刻起独立写入。
     *
     * @param sourceSessionId 源会话 id
     * @param targetSessionId 目标会话 id
     * @param userId          当前用户 id
     * @param keepCount       保留的最新 N 条历史
     * @return 实际复制行数
     */
    public int forkSession(String sourceSessionId, String targetSessionId, Integer userId, int keepCount) {
        // 1. DB 批量复制
        int forkedCount = chatHistoryMapper.forkSession(sourceSessionId, targetSessionId, userId, keepCount);
        if (forkedCount <= 0) {
            return 0;
        }
        // 2. Redis 缓存重建：读目标会话最新 forkedCount 条历史，LPUSH 到目标 key
        //    用 selectBySessionIdAndUser 限定权限，避免读到其它用户私有数据
        List<ChatHistory> forkedHistory = chatHistoryMapper.selectBySessionIdAndUser(targetSessionId, userId, forkedCount);
        cacheForkedToRedis(targetSessionId, userId, forkedHistory);
        return forkedCount;
    }

    /**
     * 把 fork 出来的历史按时间正序 LPUSH 到目标会话的 Redis List。
     *
     * <p>LPUSH 是栈语义（后插在前），所以要先按时间正序遍历再 push，
     * 这样最新的一条会落在 List 头部，与 cacheToRedis 的语义保持一致。</p>
     */
    private void cacheForkedToRedis(String sessionId, Integer userId, List<ChatHistory> forkedHistory) {
        String key = chatKey(sessionId, userId);
        try {
            // 先清掉目标 key 残留数据，避免与 fork 内容混入
            redisTemplate.delete(key);
            for (ChatHistory record : forkedHistory) {
                var msgNode = objectMapper.createObjectNode();
                msgNode.put("role", record.getRole());
                msgNode.put("content", objectMapper.writeValueAsString(record.getContent()));
                if (record.getCreatedAt() != null) {
                    msgNode.put("timestamp", record.getCreatedAt().toString());
                }
                String json = objectMapper.writeValueAsString(msgNode);
                redisTemplate.opsForList().leftPush(key, json);
            }
            if (!forkedHistory.isEmpty()) {
                redisTemplate.expire(key, REDIS_TTL_HOURS, TimeUnit.HOURS);
                redisTemplate.opsForList().trim(key, 0, MAX_RECENT_MESSAGES - 1);
            }
        } catch (JsonProcessingException e) {
            // Redis 缓存失败不影响 fork 主流程，DB 已写入
        }
    }

    // ======================== private ========================

    /**
     * 生成带用户维度的 Redis key：{@code ai_tdc:chat:{userId}:{sessionId}}。
     * userId 为 null（历史/匿名路径）时回退到旧 key {@code ai_tdc:chat:{sessionId}}，
     * 从而隔离不同用户对同一 sessionId 的缓存，避免跨用户串读。
     */
    private String chatKey(String sessionId, Integer userId) {
        return userId == null
                ? CHAT_KEY_PREFIX + sessionId
                : CHAT_KEY_PREFIX + userId + ":" + sessionId;
    }

    private ChatHistory buildRecord(String sessionId, String role, Integer userId, String text,
                                     List<ToolCallRecord> toolCalls, String model, Integer tokens,
                                     String metadata) {
        ChatHistory record = new ChatHistory();
        record.setSessionId(sessionId);
        record.setRole(role);
        record.setUserId(userId);
        record.setModel(model);
        record.setTokens(tokens);
        record.setMetadata(metadata);

        ChatHistoryContent content = new ChatHistoryContent(text);
        if (toolCalls != null && !toolCalls.isEmpty()) {
            content.setToolCalls(toolCalls);
            try {
                record.setToolCalls(objectMapper.writeValueAsString(toolCalls));
            } catch (JsonProcessingException e) {
                // 序列化失败不影响主流程
            }
        }
        record.setContent(content);
        return record;
    }

    private void cacheToRedis(ChatHistory record) {
        try {
            var msgNode = objectMapper.createObjectNode();
            msgNode.put("role", record.getRole());
            msgNode.put("content", objectMapper.writeValueAsString(record.getContent()));
            if (record.getCreatedAt() != null) {
                msgNode.put("timestamp", record.getCreatedAt().toString());
            }
            String json = objectMapper.writeValueAsString(msgNode);
            String key = chatKey(record.getSessionId(), record.getUserId());
            redisTemplate.opsForList().leftPush(key, json);
            redisTemplate.expire(key, REDIS_TTL_HOURS, TimeUnit.HOURS);
            redisTemplate.opsForList().trim(key, 0, MAX_RECENT_MESSAGES - 1);
        } catch (JsonProcessingException e) {
            // Redis 缓存失败不影响主流程
        }
    }

    private ChatHistory fromJsonToChatHistory(String json) {
        try {
            var node = objectMapper.readTree(json);
            ChatHistory history = new ChatHistory();
            history.setRole(node.path("role").asText());
            String contentStr = node.path("content").asText();
            if (!contentStr.isEmpty()) {
                history.setContent(objectMapper.readValue(contentStr, ChatHistoryContent.class));
            }
            return history;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 将工具调用 JSON 字符串解析为 ToolCallRecord 列表（供历史回放使用）。
     */
    public List<ToolCallRecord> parseToolCalls(String toolCallsJson) {
        if (toolCallsJson == null || toolCallsJson.isEmpty()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(toolCallsJson, new TypeReference<List<ToolCallRecord>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }
}
