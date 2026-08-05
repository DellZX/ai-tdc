package com.aitdc.controller.mcp;

import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import com.aitdc.model.McpToolLog;
import com.aitdc.service.mcp.McpToolLogService;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;

/**
 * MCP 工具管理控制器。
 * 提供已注册 MCP 工具的元信息查询和工具调用日志监控接口。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/mcp")
public class McpController {

    private final List<ToolCallback> toolCallbacks;
    private final McpToolLogService mcpToolLogService;

    public McpController(List<ToolCallback> toolCallbacks, McpToolLogService mcpToolLogService) {
        this.toolCallbacks = toolCallbacks;
        this.mcpToolLogService = mcpToolLogService;
    }

    /**
     * 查询所有已注册的 MCP 工具列表。
     *
     * @return 工具信息列表
     */
    @GetMapping("/tools")
    public List<ToolInfo> tools() {
        return toolCallbacks.stream()
            .map(tc -> new ToolInfo(
                tc.getToolDefinition().name(),
                tc.getToolDefinition().description(),
                tc.getToolDefinition().inputSchema().toString()
            ))
            .toList();
    }

    /**
     * 分页查询工具调用日志。
     *
     * @param pageNum  页码（从1开始，默认1）
     * @param pageSize 每页大小（默认20）
     * @return 工具调用日志列表
     */
    @GetMapping("/tool-logs")
    public List<McpToolLog> toolLogs(
            @Positive @RequestParam(name = "page_num", defaultValue = "1") Integer pageNum,
            @Positive @Max(100) @RequestParam(name = "page_size", defaultValue = "20") Integer pageSize) {
        return mcpToolLogService.list(pageNum, pageSize);
    }

    /**
     * 按工具名称查询调用日志。
     *
     * @param toolName 工具名称
     * @param pageNum  页码
     * @param pageSize 每页大小
     * @return 工具调用日志列表
     */
    @GetMapping("/tool-logs/{toolName}")
    public List<McpToolLog> toolLogsByName(
            @PathVariable String toolName,
            @Positive @RequestParam(name = "page_num", defaultValue = "1") Integer pageNum,
            @Positive @Max(100) @RequestParam(name = "page_size", defaultValue = "20") Integer pageSize) {
        return mcpToolLogService.listByToolName(toolName, pageNum, pageSize);
    }

    /**
     * 工具调用统计信息。
     *
     * @return 统计数据（总调用数、已注册工具数）
     */
    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return Map.of(
            "total_calls", mcpToolLogService.count(),
            "registered_tools", toolCallbacks.size()
        );
    }

    /**
     * 工具信息记录。
     *
     * @param name        工具名称
     * @param description 工具描述
     * @param inputSchema 输入参数 Schema
     */
    public record ToolInfo(
        String name,
        String description,
        @JsonProperty("input_schema") String inputSchema
    ) {}
}
