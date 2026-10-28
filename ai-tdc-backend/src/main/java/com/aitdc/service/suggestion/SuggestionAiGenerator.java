package com.aitdc.service.suggestion;

import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.aitdc.service.permission.CapabilityApplicationService;
import com.aitdc.vo.CapabilityToolDescription;
import com.aitdc.vo.SuggestionItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 建议词批量生成器：由定时任务每晚调用一次，按全量能力清单调 LLM 生成一批建议词。
 *
 * <p>防幻觉硬约束：每条建议词必须映射能力清单中的真实工具（toolName 校验），
 * 与表内已有词去重（existingContents），禁提无版权艺人。
 * 生成结果交由调用方落库（ai_td_suggestion，source=ai），
 * 查询侧按曝光/点击去重，不再走实时生成链路。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
@Service
public class SuggestionAiGenerator {

    private static final Logger log = LoggerFactory.getLogger(SuggestionAiGenerator.class);

    /** 单次批量生成条数 */
    private static final int MAX_ITEMS = 30;
    /** 单条建议词最大长度（超出直接丢弃） */
    private static final int MAX_TEXT_LEN = 30;
    /** 注入 prompt 的能力清单条数上限（接口多时截断，控 token） */
    private static final int MAX_TOOLS_IN_PROMPT = 60;
    /** 单条工具描述截断长度 */
    private static final int MAX_DESC_LEN = 60;

    private final ChatClient chatClient;
    private final CapabilityApplicationService capabilityApplicationService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** LLM 请求级超时：与自省总结同源配置，避免裸 chatClient 回退 60s 掐断推理模型长调用 */
    private final Duration openaiTimeout;

    public SuggestionAiGenerator(ChatClient chatClient,
                                 CapabilityApplicationService capabilityApplicationService,
                                 @Value("${spring.ai.openai.timeout:3600s}") Duration openaiTimeout) {
        this.chatClient = chatClient;
        this.capabilityApplicationService = capabilityApplicationService;
        this.openaiTimeout = openaiTimeout;
    }

    /**
     * 批量生成一批建议词（定时任务专用，无登录身份依赖）。
     *
     * @param existingContents 表内已有词集合（含停用），生成时避开重复
     * @return 校验通过的新词列表；LLM 失败/全部无效时返回空列表
     */
    public List<SuggestionItem> generateBatch(Set<String> existingContents) {
        List<CapabilityToolDescription> tools = capabilityApplicationService.listAllTools();
        if (tools.isEmpty()) {
            log.warn("suggestion batch generate empty tools, skip");
            return List.of();
        }
        try {
            String prompt = buildPrompt(tools);
            log.info("suggestion batch generate start, tools={}, promptChars={}",
                tools.size(), prompt.length());
            String content = chatClient.prompt().user(prompt)
                .options(OpenAiChatOptions.builder().timeout(openaiTimeout))
                .call().content();
            List<SuggestionItem> items = parse(content, tools, existingContents);
            log.info("suggestion batch generate done, rawChars={}, validItems={}",
                content == null ? 0 : content.length(), items.size());
            return items;
        } catch (Exception e) {
            log.warn("suggestion batch generate failed: {}", e.getMessage());
            return List.of();
        }
    }

    /** 构建生成 prompt：全量能力清单 + 避开已有词等硬约束 */
    private String buildPrompt(List<CapabilityToolDescription> tools) {
        // 能力清单压成单行并截断：控 token，描述取前缀即可
        String toolLines = tools.stream()
            .limit(MAX_TOOLS_IN_PROMPT)
            .map(t -> "- " + t.getToolName() + " | " + abbreviate(t.getDescription()))
            .reduce((a, b) -> a + "\n" + b)
            .orElse("");

        return """
                你是 AI-TDC 对话首页建议词生成器。请根据能力清单生成至多 %d 条口语化建议词，引导用户触发真实能力。

                要求：
                1. 每条必须对应能力清单中的某个 toolName（写入 toolName 字段），禁止编造清单外的工具
                2. text 用用户口吻的一句话请求，最多 %d 字，具体可执行，不要空泛
                3. 尽量覆盖不同工具分散推荐，不要多条围绕同一个工具
                4. 禁止出现公司无版权的艺人名（如周杰伦/林俊杰），本司可用"许嵩"
                5. 只输出 JSON 数组，不要任何其他内容：[{"text":"...","toolName":"..."}]

                能力清单（toolName | 描述）：
                %s
                """.formatted(MAX_ITEMS, MAX_TEXT_LEN, toolLines);
    }

    /** 解析 LLM 输出：剥围栏 → 逐条校验（长度/工具真实存在/避开已有词/去重） */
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
                // 硬校验：超长/编造工具名/与表内已有词重复/批次内重复的条目直接丢弃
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
            log.warn("suggestion batch parse failed: {}", e.getMessage());
            return List.of();
        }
        return List.copyOf(unique.values());
    }

    /** 描述截断，空值返回空串 */
    private String abbreviate(String description) {
        if (description == null || description.isBlank()) {
            return "";
        }
        String trimmed = description.trim();
        return trimmed.length() <= MAX_DESC_LEN ? trimmed : trimmed.substring(0, MAX_DESC_LEN) + "…";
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
