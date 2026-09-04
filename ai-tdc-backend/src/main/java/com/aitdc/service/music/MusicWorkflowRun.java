package com.aitdc.service.music;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.aitdc.model.workflow.MusicWorkflowDefinition;
import com.aitdc.model.workflow.NodeExecutionLog;

/**
 * 一次音乐工作流的运行上下文。
 * <p>保存在内存中，供"单步调试 / 一键全流程"逐步消费；
 * 运行结束后根据 {@link #isFinished()} 判定是否已完成。</p>
 *
 * @author ai-tdc
 * @date 2026-09-03
 */
public class MusicWorkflowRun {

    /** 运行 id（由前端生成并回传，便于恢复现场） */
    private final String runId;

    /** 本次运行使用的工作流定义（含节点与边） */
    private final MusicWorkflowDefinition definition;

    /** 用户输入参数（prompt/lyrics/title/style/mode） */
    private final Map<String, Object> params;

    /** 运行过程中各节点的执行日志（按拓扑顺序追加） */
    private final List<NodeExecutionLog> logs = new ArrayList<>();

    /** 运行中的共享状态（节点产物：generated_lyrics/task_id/audio_url 等） */
    private final Map<String, Object> state = new LinkedHashMap<>();

    /** 已执行的节点 id（按顺序），用于单步推进 */
    private int executedCount;

    /** 是否执行完成 */
    private boolean finished;

    /** 创建时间（用于过期清理） */
    private final long createdAt;

    public MusicWorkflowRun(String runId, MusicWorkflowDefinition definition, Map<String, Object> params) {
        this.runId = runId;
        this.definition = definition;
        this.params = params;
        this.executedCount = 0;
        this.finished = false;
        this.createdAt = System.currentTimeMillis();
    }

    public String getRunId() {
        return runId;
    }

    public MusicWorkflowDefinition getDefinition() {
        return definition;
    }

    public Map<String, Object> getParams() {
        return params;
    }

    public List<NodeExecutionLog> getLogs() {
        return logs;
    }

    public Map<String, Object> getState() {
        return state;
    }

    public int getExecutedCount() {
        return executedCount;
    }

    public void setExecutedCount(int executedCount) {
        this.executedCount = executedCount;
    }

    public boolean isFinished() {
        return finished;
    }

    public void setFinished(boolean finished) {
        this.finished = finished;
    }

    public long getCreatedAt() {
        return createdAt;
    }
}