package com.aitdc.agent;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/**
 * 营销策略 Agent 实现。
 * 基于数据分析结果，通过 ChatClient 生成音乐营销策略建议。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class MarketingStrategyAgentImpl implements MarketingStrategyAgent {

    private static final String STRATEGY_SYSTEM_PROMPT = """
        你是音乐营销策略专家。根据数据分析 Agent 提供的分析结果，
        生成具体的营销策略建议，包括：
        1. 目标受众定位
        2. 推广渠道建议（抖音、快手、QQ音乐、网易云等）
        3. 内容营销方向
        4. 投放时机与节奏
        5. 预期效果与风险提示
        请用中文回答，给出可执行的建议。
        """;

    private final ChatClient chatClient;

    public MarketingStrategyAgentImpl(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    @Override
    public String generateStrategy(String dataAnalysisResult) {
        String userPrompt = "以下是数据分析结果，请基于此生成营销策略：\n\n" + dataAnalysisResult;
        return chatClient.prompt()
            .system(STRATEGY_SYSTEM_PROMPT)
            .user(userPrompt)
            .call()
            .content();
    }
}
