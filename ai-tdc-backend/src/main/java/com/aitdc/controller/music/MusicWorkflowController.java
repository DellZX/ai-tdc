package com.aitdc.controller.music;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.MusicWorkflowRequest;
import com.aitdc.model.workflow.MusicWorkflowDefinition;
import com.aitdc.model.workflow.NodeExecutionLog;
import com.aitdc.service.music.MusicWorkflowRun;
import com.aitdc.service.music.MusicWorkflowRunner;
import com.aitdc.service.music.MusicWorkflowService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * AI 音乐工作流控制器。
 *
 * <p>提供工作流定义查询、运行实例创建、单步调试、一键全流程等接口，
 * 供前端 React Flow 画布进行流程编排与执行调试。</p>
 *
 * @author ai-tdc
 * @date 2026-09-03
 */
@Validated
@RestController
@RequestMapping("/ai-tdc/music/workflow")
public class MusicWorkflowController {

    private final MusicWorkflowService workflowService;
    private final MusicWorkflowRunner runner;

    public MusicWorkflowController(MusicWorkflowService workflowService, MusicWorkflowRunner runner) {
        this.workflowService = workflowService;
        this.runner = runner;
    }

    /**
     * 查询默认音乐生成流程定义（前端画布据此渲染节点与连线）。
     */
    @GetMapping("/definition")
    public MusicWorkflowDefinition definition() {
        return workflowService.defaultDefinition();
    }

    /**
     * 创建一次工作流运行实例（可随后 {@link #step} 或 {@link #run}）。
     */
    @PostMapping("/runs")
    public Map<String, Object> createRun(@Valid @RequestBody MusicWorkflowRequest request) {
        MusicWorkflowRun run = workflowService.createRun(request.runId(), toParams(request));
        return snapshot(run);
    }

    /**
     * 单步执行：推进一个节点，返回最新运行快照。
     */
    @PostMapping("/runs/{runId}/step")
    public Map<String, Object> step(@PathVariable @NotBlank(message = "运行ID不能为空") String runId) {
        workflowService.step(runId);
        return snapshot(workflowService.getRun(runId));
    }

    /**
     * 一键全流程：把剩余节点一次跑完，返回最新运行快照。
     */
    @PostMapping("/runs/{runId}/run")
    public Map<String, Object> run(@PathVariable @NotBlank(message = "运行ID不能为空") String runId) {
        workflowService.runRemaining(runId);
        return snapshot(workflowService.getRun(runId));
    }

    /**
     * 查询运行快照（含当前进度、节点日志、总节点数）。
     */
    @GetMapping("/runs/{runId}")
    public Map<String, Object> snapshot(@PathVariable @NotBlank(message = "运行ID不能为空") String runId) {
        return snapshot(workflowService.getRun(runId));
    }

    private Map<String, Object> toParams(MusicWorkflowRequest request) {
        Map<String, Object> params = new HashMap<>();
        params.put("prompt", request.prompt());
        params.put("lyrics", request.lyrics());
        params.put("title", request.title());
        params.put("style", request.style());
        params.put("mode", request.mode() == null ? "auto" : request.mode());
        return params;
    }

    /** 组装统一运行快照结构 */
    private Map<String, Object> snapshot(MusicWorkflowRun run) {
        if (run == null) {
            return Map.of("run_id", "", "logs", List.of(), "finished", false,
                    "executed_count", 0, "total_nodes", 0, "current_node_id", "");
        }
        List<String> order = runner.orderNodes(run.getDefinition());
        int executed = run.getExecutedCount();
        String current = executed < order.size() ? order.get(executed) : "";
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("run_id", run.getRunId());
        snapshot.put("definition", run.getDefinition());
        snapshot.put("logs", run.getLogs());
        snapshot.put("state", run.getState());
        snapshot.put("finished", run.isFinished());
        snapshot.put("executed_count", executed);
        snapshot.put("total_nodes", order.size());
        snapshot.put("current_node_id", current);
        return snapshot;
    }
}