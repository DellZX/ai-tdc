package com.aitdc.model.workflow;

import java.util.List;

/**
 * AI 音乐生成工作流定义（DAG）。
 * <p>包含节点定义和边连接关系，由前端 React Flow 编辑器生成定义，
 * 后端构建 StateGraph 并编译执行。</p>
 *
 * @author ai-tdc
 * @date 2026-09-03
 */
public record MusicWorkflowDefinition(
        /** 工作流名称 */
        String name,
        /** 节点列表（每个节点唯一 id，指定类型） */
        List<WorkflowNode> nodes,
        /** 边列表（连接 source 节点到 target 节点） */
        List<WorkflowEdge> edges
) {

    /**
     * 工作流节点。
     *
     * @param id       节点唯一 id
     * @param type     节点类型：input/llm-lyrics/generate-music/poll-status/output
     * @param label    显示名称
     * @param config   节点配置（JSON 字符串或 Map，不同类型配置不同）
     */
    public record WorkflowNode(
            String id,
            String type,
            String label,
            String config
    ) {}

    /**
     * 工作流边（连接 source → target）。
     *
     * @param id        边唯一 id
     * @param source    源节点 id
     * @param target    目标节点 id
     */
    public record WorkflowEdge(
            String id,
            String source,
            String target
    ) {}
}
