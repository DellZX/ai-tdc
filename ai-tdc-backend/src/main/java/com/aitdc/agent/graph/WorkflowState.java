package com.aitdc.agent.graph;

import java.util.Map;

import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.AgentStateFactory;

/**
 * Agent 工作流状态容器，基于 LangGraph4j AgentState。
 *
 * <p>持有以下状态字段：
 * <ul>
 *   <li>query: 用户输入的查询</li>
 *   <li>analysis_result: 数据分析 Agent 的输出</li>
 *   <li>strategy_result: 营销策略 Agent 的输出</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public class WorkflowState extends AgentState {

    public WorkflowState(Map<String, Object> initData) {
        super(initData);
    }

    /** 用户查询 */
    public String query() {
        return value("query", "");
    }

    /** 数据分析结果 */
    public String analysisResult() {
        return value("analysis_result", "");
    }

    /** 营销策略结果 */
    public String strategyResult() {
        return value("strategy_result", "");
    }

    /**
     * 状态工厂，供 StateGraph 构造使用。
     */
    public static AgentStateFactory<WorkflowState> factory() {
        return WorkflowState::new;
    }
}
