package com.aitdc.service.chat;

import java.util.List;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ChatHistoryContent;
import com.aitdc.model.ContentSegment;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.util.ControlCharSanitizer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 对话历史服务，统一以 PostgreSQL（JSONB 结构化）持久化并读取。
 *
 * <p>不维护 Redis 热缓存的原因：主链路每轮只需最近 20 条，PG 与应用同机且按
 * session_id 走索引，一次查询即可；原先缓存的 List 存的是同一份消息 JSON，
 * 省不掉 JSONB 反序列化开销，却要额外承担 fork/清空/过期等失效维护成本。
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

    private final ChatHistoryMapper chatHistoryMapper;
    private final ObjectMapper objectMapper;
    /** 删会话联动清理附件（用户上传 + AI 生成），FastDFS 本体由清理任务到期兜底 */
    private final com.aitdc.service.document.ChatAttachmentService attachmentService;

    public ChatHistoryService(ChatHistoryMapper chatHistoryMapper,
                              com.aitdc.service.document.ChatAttachmentService attachmentService) {
        this.chatHistoryMapper = chatHistoryMapper;
        this.objectMapper = new ObjectMapper();
        this.attachmentService = attachmentService;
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
        saveAssistantMessage(sessionId, userId, text, toolCalls, model, tokens, metadata, null);
    }

    /**
     * 保存 AI 助手消息（含工具调用记录、模型信息与内容时间线段落）。
     *
     * @param segments 内容时间线段落（可选，纯文本回复传 null 保持旧结构）
     */
    public void saveAssistantMessage(String sessionId, Integer userId, String text,
                                      List<ToolCallRecord> toolCalls, String model, Integer tokens,
                                      String metadata, List<ContentSegment> segments) {
        saveAssistantMessage(sessionId, userId, text, toolCalls, model, tokens, metadata, segments, null);
    }

    /**
     * 保存 AI 助手消息（完整参数）。
     *
     * @param digest 工具真实返回摘要（模型专用，落 content.digest 独立字段，
     *               前端不渲染；下一轮构建 LLM 上下文时拼接到 assistant 消息尾部）
     */
    public void saveAssistantMessage(String sessionId, Integer userId, String text,
                                      List<ToolCallRecord> toolCalls, String model, Integer tokens,
                                      String metadata, List<ContentSegment> segments, String digest) {
        // B 方案落库兜底：PG 的 jsonb/text 拒绝 \u0000（2026-10-20 事故，工具二进制
        // 混入 toolCalls 导致整轮回复落库失败）。所有入库字段统一清洗控制字符。
        // 同步剥除附件下载裸链接（模型把 /ai-tdc/chat/attachments/{id}/download 写进正文时，
        // 前端渲染成 <a>，用户点击是浏览器原生跳转不带 token 必 401；下载入口由附件卡片提供）
        text = stripAttachmentLinks(ControlCharSanitizer.sanitize(text));
        metadata = ControlCharSanitizer.sanitize(metadata);
        digest = ControlCharSanitizer.sanitize(digest);
        sanitizeToolCalls(toolCalls);
        sanitizeSegments(segments);

        ChatHistory record = buildRecord(sessionId, "assistant", userId, text, toolCalls, model, tokens, metadata);
        if (record.getContent() != null) {
            if (segments != null && !segments.isEmpty()) {
                record.getContent().setSegments(segments);
            }
            if (digest != null && !digest.isBlank()) {
                record.getContent().setDigest(digest);
            }
        }
        chatHistoryMapper.insert(record);
    }

    /** 清洗工具调用记录的展示字段（原地修改，后续事件表写入同样受益） */
    private void sanitizeToolCalls(List<ToolCallRecord> toolCalls) {
        if (toolCalls == null) {
            return;
        }
        for (ToolCallRecord record : toolCalls) {
            record.setName(ControlCharSanitizer.sanitize(record.getName()));
            record.setArgs(ControlCharSanitizer.sanitize(record.getArgs()));
            record.setResult(ControlCharSanitizer.sanitize(record.getResult()));
            record.setFullResult(ControlCharSanitizer.sanitize(record.getFullResult()));
        }
    }

    /** 清洗时间线段落：文本段与段内工具调用记录 */
    private void sanitizeSegments(List<ContentSegment> segments) {
        if (segments == null) {
            return;
        }
        for (ContentSegment segment : segments) {
            segment.setText(stripAttachmentLinks(ControlCharSanitizer.sanitize(segment.getText())));
            sanitizeToolCalls(segment.getToolCalls());
        }
    }

    /**
     * 附件下载裸链接（markdown 形式）：{@code [文件名](/ai-tdc/chat/attachments/{id}/download)}。
     * 该路径要求 Bearer 登录态，浏览器原生点击不带 token 必 401，故落库前统一剥成纯文本文件名，
     * 下载入口一律由前端附件卡片（tool_result 事件的 download_url 渲染）提供。
     * 包级可见：ChatApplicationService 的流中缓冲器复用同一正则。
     */
    static final java.util.regex.Pattern ATTACHMENT_MD_LINK_PATTERN = java.util.regex.Pattern.compile(
        "\\[([^\\]]*)\\]\\(/ai-tdc/chat/attachments/\\d+/download\\)");

    /** 剥除正文中的附件下载 markdown 链接，保留链接文本（即文件名）；其余链接不受影响。 */
    public static String stripAttachmentLinks(String text) {
        if (text == null || text.isEmpty() || !text.contains("/ai-tdc/chat/attachments/")) {
            return text;
        }
        return ATTACHMENT_MD_LINK_PATTERN.matcher(text).replaceAll("$1");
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
    }

    /**
     * 按当前用户可访问范围清空会话历史，并联动逻辑删除该会话附件。
     */
    public void clearHistoryByUser(String sessionId, Integer userId) {
        chatHistoryMapper.deleteBySessionIdAndUser(sessionId, userId);
        attachmentService.clearSessionAttachments(sessionId, userId);
    }

    /**
     * 会话 fork：把源会话最新 N 条历史复制到目标会话。
     *
     * <p>实现：调 {@link ChatHistoryMapper#forkSession} 在 DB 层 INSERT...SELECT 批量复制。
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
        return chatHistoryMapper.forkSession(sourceSessionId, targetSessionId, userId, keepCount);
    }

    // ======================== private ========================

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
