package com.aitdc.controller.mcp;

import java.util.List;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * MCP 工具管理控制器。
 * 提供已注册 MCP 工具的元信息查询接口。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@RestController
@RequestMapping("/ai-tdc/mcp")
public class McpController {

    private final List<ToolCallback> toolCallbacks;

    public McpController(List<ToolCallback> toolCallbacks) {
        this.toolCallbacks = toolCallbacks;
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
