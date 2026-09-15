package com.aitdc.service.userprofile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.mapper.McpToolLogMapper;
import com.aitdc.mapper.UserProfileMapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.UserProfileFact;
import com.aitdc.vo.ToolTraceStat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 用户画像服务：记忆写入、提示词注入、每日 LLM 提炼。
 *
 * <p>三层能力：
 * <ol>
 *   <li><b>实时记忆</b>：对话中 AI 通过 rememberUserFact 工具直接写入；</li>
 *   <li><b>提示词注入</b>：构建 system prompt 时注入 stable 全量 + dynamic top3；</li>
 *   <li><b>每日沉淀</b>：凌晨定时把用户昨日对话交给 LLM 提炼成事实并合并。</li>
 * </ol></p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class UserProfileService {

    private static final Logger log = LoggerFactory.getLogger(UserProfileService.class);

    /** 稳定偏好注入上限 */
    private static final int MAX_STABLE_INJECT = 10;
    /** 动态关注注入条数（按 use_count 排序取 top） */
    private static final int MAX_DYNAMIC_INJECT = 3;
    /** 动态事实存储上限（超出裁剪最不活跃的） */
    private static final int MAX_DYNAMIC_KEEP = 30;
    /** 单次提炼允许的最大事实条数 */
    private static final int MAX_FACTS_PER_EXTRACT = 8;
    /** 提炼输入对话的最大字符数（超出截断） */
    private static final int MAX_DIALOG_CHARS = 20000;
    /** 手动提炼回看的天数 */
    private static final int MANUAL_EXTRACT_DAYS = 3;
    /** 单用户提炼读取的消息条数上限 */
    private static final int EXTRACT_MESSAGE_LIMIT = 500;

    private final UserProfileMapper userProfileMapper;
    private final ChatHistoryMapper chatHistoryMapper;
    private final McpToolLogMapper mcpToolLogMapper;
    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;

    public UserProfileService(UserProfileMapper userProfileMapper,
                              ChatHistoryMapper chatHistoryMapper,
                              McpToolLogMapper mcpToolLogMapper,
                              ChatClient chatClient) {
        this.userProfileMapper = userProfileMapper;
        this.chatHistoryMapper = chatHistoryMapper;
        this.mcpToolLogMapper = mcpToolLogMapper;
        this.chatClient = chatClient;
        this.objectMapper = new ObjectMapper();
    }

    // ==================== 记忆写入 ====================

    /**
     * 记住（或更新）一条用户事实：同 key 已存在则覆盖 value，否则新增。
     *
     * @return 提示文案（供工具直接返回给模型）
     */
    public String rememberFact(Integer userId, String factKey, String factValue, String factType, String source) {
        UserProfileFact existing = userProfileMapper.selectByKey(userId, factKey);
        if (existing != null) {
            userProfileMapper.updateFact(existing.getId(), factValue, factType);
        } else {
            UserProfileFact record = new UserProfileFact();
            record.setUserId(userId);
            record.setFactKey(factKey);
            record.setFactValue(factValue);
            record.setFactType(factType);
            record.setSource(source);
            userProfileMapper.insert(record);
        }
        if (UserProfileFact.TYPE_DYNAMIC.equals(factType)) {
            userProfileMapper.trimDynamicFacts(userId, MAX_DYNAMIC_KEEP);
        }
        return "已记住：" + factKey + " → " + factValue;
    }

    /** 按 key 忘记一条事实 */
    public boolean forgetFact(Integer userId, String factKey) {
        UserProfileFact existing = userProfileMapper.selectByKey(userId, factKey);
        if (existing == null) {
            return false;
        }
        userProfileMapper.deleteByIdAndUser(existing.getId(), userId);
        return true;
    }

    /** 按 id 忘记一条事实（校验属主） */
    public boolean forgetFactById(Integer userId, Long id) {
        return userProfileMapper.deleteByIdAndUser(id, userId) > 0;
    }

    /** 用户全部有效画像（stable 在前） */
    public List<UserProfileFact> listFacts(Integer userId) {
        return userProfileMapper.selectByUserId(userId);
    }

    // ==================== 提示词注入 ====================

    /**
     * 构建注入 system prompt 的画像段。
     *
     * <p>stable 全量（≤10 条）+ dynamic 按 use_count 取 top3；
     * 被注入的 dynamic 条目累加 use_count（作为活跃度信号）。</p>
     *
     * @return 画像段文本；无任何画像时返回 null
     */
    public String buildProfileSegment(Integer userId) {
        List<UserProfileFact> facts = userProfileMapper.selectByUserId(userId);
        if (facts.isEmpty()) {
            return null;
        }

        StringBuilder segment = new StringBuilder();
        int stableCount = 0;
        int dynamicCount = 0;
        for (UserProfileFact fact : facts) {
            boolean stable = UserProfileFact.TYPE_STABLE.equals(fact.getFactType());
            if (stable && stableCount >= MAX_STABLE_INJECT) {
                continue;
            }
            if (!stable && dynamicCount >= MAX_DYNAMIC_INJECT) {
                continue;
            }
            if (stable) {
                stableCount++;
            } else {
                dynamicCount++;
                userProfileMapper.increaseUseCount(fact.getId());
            }
            segment.append("- ").append(fact.getFactKey()).append("：").append(fact.getFactValue()).append("\n");
        }

        if (segment.isEmpty()) {
            return null;
        }
        return segment.toString();
    }

    // ==================== 每日沉淀 ====================

    /**
     * 每日画像沉淀：对昨日有对话的用户逐个提炼。
     *
     * @return 摘要信息（处理用户数 / 成功数）
     */
    public String runDailyExtraction() {
        LocalDateTime startTime = LocalDate.now().minusDays(1).atStartOfDay();
        LocalDateTime endTime = LocalDate.now().atStartOfDay();
        List<Integer> userIds = chatHistoryMapper.selectActiveUserIds(startTime, endTime);
        if (userIds.isEmpty()) {
            log.info("daily profile extraction skipped, no active users");
            return "昨日无活跃用户，跳过提炼";
        }

        int success = 0;
        for (Integer userId : userIds) {
            try {
                List<ChatHistory> chats =
                    chatHistoryMapper.selectByUserAndTimeRange(userId, startTime, endTime, EXTRACT_MESSAGE_LIMIT);
                int extracted = extractFactsFromChats(userId, chats);
                if (extracted > 0) {
                    success++;
                }
            } catch (Exception e) {
                // 单用户失败不影响其他用户
                log.warn("daily profile extraction failed, userId={}, error={}", userId, e.getMessage());
            }
        }
        String result = "画像提炼完成：活跃用户 " + userIds.size() + "，有新画像 " + success;
        log.info("daily profile extraction done, {}", result);
        return result;
    }

    /**
     * 手动触发提炼（管理接口）：回看该用户最近 3 天对话。
     *
     * @return 提炼结果文案
     */
    public String extractRecentForUser(Integer userId) {
        LocalDateTime endTime = LocalDate.now().plusDays(1).atStartOfDay();
        LocalDateTime startTime = LocalDate.now().minusDays(MANUAL_EXTRACT_DAYS).atStartOfDay();
        List<ChatHistory> chats =
            chatHistoryMapper.selectByUserAndTimeRange(userId, startTime, endTime, EXTRACT_MESSAGE_LIMIT);
        if (chats.isEmpty()) {
            return "最近没有对话记录，无需提炼";
        }
        int extracted = extractFactsFromChats(userId, chats);
        return "提炼完成，本次更新 " + extracted + " 条画像";
    }

    /**
     * 调用 LLM 从对话与工具轨迹中提炼用户事实并合并入库。
     *
     * @return 实际写入（新增或更新）的事实条数
     */
    private int extractFactsFromChats(Integer userId, List<ChatHistory> chats) {
        String dialog = buildDialogText(chats);
        if (dialog.isBlank()) {
            return 0;
        }

        String toolTrace = buildToolTraceText(chats);

        String prompt = """
                你是用户画像提取器。请从以下对话与工具调用行为中提取该用户的稳定偏好与近期关注点。

                要求：
                1. type=stable：长期不变的偏好（如常用平台、偏好的输出格式、关注业务领域、称呼习惯）
                2. type=dynamic：近期关注的具体对象（如最近常查的歌曲/艺人/榜单/数据主题）
                3. 工具调用行为也视为画像信号：反复调用某类工具（如总查某平台榜单、反复查同一艺人）说明近期关注，可提炼为 dynamic 事实
                4. key 用简短中文（2-6 字），如"常用平台""关注艺人""输出偏好"
                5. value 是一句话事实，不要出现"用户"开头，直接描述（如"主要看 QQ 音乐和网易云的数据"）
                6. 与对话内容无关的事实不要提取；没有可提取的就输出 []
                7. 最多 %d 条

                只输出 JSON 数组，格式：[{"key":"...","value":"...","type":"stable 或 dynamic"}]，不要任何其他内容。

                工具调用行为：
                %s

                对话内容：
                %s
                """.formatted(MAX_FACTS_PER_EXTRACT, toolTrace, dialog);

        String response = chatClient.prompt().user(prompt).call().content();
        return mergeExtractedFacts(userId, response);
    }

    /**
     * 把该用户对话涉及会话的工具调用聚合成文本（供提炼"搜了很多次才知道"的行为事实）。
     * 工具日志表无 user_id，通过对话 session_id 关联；无调用记录时返回占位文案。
     */
    private String buildToolTraceText(List<ChatHistory> chats) {
        List<String> sessionIds = chats.stream()
            .map(ChatHistory::getSessionId)
            .filter(sid -> sid != null && !sid.isBlank())
            .distinct()
            .toList();
        if (sessionIds.isEmpty()) {
            return "（无工具调用记录）";
        }
        List<ToolTraceStat> stats = mcpToolLogMapper.selectToolStatsBySessions(sessionIds);
        if (stats.isEmpty()) {
            return "（无工具调用记录）";
        }

        StringBuilder text = new StringBuilder();
        for (ToolTraceStat stat : stats) {
            text.append("- ").append(stat.toolName())
                .append("：调用 ").append(stat.totalCalls())
                .append(" 次，失败 ").append(stat.failedCalls()).append(" 次\n");
        }
        return text.toString();
    }

    /** 把对话列表拼成文本（只保留 user/assistant 的文字，超长截断） */
    private String buildDialogText(List<ChatHistory> chats) {
        StringBuilder dialog = new StringBuilder();
        for (ChatHistory chat : chats) {
            if (chat.getContent() == null || chat.getContent().getText() == null) {
                continue;
            }
            String role = "assistant".equals(chat.getRole()) ? "助手" : "用户";
            dialog.append(role).append(": ").append(chat.getContent().getText()).append("\n");
            if (dialog.length() >= MAX_DIALOG_CHARS) {
                return dialog.substring(0, MAX_DIALOG_CHARS);
            }
        }
        return dialog.toString();
    }

    /** 解析 LLM 输出的 JSON 数组并逐条 upsert */
    private int mergeExtractedFacts(Integer userId, String llmResponse) {
        if (llmResponse == null || llmResponse.isBlank()) {
            return 0;
        }
        String json = stripCodeFence(stripThinkSegment(llmResponse.trim()));

        // 容错：截取第一个 '[' 到最后一个 ']'，兼容 JSON 前后残留的多余文字
        int arrayStart = json.indexOf('[');
        int arrayEnd = json.lastIndexOf(']');
        if (arrayStart >= 0 && arrayEnd > arrayStart) {
            json = json.substring(arrayStart, arrayEnd + 1);
        }

        JsonNode array;
        try {
            array = objectMapper.readTree(json);
        } catch (Exception e) {
            log.warn("profile extraction parse failed, userId={}, raw={}", userId,
                json.length() > 1000 ? json.substring(0, 1000) : json);
            return 0;
        }
        if (!array.isArray()) {
            return 0;
        }

        int merged = 0;
        for (JsonNode item : array) {
            String key = item.path("key").asText("").trim();
            // 值里的换行/多空白压成单空格，避免 LLM 输出把词条拆断（如"高\n频"）
            String value = item.path("value").asText("").replaceAll("\\s+", " ").trim();
            String type = item.path("type").asText(UserProfileFact.TYPE_DYNAMIC).trim();
            if (key.isEmpty() || value.isEmpty()) {
                continue;
            }
            if (!UserProfileFact.TYPE_STABLE.equals(type)) {
                type = UserProfileFact.TYPE_DYNAMIC;
            }
            rememberFact(userId, key, value, type, "llm");
            merged++;
        }
        return merged;
    }

    /** 去掉思考型模型输出的 think 标签段，只保留答案部分 */
    private String stripThinkSegment(String text) {
        int end = text.lastIndexOf("</think>");
        if (end >= 0) {
            int start = text.indexOf("<think>");
            if (start >= 0 && start < end) {
                return text.substring(end + "</think>".length()).trim();
            }
        }
        return text;
    }

    /** 去掉 LLM 输出可能包裹的 ```json ... ``` 围栏 */
    private String stripCodeFence(String text) {
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstLineEnd > 0 && lastFence > firstLineEnd) {
                return text.substring(firstLineEnd + 1, lastFence).trim();
            }
        }
        return text;
    }
}
