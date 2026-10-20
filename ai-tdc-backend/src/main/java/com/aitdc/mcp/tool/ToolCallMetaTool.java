package com.aitdc.mcp.tool;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 工具调用元工具：大模型通过它按名调用 search_tools 检索到的工具，
 * 由 {@link ToolCatalog} 分发到实际的静态工具或动态 API 工具。
 *
 * <p>与直接挂载全量工具相比，模型上下文中只存在 search_tools / call_tool
 * 两个 schema，token 消耗从 MB 级降到 KB 级，彻底规避上下文超限。</p>
 *
 * @author ai-tdc
 * @date 2026-08-31
 */
public class ToolCallMetaTool implements ToolCallback {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ToolCatalog catalog;

    public ToolCallMetaTool(ToolCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return new ToolDefinition() {
            @Override
            public String name() {
                return "call_tool";
            }

            @Override
            public String description() {
                return "调用指定工具执行数据查询。name 必须是 search_tools 返回的工具名，"
                    + "禁止凭空猜测。查询/请求体参数放在 params 对象中"
                    + "（参数名参照搜索结果中的 params_schema 或工具描述），"
                    + "路径参数放在 pathParams 对象中。调用失败时根据错误信息调整参数重试。";
            }

            @Override
            public String inputSchema() {
                ObjectNode schema = MAPPER.createObjectNode();
                schema.put("type", "object");
                schema.put("additionalProperties", false);

                ObjectNode properties = MAPPER.createObjectNode();

                ObjectNode name = MAPPER.createObjectNode();
                name.put("type", "string");
                name.put("description", "工具名，来自 search_tools 的返回结果");
                properties.set("name", name);

                ObjectNode params = MAPPER.createObjectNode();
                params.put("type", "object");
                params.put("description", "查询参数或请求体参数键值对。"
                    + "可选键 fields：字段裁剪数组（如 [\"track_name\",\"curr_est_rev\"]），"
                    + "返回结果超长被截断时传它让列表元素仅保留所需字段后重试");
                params.put("additionalProperties", true);
                properties.set("params", params);

                ObjectNode pathParams = MAPPER.createObjectNode();
                pathParams.put("type", "object");
                pathParams.put("description", "路径参数，URL 中 {xxx} 位置的值，无路径参数时可不传");
                pathParams.put("additionalProperties", true);
                properties.set("pathParams", pathParams);

                schema.set("properties", properties);

                ArrayNode required = MAPPER.createArrayNode();
                required.add("name");
                schema.set("required", required);

                return schema.toString();
            }
        };
    }

    @Override
    public String call(String toolInput) {
        try {
            JsonNode input = MAPPER.readTree(toolInput);
            String name = input.path("name").asText("");

            // 未知名直接返回引导信息，让模型回到检索流程而不是反复试错
            ToolCatalogEntry entry = catalog.find(name);
            if (entry == null) {
                ObjectNode error = MAPPER.createObjectNode();
                error.put("error", "未找到工具: " + name);
                error.put("hint", "请先调用 search_tools 按业务关键词检索可用工具");
                return error.toString();
            }

            return catalog.call(entry, input.path("params"), input.path("pathParams"));
        } catch (Exception e) {
            // 异常归一化由 ToolCallbackEventWrapper 统一处理
            throw new RuntimeException("调用工具失败: " + e.getMessage(), e);
        }
    }
}
