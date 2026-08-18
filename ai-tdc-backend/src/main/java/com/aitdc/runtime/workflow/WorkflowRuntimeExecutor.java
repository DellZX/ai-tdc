package com.aitdc.runtime.workflow;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bsc.langgraph4j.CompiledGraph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.aitdc.agent.graph.WorkflowState;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.runtime.chat.ChatExecutionMetrics;
import com.aitdc.runtime.chat.ChatRuntimePreset;
import com.aitdc.service.chat.SessionEventService;

/**
 * 多 Agent 工作流运行时执行器：把 LangGraph4j 工作流接入主链路事件流。
 *
 * <p>核心职责：
 * <ol>
 *   <li>选择 sequentialWorkflow / supervisorWorkflow Bean</li>
 *   <li>执行工作流，拿到 analysis_result + strategy_result</li>
 *   <li>把结果拼成 SSE 文本块返回给前端</li>
 *   <li>写 step_started / assistant_message / turn_finished 事件，与单 turn 聊天对齐</li>
 * </ol>
 *
 * <p>注意：LangGraph4j 的 {@code CompiledGraph.invoke} 是同步调用，
 * 工作流节点内部的 ChatClient 调用也是同步的，因此本执行器返回阻塞结果，
 * 由调用方包装成 Flux 兼容 SSE。</p>
 */
@Service
public class WorkflowRuntimeExecutor {

    private static final Logger log = LoggerFactory.getLogger(WorkflowRuntimeExecutor.class);

    private final CompiledGraph<WorkflowState> sequentialWorkflow;
    private final CompiledGraph<WorkflowState> supervisorWorkflow;
    private final SessionEventService sessionEventService;

    public WorkflowRuntimeExecutor(
            @Qualifier("sequentialWorkflow") CompiledGraph<WorkflowState> sequentialWorkflow,
            @Qualifier("supervisorWorkflow") CompiledGraph<WorkflowState> supervisorWorkflow,
            SessionEventService sessionEventService) {
        this.sequentialWorkflow = sequentialWorkflow;
        this.supervisorWorkflow = supervisorWorkflow;
        this.sessionEventService = sessionEventService;
    }

    /**
     * 执行工作流。
     *
     * @param sessionId 会话 id（用于事件流）
     * @param turnId    单轮 id（用于事件流）
     * @param userId    用户 id
     * @param query     用户查询
     * @param preset    运行时预设（取 workflowType 决定走 sequential 还是 supervisor）
     * @return 执行结果（含分析结果、策略结果、拼接后的 SSE 文本、metrics）
     */
    public WorkflowExecutionResult execute(String sessionId, String turnId, Integer userId,
                                           String query, ChatRuntimePreset preset) {
        long startedAt = System.currentTimeMillis();
        String workflowType = preset.workflowType() == null ? "sequential" : preset.workflowType();
        CompiledGraph<WorkflowState> graph = "supervisor".equals(workflowType)
            ? supervisorWorkflow : sequentialWorkflow;

        // 写 step_started 事件，与单 turn 聊天对齐
        sessionEventService.logStepStarted(
            sessionId, turnId, userId,
            preset.name(),
            0,
            0
        );

        Map<String, Object> inputs = new HashMap<>();
        inputs.put("query", query);

        String analysisResult = "";
        String strategyResult = "";
        String errorMessage = null;

        try {
            Optional<WorkflowState> result = graph.invoke(inputs);
            if (result.isPresent()) {
                WorkflowState state = result.get();
                analysisResult = state.analysisResult() == null ? "" : state.analysisResult();
                strategyResult = state.strategyResult() == null ? "" : state.strategyResult();
            }
        } catch (Exception e) {
            log.warn("Workflow execution failed: workflowType={}, error={}", workflowType, e.getMessage());
            errorMessage = e.getMessage();
        }

        long latencyMs = System.currentTimeMillis() - startedAt;
        ChatExecutionMetrics metrics = new ChatExecutionMetrics(preset.name(), latencyMs, 0);

        // 拼接前端可见的文本块
        String sseText = buildSseText(analysisResult, strategyResult, workflowType, errorMessage);

        return new WorkflowExecutionResult(
            analysisResult,
            strategyResult,
            sseText,
            metrics,
            errorMessage,
            List.of()
        );
    }

    /**
     * 把工作流结果拼成前端可见的 Markdown 文本块。
     *
     * <p>格式：
     * <pre>
     * ## 工作流执行结果（workflow: sequential）
     *
     * ### 数据分析
     * {analysisResult}
     *
     * ### 营销策略
     * {strategyResult}
     * </pre>
     */
    private String buildSseText(String analysisResult, String strategyResult,
                                String workflowType, String errorMessage) {
        StringBuilder sb = new StringBuilder();
        sb.append("## 工作流执行结果（workflow: ").append(workflowType).append("）\n\n");

        if (errorMessage != null) {
            sb.append("⚠️ 工作流执行失败：").append(errorMessage).append("\n");
            return sb.toString();
        }

        if (!analysisResult.isBlank()) {
            sb.append("### 数据分析\n").append(analysisResult).append("\n\n");
        }
        if (!strategyResult.isBlank()) {
            sb.append("### 营销策略\n").append(strategyResult).append("\n");
        }
        return sb.toString();
    }

    /**
     * 工作流执行结果。
     *
     * @param analysisResult 分析结果文本
     * @param strategyResult 策略结果文本
     * @param sseText        拼接后的 SSE 文本块（直接推给前端）
     * @param metrics        执行 metrics
     * @param errorMessage   错误信息（成功时为 null）
     * @param toolCallRecords 工具调用记录（当前工作流节点内的工具调用未记录，留空）
     */
    public record WorkflowExecutionResult(
            String analysisResult,
            String strategyResult,
            String sseText,
            ChatExecutionMetrics metrics,
            String errorMessage,
            List<ToolCallRecord> toolCallRecords) {
    }
}
