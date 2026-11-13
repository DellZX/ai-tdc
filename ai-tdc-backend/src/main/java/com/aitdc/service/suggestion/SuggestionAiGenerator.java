package com.aitdc.service.suggestion;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.mapper.UserProfileMapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.UserProfileFact;
import com.aitdc.service.permission.BackendOperationService;
import com.aitdc.service.permission.CapabilityApplicationService;
import com.aitdc.vo.CapabilityToolDescription;
import com.aitdc.vo.SuggestionItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 建议词个性化生成器：定时任务按「活跃用户」逐人生成专属建议词。
 *
 * <p>生成依据 = 该用户的画像事实（ai_td_user_profile）+ 近 30 天真实提问（ai_td_chat_history），
 * 能力清单按该用户权限过滤（禁止生成权限外的管理类词）。
 * 防幻觉硬约束：每条建议词必须映射清单中的真实工具（toolName 校验），
 * 与表内已有词去重（existingContents，含禁词黑名单），禁提无版权艺人。</p>
 *
 * @author ai-tdc
 * @date 2026-11-11
 */
@Service
public class SuggestionAiGenerator {

    private static final Logger log = LoggerFactory.getLogger(SuggestionAiGenerator.class);

    /** 单用户单次生成条数 */
    private static final int MAX_ITEMS = 10;
    /** 单条建议词最大长度（超出直接丢弃） */
    private static final int MAX_TEXT_LEN = 30;
    /** 注入 prompt 的能力清单条数上限（控 token） */
    private static final int MAX_TOOLS_IN_PROMPT = 60;
    /** 单条工具描述截断长度 */
    private static final int MAX_DESC_LEN = 60;
    /** 注入 prompt 的画像事实条数上限 */
    private static final int MAX_FACTS_IN_PROMPT = 20;
    /** 注入 prompt 的历史提问条数上限 */
    private static final int MAX_QUESTIONS_IN_PROMPT = 50;
    /** 单条提问截断长度 */
    private static final int MAX_QUESTION_LEN = 60;
    /** 生成依据的历史提问回看天数 */
    private static final int QUESTION_LOOKBACK_DAYS = 30;
    /** 历史提问读取条数上限 */
    private static final int QUESTION_QUERY_LIMIT = 200;

    private final ChatClient chatClient;
    private final CapabilityApplicationService capabilityApplicationService;
    private final BackendOperationService backendOperationService;
    private final UserProfileMapper userProfileMapper;
    private final ChatHistoryMapper chatHistoryMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** LLM 请求级超时：与自省总结同源配置，避免裸 chatClient 回退 60s 掐断推理模型长调用 */
    private final Duration openaiTimeout;

    public SuggestionAiGenerator(ChatClient chatClient,
                                 CapabilityApplicationService capabilityApplicationService,
                                 BackendOperationService backendOperationService,
                                 UserProfileMapper userProfileMapper,
                                 ChatHistoryMapper chatHistoryMapper,
                                 @Value("${spring.ai.openai.timeout:3600s}") Duration openaiTimeout) {
        this.chatClient = chatClient;
        this.capabilityApplicationService = capabilityApplicationService;
        this.backendOperationService = backendOperationService;
        this.userProfileMapper = userProfileMapper;
        this.chatHistoryMapper = chatHistoryMapper;
        this.openaiTimeout = openaiTimeout;
    }

    /**
     * 为单个用户生成专属建议词。
     *
     * @param userId           用户 id
     * @param existingContents 全部未删除词（任意归属）+ 已删除禁词黑名单，生成时避开
     * @return 校验通过的新词列表；无画像无提问（无法个性化）或 LLM 失败/全部无效时返回空列表
     */
    public List<SuggestionItem> generateForUser(Integer userId, Set<String> existingContents) {
        String profileText = buildProfileText(userId);
        String questionText = buildQuestionText(userId);
        // 冷启动兜底：无画像也无历史提问，无法个性化，交由全局存量词过渡
        if (profileText == null && questionText == null) {
            return List.of();
        }

        // 能力清单按该用户权限过滤：权限外工具（管理类等）不进入清单，从源头禁止编权限外词
        List<CapabilityToolDescription> tools;
        try {
            Set<String> authorities = backendOperationService.queryAuthorityNamesByUserId(userId);
            tools = capabilityApplicationService.listToolsForAuthorities(authorities);
        } catch (Exception e) {
            // 权限解析失败降级为空清单：宁可不生成，也不生成权限外的词
            log.warn("suggestion generate resolve authorities failed, userId={}, error={}", userId, e.getMessage());
            return List.of();
        }
        if (tools.isEmpty()) {
            log.warn("suggestion generate empty permitted tools, userId={}, skip", userId);
            return List.of();
        }

        try {
            String prompt = buildPrompt(profileText, questionText, tools);
            log.info("suggestion generate start, userId={}, tools={}, promptChars={}",
                userId, tools.size(), prompt.length());
            String content = chatClient.prompt().user(prompt)
                .options(OpenAiChatOptions.builder().timeout(openaiTimeout))
                .call().content();
            List<SuggestionItem> items = parse(content, tools, existingContents);
            log.info("suggestion generate done, userId={}, rawChars={}, validItems={}",
                userId, content == null ? 0 : content.length(), items.size());
            return items;
        } catch (Exception e) {
            log.warn("suggestion generate failed, userId={}, error={}", userId, e.getMessage());
            return List.of();
        }
    }

    /** 构建该用户的画像事实文本（stable 在前），无有效画像返回 null */
    private String buildProfileText(Integer userId) {
        List<UserProfileFact> facts = userProfileMapper.selectByUserId(userId);
        if (facts.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (UserProfileFact fact : facts) {
            if (count >= MAX_FACTS_IN_PROMPT) {
                break;
            }
            text.append("- ").append(fact.getFactKey()).append("：").append(fact.getFactValue()).append("\n");
            count++;
        }
        return text.isEmpty() ? null : text.toString();
    }

    /** 构建该用户近 30 天提问文本（仅 user 消息，去重截断），无提问返回 null */
    private String buildQuestionText(Integer userId) {
        LocalDateTime end = LocalDateTime.now();
        LocalDateTime start = end.minusDays(QUESTION_LOOKBACK_DAYS);
        List<ChatHistory> chats = chatHistoryMapper.selectByUserAndTimeRange(userId, start, end, QUESTION_QUERY_LIMIT);

        Set<String> uniqueQuestions = new LinkedHashSet<>();
        for (ChatHistory chat : chats) {
            if (!"user".equals(chat.getRole()) || chat.getContent() == null
                    || chat.getContent().getText() == null) {
                continue;
            }
            String question = chat.getContent().getText().trim();
            if (question.isEmpty()) {
                continue;
            }
            uniqueQuestions.add(abbreviate(question, MAX_QUESTION_LEN));
            if (uniqueQuestions.size() >= MAX_QUESTIONS_IN_PROMPT) {
                break;
            }
        }
        if (uniqueQuestions.isEmpty()) {
            return null;
        }
        return String.join("\n", uniqueQuestions);
    }

    /** 构建个性化生成 prompt：画像 + 历史提问 + 权限内能力清单，每条词必须可回溯 */
    private String buildPrompt(String profileText, String questionText, List<CapabilityToolDescription> tools) {
        String toolLines = tools.stream()
            .limit(MAX_TOOLS_IN_PROMPT)
            .map(t -> "- " + t.getToolName() + " | " + abbreviate(t.getDescription(), MAX_DESC_LEN))
            .reduce((a, b) -> a + "\n" + b)
            .orElse("");

        return """
                你是 AI-TDC 对话首页建议词生成器，为【一个具体用户】生成专属建议词。

                第一步先归纳：这个用户是谁、平时用 AI 做什么（依据下方画像事实与提问记录）；
                第二步基于归纳生成至多 %d 条建议词，引导他使用系统能力。

                要求：
                1. 每条建议词必须能回溯到画像事实或真实提问（围绕他常看的数据/常问的主题延伸），禁止凭能力清单凭空编造他可能不关心的方向
                2. 每条必须对应能力清单中的某个 toolName（写入 toolName 字段），禁止编造清单外的工具；清单已按该用户权限过滤，权限外的能力不要出现
                3. text 用该用户口吻的一句话请求，最多 %d 字，具体可执行，不要空泛
                4. 尽量覆盖不同工具，不要多条围绕同一个工具
                5. 禁止出现公司无版权的艺人名（如周杰伦/林俊杰），本司可用"许嵩"
                6. 只输出 JSON 数组，不要任何其他内容：[{"text":"...","toolName":"..."}]

                用户画像事实（可能为空）：
                %s

                该用户近 30 天提问记录（可能为空）：
                %s

                能力清单（已按该用户权限过滤，toolName | 描述）：
                %s
                """.formatted(MAX_ITEMS, MAX_TEXT_LEN,
            profileText == null ? "（暂无画像）" : profileText,
            questionText == null ? "（暂无提问记录）" : questionText,
            toolLines);
    }

    /** 解析 LLM 输出：剥围栏 → 逐条校验（长度/工具真实存在且权限内/避开已有词/去重） */
    private List<SuggestionItem> parse(String json, List<CapabilityToolDescription> tools,
                                       Set<String> existingContents) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        Set<String> toolNames = new HashSet<>();
        for (CapabilityToolDescription tool : tools) {
            toolNames.add(tool.getToolName());
        }
        Map<String, SuggestionItem> unique = new LinkedHashMap<>();
        try {
            JsonNode array = objectMapper.readTree(stripCodeFence(json));
            if (!array.isArray()) {
                return List.of();
            }
            for (JsonNode node : array) {
                String text = node.path("text").asText("").trim();
                String toolName = node.path("toolName").asText("").trim();
                // 硬校验：超长/编造工具名/与表内已有词重复（含禁词黑名单）/批次内重复的条目直接丢弃
                if (text.isEmpty() || text.length() > MAX_TEXT_LEN) {
                    continue;
                }
                if (toolName.isEmpty() || !toolNames.contains(toolName)) {
                    continue;
                }
                if (existingContents.contains(text) || unique.containsKey(text)) {
                    continue;
                }
                unique.put(text, new SuggestionItem(null, text, "ai", toolName, false));
            }
        } catch (Exception e) {
            log.warn("suggestion parse failed: {}", e.getMessage());
            return List.of();
        }
        return List.copyOf(unique.values());
    }

    /** 文本截断，超长补省略号 */
    private String abbreviate(String text, int maxLen) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen) + "…";
    }

    /** 去掉 LLM 输出可能包裹的 ```json ... ``` 围栏 */
    private String stripCodeFence(String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstLineEnd = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstLineEnd > 0 && lastFence > firstLineEnd) {
                return trimmed.substring(firstLineEnd + 1, lastFence).trim();
            }
        }
        return trimmed;
    }
}
