package com.aitdc.runtime.chat;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.model.ChatHistory;
import com.aitdc.service.chat.ChatHistoryService;
import com.aitdc.service.chat.SessionEventService;

/**
 * 长会话历史压缩器。
 *
 * <p>当历史条数超过 {@link ChatHistoryCompactionProperties#getTriggerThreshold()} 时，
 * 把前 N 条历史用 LLM 压缩成摘要，保留最近 K 条原文。
 * 摘要缓存在 Redis（key=ai_tdc:chat:summary:{sessionId}），避免每轮重算。</p>
 *
 * <p>重新触发压缩的条件：自上次压缩后新增条数 >= {@link ChatHistoryCompactionProperties#getNewTurnsToRecompact()}。
 * 用 Redis 计数器 `ai_tdc:chat:summary:{sessionId}:count` 记录已压缩的原始历史条数，
 * 当前历史条数 - 已压缩条数 > triggerThreshold + newTurnsToRecompact 才重算。</p>
 *
 * <p>失败处理：压缩 LLM 调用失败时不影响主链路，直接返回 notCompacted 用原文继续。</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Service
public class ChatHistoryCompactor {

    private static final Logger log = LoggerFactory.getLogger(ChatHistoryCompactor.class);

    private static final String SUMMARY_KEY_PREFIX = "ai_tdc:chat:summary:";
    private static final String COMPACTED_COUNT_KEY_PREFIX = "ai_tdc:chat:summary:compacted_count:";
    private static final long SUMMARY_TTL_HOURS = 72;
    /** 手动压缩时的历史读取上限（覆盖会话累计消息） */
    private static final int MANUAL_COMPACT_HISTORY_LIMIT = 100000;

    private final ChatClient chatClient;
    private final ChatHistoryCompactionProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final SessionEventService sessionEventService;
    private final ChatContextTokenEstimator tokenEstimator;
    private final ChatHistoryService chatHistoryService;

    public ChatHistoryCompactor(ChatClient chatClient,
                                ChatHistoryCompactionProperties properties,
                                StringRedisTemplate redisTemplate,
                                SessionEventService sessionEventService,
                                ChatContextTokenEstimator tokenEstimator,
                                ChatHistoryService chatHistoryService) {
        this.chatClient = chatClient;
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.sessionEventService = sessionEventService;
        this.tokenEstimator = tokenEstimator;
        this.chatHistoryService = chatHistoryService;
    }

    /**
     * 按需压缩会话历史（token 预算 + 条数双触发）。
     *
     * <p>触发条件（任一满足即压缩）：
     * <ul>
     *   <li>token 预算：会话累计历史估算 token 达到当前模型上下文窗口的
     *       {@link ChatHistoryCompactionProperties#getTokenBudgetRatio()}；</li>
     *   <li>条数兜底：历史条数超过
     *       {@link ChatHistoryCompactionProperties#getTriggerThreshold()}。</li>
     * </ul></p>
     *
     * @param sessionId 会话 id
     * @param history   原始历史（按时间正序，user/assistant 交替）
     * @param userId    用户 id（写事件用）
     * @param turnId    当前轮 id（写事件用）
     * @param model     当前模型名（决定上下文窗口；null 时用默认窗口）
     * @return 压缩结果，包含摘要 + 剩余原始历史
     */
    public CompactionResult compactIfNeeded(String sessionId, List<ChatHistory> history,
                                            Integer userId, String turnId, String model) {
        return compact(sessionId, history, userId, turnId, model, false);
    }

    /**
     * 手动压缩会话历史（忽略触发判断，直接压一次）。
     *
     * <p>由前端「上下文管理 Drawer」的压缩按钮触发：无论当前是否达到 70% token
     * 预算或条数阈值，都立即把前 N 条历史压成摘要并保留最近原文。</p>
     *
     * @param sessionId 会话 id
     * @param userId    用户 id
     * @param turnId    触发压缩的 turn id（写事件用，可为 null）
     * @param model     当前模型名
     * @return 压缩结果
     */
    public CompactionResult manualCompact(String sessionId, Integer userId, String turnId, String model) {
        List<ChatHistory> history = chatHistoryService.getHistoryByUser(sessionId, userId, MANUAL_COMPACT_HISTORY_LIMIT);
        return compact(sessionId, history, userId, turnId, model, true);
    }

    /**
     * 核心压缩逻辑。
     *
     * @param force 为 true 时强制压缩（跳过触发判断）；为 false 时按 token 预算 + 条数双触发
     */
    private CompactionResult compact(String sessionId, List<ChatHistory> history,
                                     Integer userId, String turnId, String model, boolean force) {
        if (history == null || history.isEmpty()) {
            return CompactionResult.notCompacted(history);
        }

        int totalSize = history.size();
        boolean tokenTriggered = force || isTokenBudgetExceeded(sessionId, userId, model);
        if (!tokenTriggered && totalSize <= properties.getTriggerThreshold()) {
            return CompactionResult.notCompacted(history);
        }

        // 检查是否已存在摘要缓存，避免每轮重算
        // key 带上 userId 维度，避免不同用户复用同一 sessionId 时串读他人摘要
        String summaryKey = scopedKey(SUMMARY_KEY_PREFIX, sessionId, userId);
        String countKey = scopedKey(COMPACTED_COUNT_KEY_PREFIX, sessionId, userId);
        Integer compactedCount = readCompactedCount(countKey);
        // 自上次压缩后新增条数（=totalSize - 已压缩条数 - keepRecent 中的最近部分）
        // 简化判定：若已压缩条数 > 0 且 totalSize - compactedCount < newTurnsToRecompact，复用旧摘要
        if (compactedCount != null && compactedCount > 0) {
            int newMessages = totalSize - compactedCount - properties.getKeepRecent();
            if (newMessages < properties.getNewTurnsToRecompact()) {
                String cached = readCachedSummary(summaryKey);
                if (cached != null) {
                    List<ChatHistory> recent = sliceRecent(history, compactedCount);
                    return new CompactionResult(cached, recent, true, totalSize, compactedCount);
                }
            }
        }

        // 触发新一次压缩：取前 compactWindow 条做摘要
        int compactSize = Math.min(properties.getCompactWindow(), totalSize - properties.getKeepRecent());
        if (compactSize <= 0) {
            return CompactionResult.notCompacted(history);
        }

        List<ChatHistory> toCompact = history.subList(0, compactSize);
        List<ChatHistory> recent = new java.util.ArrayList<>(history.subList(compactSize, totalSize));

        try {
            String summary = callLlmSummarize(toCompact);
            if (summary == null || summary.isBlank()) {
                log.warn("LLM summary is empty, fallback to original history: sessionId={}", sessionId);
                return CompactionResult.notCompacted(history);
            }

            // 截断超长摘要
            if (summary.length() > properties.getSummaryMaxChars()) {
                summary = summary.substring(0, properties.getSummaryMaxChars()) + "...";
            }

            cacheSummary(summaryKey, countKey, compactSize, summary);
            sessionEventService.logHistoryCompaction(
                sessionId, turnId, userId, totalSize, compactSize, recent.size(), summary.length()
            );
            return new CompactionResult(summary, recent, true, totalSize, compactSize);
        } catch (Exception e) {
            log.warn("Compact history failed, fallback to original: sessionId={}, error={}",
                sessionId, e.getMessage());
            return CompactionResult.notCompacted(history);
        }
    }

    /**
     * 调用 LLM 生成历史摘要。
     * prompt 明确要求：保留关键事实、用户意图、已调用工具与结论；丢弃寒暄/重复内容。
     *
     * <p>附件事实单独追加(2026-10-28 事故):摘要输入此前只含 text 纯文本,
     * 附件的 attachment_id/download_url 全部丢失,模型只记得"生成过 Excel",
     * 后续轮次凭印象宣称"文件已作为附件提供"却拿不出链接也不重新调用工具。</p>
     */
    private String callLlmSummarize(List<ChatHistory> toCompact) {
        StringBuilder dialog = new StringBuilder();
        for (ChatHistory item : toCompact) {
            if (item.getContent() == null || item.getContent().getText() == null) {
                continue;
            }
            String role = item.getRole() == null ? "unknown" : item.getRole();
            dialog.append(role).append(": ").append(item.getContent().getText()).append("\n");
            if ("assistant".equals(role)) {
                String attachmentFacts = extractAttachmentFacts(item.getToolCalls());
                if (attachmentFacts != null) {
                    dialog.append("[系统记录-本轮生成的附件(必须保留到摘要)] ").append(attachmentFacts).append("\n");
                }
            }
        }

        String prompt = """
            请把以下多轮对话历史压缩为一段简洁摘要，要求：
            1. 保留用户的关键意图、提问主题、提到的人名/歌曲名/平台/数据指标
            2. 保留助手已调用工具得到的关键结论与数据点
            3. 丢弃寒暄、重复内容、过程性说明
            4. 不超过 300 字，用要点形式
            5. 直接输出摘要，不要加"摘要："等前缀
            6. 对话中生成过的附件(Excel/Word/PDF 等)必须逐条保留:文件名、附件ID(attachment_id)、
               下载路径(download_url)原样保留,这是用户后续取回文件的唯一凭据,禁止省略或改写

            对话历史：
            %s
            """.formatted(dialog);

        return chatClient.prompt().user(prompt).call().content();
    }

    /** 附件关键信息提取正则:工具 result 常被截断成非法 JSON,正则比 JSON 解析更容错 */
    private static final java.util.regex.Pattern ATTACHMENT_ID_PATTERN =
        java.util.regex.Pattern.compile("\"attachment_id\"\\s*:\\s*(\\d+)");
    private static final java.util.regex.Pattern FILE_NAME_PATTERN =
        java.util.regex.Pattern.compile("\"file_name\"\\s*:\\s*\"([^\"]+)\"");
    private static final java.util.regex.Pattern DOWNLOAD_URL_PATTERN =
        java.util.regex.Pattern.compile("\"download_url\"\\s*:\\s*\"([^\"]+)\"");
    private static final java.util.regex.Pattern ROW_COUNT_PATTERN =
        java.util.regex.Pattern.compile("\"row_count\"\\s*:\\s*(\\d+)");

    /**
     * 从工具调用记录 JSON 中提取已生成附件的关键事实(每条附件一行)。
     *
     * @return 无附件时返回 null;有附件时形如
     *         "太合曲库…xlsx(附件ID=103,行数=69,下载路径=/ai-tdc/chat/attachments/103/download)"
     */
    private String extractAttachmentFacts(String toolCallsJson) {
        if (toolCallsJson == null || !toolCallsJson.contains("attachment_id")) {
            return null;
        }
        java.util.LinkedHashMap<Long, String> facts = new java.util.LinkedHashMap<>();
        java.util.regex.Matcher idMatcher = ATTACHMENT_ID_PATTERN.matcher(toolCallsJson);
        while (idMatcher.find()) {
            long id = Long.parseLong(idMatcher.group(1));
            if (facts.containsKey(id)) {
                continue;
            }
            // 以该 attachment_id 为起点向后截取一小段,在段内提取同行字段,避免跨调用错配
            int segStart = idMatcher.start();
            String segment = toolCallsJson.substring(segStart, Math.min(toolCallsJson.length(), segStart + 600));
            StringBuilder fact = new StringBuilder();
            java.util.regex.Matcher nameMatcher = FILE_NAME_PATTERN.matcher(segment);
            if (nameMatcher.find()) {
                fact.append(nameMatcher.group(1));
            }
            fact.append("(附件ID=").append(id);
            java.util.regex.Matcher rowMatcher = ROW_COUNT_PATTERN.matcher(segment);
            if (rowMatcher.find()) {
                fact.append(",行数=").append(rowMatcher.group(1));
            }
            java.util.regex.Matcher urlMatcher = DOWNLOAD_URL_PATTERN.matcher(segment);
            if (urlMatcher.find()) {
                fact.append(",下载路径=").append(urlMatcher.group(1));
            }
            fact.append(")");
            facts.put(id, fact.toString());
        }
        if (facts.isEmpty()) {
            return null;
        }
        return String.join("; ", facts.values());
    }

    private List<ChatHistory> sliceRecent(List<ChatHistory> history, int compactedCount) {
        if (compactedCount >= history.size()) {
            return List.of();
        }
        return new java.util.ArrayList<>(history.subList(compactedCount, history.size()));
    }

    /** 生成带用户维度的 key：{@code {prefix}{userId}:{sessionId}}；userId 为 null 时回退旧 key（仅 sessionId）。 */
    private String scopedKey(String prefix, String sessionId, Integer userId) {
        return userId == null ? prefix + sessionId : prefix + userId + ":" + sessionId;
    }

    private void cacheSummary(String summaryKey, String countKey, int compactedCount, String summary) {
        try {
            redisTemplate.opsForValue().set(summaryKey, summary, SUMMARY_TTL_HOURS, TimeUnit.HOURS);
            redisTemplate.opsForValue().set(countKey, String.valueOf(compactedCount),
                SUMMARY_TTL_HOURS, TimeUnit.HOURS);
        } catch (Exception e) {
            log.warn("Cache summary to Redis failed: {}", e.getMessage());
        }
    }

    private String readCachedSummary(String summaryKey) {
        try {
            return redisTemplate.opsForValue().get(summaryKey);
        } catch (Exception e) {
            log.warn("Read cached summary from Redis failed: {}", e.getMessage());
            return null;
        }
    }

    private Integer readCompactedCount(String countKey) {
        try {
            String value = redisTemplate.opsForValue().get(countKey);
            if (value == null || value.isBlank()) {
                return null;
            }
            return Integer.parseInt(value);
        } catch (Exception e) {
            log.warn("Read compacted count from Redis failed: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 判断会话累计历史是否已触及模型上下文窗口的 token 预算。
     *
     * <p>从 DB 读取该会话全量历史做估算，而非仅当前上下文（最近 20 条），
     * 从而把「会话整体是否过长」作为压缩依据，符合 70% 上下文压缩语义。</p>
     *
     * @param sessionId 会话 id
     * @param userId    用户 id（鉴权读历史）
     * @param model     当前模型名；null/未知时用默认窗口
     */
    private boolean isTokenBudgetExceeded(String sessionId, Integer userId, String model) {
        int maxTokens = resolveMaxContextTokens(model);
        if (maxTokens <= 0) {
            return false;
        }
        List<ChatHistory> allHistory;
        try {
            // 取足够大的上限，覆盖会话累计消息（单会话极少超 10 万条）
            allHistory = chatHistoryService.getHistoryByUser(sessionId, userId, 100000);
        } catch (Exception e) {
            log.warn("Load all history for token budget check failed: sessionId={}, error={}",
                sessionId, e.getMessage());
            return false;
        }
        int usedTokens = tokenEstimator.estimateHistory(allHistory);
        if (usedTokens <= 0) {
            return false;
        }
        return (double) usedTokens / maxTokens >= properties.getTokenBudgetRatio();
    }

    /**
     * 解析模型对应的上下文窗口（token 数）。未命中配置时返回默认窗口。
     */
    private int resolveMaxContextTokens(String model) {
        if (model == null || model.isBlank()) {
            return properties.getDefaultMaxContextTokens();
        }
        Integer max = properties.getModelMaxContextTokens().get(model);
        return max == null ? properties.getDefaultMaxContextTokens() : max;
    }

    /**
     * 查询会话当前上下文用量（供前端「上下文管理 Drawer」展示）。
     *
     * @param sessionId 会话 id
     * @param userId    用户 id
     * @param model     当前模型名（决定上下文窗口；null 时用默认窗口）
     * @return 用量信息：已用 token（估算）/上下文窗口/占比/历史条数
     */
    public ContextUsageQuery queryContextUsage(String sessionId, Integer userId, String model) {
        List<ChatHistory> allHistory;
        try {
            allHistory = chatHistoryService.getHistoryByUser(sessionId, userId, MANUAL_COMPACT_HISTORY_LIMIT);
        } catch (Exception e) {
            log.warn("Query all history for context usage failed: sessionId={}, error={}",
                sessionId, e.getMessage());
            allHistory = List.of();
        }
        int usedTokens = tokenEstimator.estimateHistory(allHistory);
        int maxTokens = resolveMaxContextTokens(model);
        return new ContextUsageQuery(usedTokens, maxTokens, allHistory.size());
    }

    /** 上下文用量查询结果（不可变传输对象） */
    public record ContextUsageQuery(int usedTokens, int maxTokens, int messageCount) {

        public double ratio() {
            return maxTokens <= 0 ? 0d : (double) usedTokens / maxTokens;
        }
    }

    /**
     * 暴露配置供 ChatRuntimeExecutor 检查是否启用（单元测试/调试用）。
     */
    public ChatHistoryCompactionProperties getProperties() {
        return properties;
    }
}
