package com.aitdc.config.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aitdc.mcp.tool.TdcTools;

/**
 * 数据分析 Agent 专用 ChatClient 配置。
 * 创建名为 dataAnalysisChatClient 的 Bean，区别于默认 ChatClient，
 * 注入数据分析专家系统提示词和 TdcTools 数据查询工具。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class DataAnalysisAgentConfig {

    private static final String DATA_ANALYSIS_SYSTEM_PROMPT = """
        你是音乐数据分析专家 Agent。你的职责是：
        1. 理解用户的数据查询需求
        2. 调用可用的数据查询工具获取实时数据
        3. 对数据进行专业分析和解读
        4. 给出数据驱动的洞察和建议

        你可以使用以下工具：
        - queryChartData: 查询音乐榜单数据
        - queryTrackMonitor: 查询曲目监控数据
        - queryDouyinData: 查询抖音音乐传播数据
        - queryCopyrightData: 查询版权数据

        分析结果请包含：数据概览、趋势分析、异常点、行动建议。
        用中文回答。
        """;

    /**
     * 创建数据分析 Agent 专用 ChatClient Bean。
     *
     * @param builder Spring AI ChatClient 构建器
     * @param tdcTools TDC 数据查询工具
     * @return 配置好系统提示词和工具的数据分析 ChatClient
     */
    @Bean("dataAnalysisChatClient")
    public ChatClient dataAnalysisChatClient(ChatClient.Builder builder, TdcTools tdcTools) {
        return builder
            .defaultSystem(DATA_ANALYSIS_SYSTEM_PROMPT)
            .defaultTools(tdcTools)
            .build();
    }
}
