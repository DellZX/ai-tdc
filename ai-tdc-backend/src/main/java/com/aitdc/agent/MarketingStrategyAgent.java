package com.aitdc.agent;

/**
 * 音乐营销策略 Agent 接口。
 * 为 Task 11 多 Agent 编排预留，接收数据分析结果并生成营销策略。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public interface MarketingStrategyAgent {

    /**
     * 基于数据分析结果生成营销策略。
     *
     * @param dataAnalysisResult 数据分析 Agent 的输出结果
     * @return 营销策略文本
     */
    String generateStrategy(String dataAnalysisResult);
}
