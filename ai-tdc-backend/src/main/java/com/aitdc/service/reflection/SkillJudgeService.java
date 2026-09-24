package com.aitdc.service.reflection;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.aitdc.dto.SkillJudgeResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Skill 草稿 LLM 质量评审器（Judge）：每日自省与周度聚合升级共用的质量门禁。
 *
 * <p>按四维 rubric 打分（复用价值/步骤具体性/真实性/完整性，各 0-5 分，满分 20）：
 * 总分 ≥{@link #PASS_SCORE} 保留为 Skill 草稿；
 * 总分在 [{@link #DOWNGRADE_SCORE}, {@link #PASS_SCORE}) 降级为经验规则草稿；
 * 总分 &lt;{@link #DOWNGRADE_SCORE} 丢弃；评审调用失败（total=0）按降级保守处理。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
@Service
public class SkillJudgeService {

    private static final Logger log = LoggerFactory.getLogger(SkillJudgeService.class);

    /** Judge 总分达到该值才保留为 Skill 草稿 */
    public static final int PASS_SCORE = 14;
    /** Judge 总分低于该值直接丢弃；介于两者之间降级为经验规则草稿 */
    public static final int DOWNGRADE_SCORE = 8;
    /** 送审 Skill 内容的最大字符数（控制 Judge 调用 token） */
    private static final int CONTENT_MAX_CHARS = 4000;

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** LLM 请求级超时：与自省总结同源配置，避免裸 chatClient 回退 60s 掐断推理模型长调用 */
    private final Duration openaiTimeout;

    public SkillJudgeService(ChatClient chatClient,
                             @Value("${spring.ai.openai.timeout:3600s}") Duration openaiTimeout) {
        this.chatClient = chatClient;
        this.openaiTimeout = openaiTimeout;
    }

    /**
     * 对 Skill 草稿按四维 rubric 打分。
     *
     * @param name        草稿名称
     * @param description 草稿描述
     * @param content     草稿正文（SKILL.md 格式 Markdown）
     * @param toolNames   系统真实工具清单（真实性校验依据）
     * @return 评审结果；调用失败返回 empty（total=0）
     */
    public SkillJudgeResult judge(String name, String description, String content, String toolNames) {
        String prompt = """
                你是 Skill 草稿质量评审器。对下面的技能草稿按四个维度打分（各 0-5 分，整数）：
                - reuse（复用价值）：同类任务未来是否会重复出现，技能是否可反复使用
                - specificity（步骤具体性）：执行步骤是否具体到工具名与参数，而非泛泛而谈
                - authenticity（真实性）：步骤引用的工具名是否存在于下方工具清单中，示例是否来自真实对话而非编造
                - completeness（完整性）：是否包含边界条件、异常处理、输入输出说明
                只输出 JSON 对象，不要任何其他内容：
                {"reuse":0,"specificity":0,"authenticity":0,"completeness":0,"total":0,"reason":"一句话总评"}

                可用工具清单：
                %s

                技能草稿：
                名称：%s
                描述：%s
                内容：
                %s
                """.formatted(toolNames, name, description, truncate(content));

        try {
            JsonNode node = objectMapper.readTree(stripCodeFence(
                chatClient.prompt().user(prompt)
                    .options(OpenAiChatOptions.builder().timeout(openaiTimeout))
                    .call().content()));
            int total = node.path("total").asInt(0);
            if (total <= 0) {
                return SkillJudgeResult.empty();
            }
            return new SkillJudgeResult(node.path("reuse").asInt(), node.path("specificity").asInt(),
                node.path("authenticity").asInt(), node.path("completeness").asInt(),
                total, node.path("reason").asText(""));
        } catch (Exception e) {
            log.warn("skill judge call failed: {}", e.getMessage());
            return SkillJudgeResult.empty();
        }
    }

    /** 截断送审内容，控制 Judge 调用 token */
    private static String truncate(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= CONTENT_MAX_CHARS ? content : content.substring(0, CONTENT_MAX_CHARS);
    }

    /** 去掉 LLM 输出可能包裹的 ```json ... ``` 围栏 */
    private String stripCodeFence(String text) {
        if (text == null) {
            return "";
        }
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
