package com.aitdc.config.mcp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aitdc.mcp.tool.MusicTools;
import com.aitdc.mcp.tool.TdcTools;

/**
 * MCP Server 工具注册。
 * 将 TDC 数据查询工具和音乐生成工具注册为 ToolCallback Bean。
 * Spring AI MCP Server 自动配置会拾取 ToolCallback Bean 并通过 MCP 协议暴露。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class McpToolConfig {

    @Bean
    public List<ToolCallback> tdcToolCallbacks(TdcTools tdcTools, MusicTools musicTools) {
        List<ToolCallback> callbacks = new ArrayList<>();
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(tdcTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(musicTools)));
        return callbacks;
    }
}
