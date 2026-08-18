package com.aitdc.controller.agent;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.bsc.langgraph4j.CompiledGraph;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.agent.graph.WorkflowState;
import com.aitdc.dto.WorkflowRequest;

import jakarta.validation.Valid;

/**
 * Agent 工作流控制器，支持顺序工作流和监督者工作流。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/agent/workflow")
public class AgentWorkflowController {

    private final CompiledGraph<WorkflowState> sequentialWorkflow;
    private final CompiledGraph<WorkflowState> supervisorWorkflow;

    public AgentWorkflowController(
            @Qualifier("sequentialWorkflow") CompiledGraph<WorkflowState> sequentialWorkflow,
            @Qualifier("supervisorWorkflow") CompiledGraph<WorkflowState> supervisorWorkflow) {
        this.sequentialWorkflow = sequentialWorkflow;
        this.supervisorWorkflow = supervisorWorkflow;
    }

    /**
     * 执行 Agent 工作流。
     *
     * @param request 工作流请求（query + workflow_type）
     * @return 工作流执行结果（analysis_result + strategy_result）
     */
    @PostMapping("/run")
    public ResponseEntity<Map<String, Object>> run(@Valid @RequestBody WorkflowRequest request) {
        CompiledGraph<WorkflowState> graph = "supervisor".equals(request.workflowType())
            ? supervisorWorkflow : sequentialWorkflow;

        Map<String, Object> inputs = new HashMap<>();
        inputs.put("query", request.query());

        Optional<WorkflowState> result = graph.invoke(inputs);

        Map<String, Object> response = new HashMap<>();
        if (result.isPresent()) {
            WorkflowState state = result.get();
            response.put("query", state.query());
            response.put("analysis_result", state.analysisResult());
            response.put("strategy_result", state.strategyResult());
        }
        return ResponseEntity.ok(response);
    }
}
