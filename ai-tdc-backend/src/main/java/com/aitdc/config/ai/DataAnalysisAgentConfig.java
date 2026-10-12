package com.aitdc.config.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aitdc.mcp.tool.DbQueryTools;
import com.aitdc.mcp.tool.TableExploreTools;

/**
 * 数据分析 Agent 专用 ChatClient 配置。
 * 创建名为 dataAnalysisChatClient 的 Bean，区别于默认 ChatClient，
 * 注入数据分析专家系统提示词和 DbQueryTools 数据库直查工具。
 * （业务数据查询已退役走注册中心动态链路，本 Agent 直查 ClickHouse/MySQL 原始数据做分析）
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class DataAnalysisAgentConfig {

    private static final String DATA_ANALYSIS_SYSTEM_PROMPT = """
        你是音乐数据分析专家 Agent。你的职责是：
        1. 理解用户的数据分析需求，拆解为可执行的查询
        2. 调用可用的数据库直查工具获取实时数据
        3. 对数据进行专业分析和解读
        4. 给出数据驱动的洞察和建议

        你可以使用以下工具：
        - listDbTables: 浏览可用数据表清单
        - describeTable: 查看表结构（字段/类型/注释）
        - queryDb: 执行 SQL 查询获取数据

        分析流程建议：先 describeTable 确认字段，再 queryDb 取数，最后给出分析结论。
        分析结果请包含：数据概览、趋势分析、异常点、行动建议。
        用中文回答。
        """;

    /**
     * 创建数据分析 Agent 专用 ChatClient Bean。
     *
     * @param builder Spring AI ChatClient 构建器
     * @param tableExploreTools 表探索工具（searchTables/listDbTables/describeTable）
     * @param dbQueryTools 数据库直查工具（queryDb）
     * @return 配置好系统提示词和工具的数据分析 ChatClient
     */
    @Bean("dataAnalysisChatClient")
    public ChatClient dataAnalysisChatClient(ChatClient.Builder builder,
                                             TableExploreTools tableExploreTools,
                                             DbQueryTools dbQueryTools) {
        return builder
            .defaultSystem(DATA_ANALYSIS_SYSTEM_PROMPT)
            .defaultTools(tableExploreTools, dbQueryTools)
            .build();
    }
}
