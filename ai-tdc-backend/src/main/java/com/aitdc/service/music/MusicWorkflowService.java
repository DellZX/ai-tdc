package com.aitdc.service.music;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.aitdc.model.workflow.MusicWorkflowDefinition;
import com.aitdc.model.workflow.MusicWorkflowDefinition.WorkflowEdge;
import com.aitdc.model.workflow.MusicWorkflowDefinition.WorkflowNode;
import com.aitdc.model.workflow.NodeExecutionLog;

/**
 * AI 音乐工作流服务：提供默认流程定义、运行实例管理与执行入口。
 *
 * <p>运行实例保存在进程内存中（ConcurrentHashMap），key 为前端生成的 run_id，
 * 以便前端"单步调试 / 继续执行 / 一键全流程"都能命中同一现场。</p>
 *
 * @author ai-tdc
 * @date 2026-09-03
 */
@Service
public class MusicWorkflowService {

    private static final long RUN_TTL_MS = 30 * 60 * 1000L;

    private final MusicWorkflowRunner runner;
    private final Map<String, MusicWorkflowRun> runStore = new ConcurrentHashMap<>();

    public MusicWorkflowService(MusicWorkflowRunner runner) {
        this.runner = runner;
    }

    /**
     * 返回默认的音乐生成流程定义（供前端 React Flow 画布渲染）。
     */
    public MusicWorkflowDefinition defaultDefinition() {
        return new MusicWorkflowDefinition(
            "AI 音乐生成",
            List.of(
                new WorkflowNode("input", MusicWorkflowRunner.NODE_INPUT, "输入参数", null),
                new WorkflowNode("llm-lyrics", MusicWorkflowRunner.NODE_LLM_LYRICS, "AI 写词", null),
                new WorkflowNode("generate-music", MusicWorkflowRunner.NODE_GENERATE, "生成歌曲", null),
                new WorkflowNode("poll-status", MusicWorkflowRunner.NODE_POLL, "状态轮询", null),
                new WorkflowNode("output", MusicWorkflowRunner.NODE_OUTPUT, "输出结果", null)
            ),
            List.of(
                new WorkflowEdge("e1", "input", "llm-lyrics"),
                new WorkflowEdge("e2", "llm-lyrics", "generate-music"),
                new WorkflowEdge("e3", "generate-music", "poll-status"),
                new WorkflowEdge("e4", "poll-status", "output")
            )
        );
    }

    /**
     * 创建一个新的运行实例。
     *
     * @param runId 前端生成的运行 id
     * @param params 用户输入参数
     * @return 运行实例（可继续 {@link #step} / {@link runRemaining}）
     */
    public MusicWorkflowRun createRun(String runId, Map<String, Object> params) {
        evictExpired();
        MusicWorkflowRun run = new MusicWorkflowRun(runId, defaultDefinition(), params);
        runStore.put(runId, run);
        return run;
    }

    /**
     * 单步执行：跑一个未运行节点。
     *
     * @param runId 运行 id
     * @return 本步骤日志；若运行已结束返回 null
     */
    public NodeExecutionLog step(String runId) {
        MusicWorkflowRun run = runStore.get(runId);
        if (run == null) {
            throw new IllegalArgumentException("运行不存在或已过期: " + runId);
        }
        return runner.runNext(run);
    }

    /**
     * 一键全流程：把剩余未运行节点一次性跑完（含已执行完则直接返回全部日志）。
     *
     * @param runId 运行 id
     * @return 全部节点日志
     */
    public List<NodeExecutionLog> runRemaining(String runId) {
        MusicWorkflowRun run = runStore.get(runId);
        if (run == null) {
            throw new IllegalArgumentException("运行不存在或已过期: " + runId);
        }
        int remaining = Math.max(0, runner.orderNodes(run.getDefinition()).size() - run.getExecutedCount());
        for (int i = 0; i < remaining; i++) {
            runner.runNext(run);
        }
        return run.getLogs();
    }

    /** 获取运行实例（供前端查询当前进度） */
    public MusicWorkflowRun getRun(String runId) {
        return runStore.get(runId);
    }

    private void evictExpired() {
        long now = System.currentTimeMillis();
        runStore.entrySet().removeIf(e -> e.getValue().getCreatedAt() != 0
                && now - e.getValue().getCreatedAt() > RUN_TTL_MS);
    }
}