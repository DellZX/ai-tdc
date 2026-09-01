package com.aitdc.mcp.tool;

import org.springframework.ai.tool.ToolCallback;

/**
 * 工具目录条目：统一描述一个可被大模型调用的工具（静态或动态）。
 *
 * <p>静态工具来自 *Tools 注解 bean，动态工具来自 backend_api 表生成的
 * {@link DynamicApiToolCallback}。目录条目是终态对象，携带检索所需的
 * 元信息与实际分发目标（callback），供元工具 search/call 使用。</p>
 *
 * @param name        工具名（call_tool 的 name 参数值）
 * @param type        工具类型：static=本地静态工具 / dynamic=TDC 后端接口工具
 * @param httpMethod  HTTP 方法（仅动态工具有值，如 GET/POST）
 * @param path        接口路径（仅动态工具有值）
 * @param description 工具描述（含参数说明）
 * @param callback    实际执行体，call_tool 分发目标
 */
public record ToolCatalogEntry(
        String name,
        String type,
        String httpMethod,
        String path,
        String description,
        ToolCallback callback) {
}
