package com.aitdc.config.ai;

import java.util.Map;

import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.AsyncEdgeAction;
import org.bsc.langgraph4j.action.AsyncNodeAction;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aitdc.agent.MarketingStrategyAgent;
import com.aitdc.agent.graph.WorkflowState;

/**
 * 多 Agent 工作流配置，基于 LangGraph4j 构建顺序工作流和监督者工作流。
 *
 * <p>顺序工作流：数据分析 → 营销策略（固定流程）</p>
 * <p>监督者工作流：Supervisor 动态调度子 Agent（根据状态决定下一步）</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class AgentWorkflowConfig {

    /**
     * 顺序工作流：START → 数据分析 → 营销策略 → END。
     *
     * @param dataAnalysisChatClient 数据分析 Agent 的 ChatClient
     * @param marketingStrategyAgent 营销策略 Agent
     * @return 编译后的工作流图
     */
    @Bean("sequentialWorkflow")
    public CompiledGraph<WorkflowState> sequentialWorkflow(
            @Qualifier("dataAnalysisChatClient") ChatClient dataAnalysisChatClient,
            MarketingStrategyAgent marketingStrategyAgent) throws Exception {

        StateGraph<WorkflowState> graph = new StateGraph<>(WorkflowState.factory())
            .addNode("data_analysis", AsyncNodeAction.node_async(state -> {
                String result = dataAnalysisChatClient.prompt()
                    .user(state.query())
                    .call()
                    .content();
                return Map.of("analysis_result", result);
            }))
            .addNode("marketing_strategy", AsyncNodeAction.node_async(state -> {
                String strategy = marketingStrategyAgent.generateStrategy(state.analysisResult());
                return Map.of("strategy_result", strategy);
            }))
            .addEdge(StateGraph.START, "data_analysis")
            .addEdge("data_analysis", "marketing_strategy")
            .addEdge("marketing_strategy", StateGraph.END);

        return graph.compile();
    }

    /**
     * 监督者工作流：Supervisor 根据当前状态动态决定下一步调用哪个 Agent。
     *
     * <p>流程：START → supervisor → (条件路由) → data_analysis / marketing_strategy / END
     * → 回到 supervisor → ... → END</p>
     *
     * @param dataAnalysisChatClient 数据分析 Agent 的 ChatClient
     * @param marketingStrategyAgent 营销策略 Agent
     * @return 编译后的工作流图
     */
    @Bean("supervisorWorkflow")
    public CompiledGraph<WorkflowState> supervisorWorkflow(
            @Qualifier("dataAnalysisChatClient") ChatClient dataAnalysisChatClient,
            MarketingStrategyAgent marketingStrategyAgent) throws Exception {

        StateGraph<WorkflowState> graph = new StateGraph<>(WorkflowState.factory())
            .addNode("supervisor", AsyncNodeAction.node_async(state -> Map.of()))
            .addNode("data_analysis", AsyncNodeAction.node_async(state -> {
                String result = dataAnalysisChatClient.prompt()
                    .user(state.query())
                    .call()
                    .content();
                return Map.of("analysis_result", result);
            }))
            .addNode("marketing_strategy", AsyncNodeAction.node_async(state -> {
                String strategy = marketingStrategyAgent.generateStrategy(state.analysisResult());
                return Map.of("strategy_result", strategy);
            }))
            .addEdge(StateGraph.START, "supervisor")
            .addConditionalEdges("supervisor",
                AsyncEdgeAction.edge_async(state -> {
                    if (state.analysisResult().isEmpty()) {
                        return "data_analysis";
                    }
                    if (state.strategyResult().isEmpty()) {
                        return "marketing_strategy";
                    }
                    return "end";
                }),
                Map.of(
                    "data_analysis", "data_analysis",
                    "marketing_strategy", "marketing_strategy",
                    "end", StateGraph.END
                ))
            .addEdge("data_analysis", "supervisor")
            .addEdge("marketing_strategy", "supervisor");

        return graph.compile();
    }
}
