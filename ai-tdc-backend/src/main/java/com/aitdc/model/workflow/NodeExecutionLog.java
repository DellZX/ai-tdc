package com.aitdc.model.workflow;

/**
 * 单个工作流节点的执行日志（供前端"一键执行 / 单步调试"展示）。
 *
 * @author ai-tdc
 * @date 2026-09-03
 */
public record NodeExecutionLog(
        /** 节点 id */
        String nodeId,
        /** 节点类型 */
        String nodeType,
        /** 节点显示名称 */
        String nodeLabel,
        /** 执行结果（节点核心输出的可读文本） */
        String output,
        /** 异常信息（成功为 null） */
        String error
) {}