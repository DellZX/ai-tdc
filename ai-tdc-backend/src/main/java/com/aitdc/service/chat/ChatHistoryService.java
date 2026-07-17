package com.aitdc.service.chat;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.model.ChatHistory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 对话历史服务，结合 Redis 缓存与 MySQL 持久化。
 *
 * <p>Redis 用于快速读取最近对话上下文（List 结构，LPUSH/LRANGE），
 * MySQL 用于长期持久化存储。
 *
 * <p>Redis Key 设计：{@code ai_tdc:chat:{sessionId}} — List of JSON messages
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
     * 保存一条对话消息（同时写入 Redis 和 MySQL）。
     *
     * @param sessionId 会话ID
     * @param role      角色（user/assistant/system）
     * @param content   消息内容
     */
    public void saveMessage(String sessionId, String role, String content) {
        ChatHistory record = new ChatHistory();
        record.setSessionId(sessionId);
        record.setRole(role);
        record.setContent(content);
        chatHistoryMapper.insert(record);

        try {
            var msgNode = objectMapper.createObjectNode();
            msgNode.put("role", role);
            msgNode.put("content", content);
            if (record.getCreatedAt() != null) {
                msgNode.put("timestamp", record.getCreatedAt().toString());
            }
            String json = objectMapper.writeValueAsString(msgNode);
            String key = CHAT_KEY_PREFIX + sessionId;
            redisTemplate.opsForList().leftPush(key, json);
            redisTemplate.expire(key, REDIS_TTL_HOURS, TimeUnit.HOURS);
            redisTemplate.opsForList().trim(key, 0, MAX_RECENT_MESSAGES - 1);
        } catch (JsonProcessingException e) {
        }
    }

    /**
     * 获取会话的历史消息（优先从 Redis 读取，回退到 MySQL）。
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
     * 清空会话历史。
     */
    public void clearHistory(String sessionId) {
        chatHistoryMapper.deleteBySessionId(sessionId);
        redisTemplate.delete(CHAT_KEY_PREFIX + sessionId);
    }

    private ChatHistory fromJsonToChatHistory(String json) {
        try {
            JsonNode msgNode = objectMapper.readTree(json);
            ChatHistory history = new ChatHistory();
            history.setSessionId(null);
            history.setRole(msgNode.path("role").asText());
            history.setContent(msgNode.path("content").asText());
            return history;
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
