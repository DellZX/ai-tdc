package com.aitdc.mcp.tool;

import java.util.List;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 工具检索元工具：大模型通过它按业务关键词检索可用工具，而不是把全部工具
 * schema 塞进上下文。
 *
 * <p>返回结果为 JSON 数组，每项含工具名、类型、方法、路径、描述（截断）；
 * 静态工具额外携带 params_schema（参数名与类型），使模型无需看到完整
 * 工具列表即可正确组装 call_tool 的参数。</p>
 *
 * @author ai-tdc
 * @date 2026-08-31
 */
public class ToolSearchMetaTool implements ToolCallback {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 搜索结果中工具描述的截断长度，控制单次检索的上下文开销 */
    private static final int DESCRIPTION_MAX_LENGTH = 300;

    /** 默认/最大返回条数 */
    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 30;

    private final ToolCatalog catalog;

    public ToolSearchMetaTool(ToolCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return new ToolDefinition() {
            @Override
            public String name() {
                return "search_tools";
            }

            @Override
            public String description() {
                return "搜索当前用户可用的数据查询工具。注意：本工具返回的结果 ONLY 是候选名单，"
                    + "工具名/参数仅用于组装 call_tool 的入参，禁止在结果之外直接调用任何工具名。"
                    + "结果中优先选择 type=static 的工具（带 params_schema，参数约束完整）；"
                    + "type=dynamic 是接口直连兜底工具（无 params_schema，参数参照 description），"
                    + "仅当结果中没有等价的 static 工具时才使用。"
                    + "部分高频工具已直接挂载，可直接调用，优先使用它们；若需求超出已挂载工具范围"
                    + "（如：监控歌曲、侵权、榜单、版权KPI、抖音、演出市场、网易云、TME雷达、市场新闻），"
                    + "先用本工具按业务关键词搜索（支持中文），再从结果中挑选最相关的工具，"
                    + "用 call_tool 调用（name 传返回结果的 name，params 参照返回结果的 params_schema)。"
                    + "注意：不要用 tdc、center-data 等泛词搜索（会命中大量无关工具），"
                    + "要用具体业务词，如\"监控歌曲\"\"侵权列表\"\"播放量趋势\"\"市场新闻\"。"
                    + "一次搜不到可换关键词重试。";
            }

            @Override
            public String inputSchema() {
                ObjectNode schema = MAPPER.createObjectNode();
                schema.put("type", "object");
                schema.put("additionalProperties", false);

                ObjectNode properties = MAPPER.createObjectNode();

                ObjectNode query = MAPPER.createObjectNode();
                query.put("type", "string");
                query.put("description", "业务关键词，支持中文或英文，多个关键词用空格分隔");
                properties.set("query", query);

                ObjectNode limit = MAPPER.createObjectNode();
                limit.put("type", "integer");
                limit.put("description", "返回条数，默认10，最大30");
                properties.set("limit", limit);

                schema.set("properties", properties);

                ArrayNode required = MAPPER.createArrayNode();
                required.add("query");
                schema.set("required", required);

                return schema.toString();
            }
        };
    }

    @Override
    public String call(String toolInput) {
        try {
            JsonNode input = MAPPER.readTree(toolInput);
            String query = input.path("query").asText("");
            int limit = input.path("limit").asInt(DEFAULT_LIMIT);
            // 上限保护，防止模型传超大值撑爆上下文
            limit = Math.max(1, Math.min(limit, MAX_LIMIT));

            List<ToolCatalogEntry> results = catalog.search(query, limit);
            if (results.isEmpty()) {
                ObjectNode empty = MAPPER.createObjectNode();
                empty.put("message", "未找到相关工具，请更换关键词后重试，"
                    + "例如：监控歌曲、榜单、播放量、侵权、抖音、版权");
                return empty.toString();
            }
            return formatResults(results).toString();
        } catch (Exception e) {
            throw new RuntimeException("检索工具失败: " + e.getMessage(), e);
        }
    }

    /** 将检索结果格式化为 JSON 数组：静态工具附 params_schema 供模型组装参数 */
    private ArrayNode formatResults(List<ToolCatalogEntry> results) {
        ArrayNode array = MAPPER.createArrayNode();
        for (ToolCatalogEntry entry : results) {
            ObjectNode item = MAPPER.createObjectNode();
            item.put("name", entry.name());
            item.put("type", entry.type());

            if (entry.httpMethod() != null) {
                item.put("http_method", entry.httpMethod());
            }
            if (entry.path() != null) {
                item.put("path", entry.path());
            }

            // 动态工具标注兜底语义：引导模型优先选择等价的 static 工具
            if ("dynamic".equals(entry.type())) {
                item.put("note", "接口直连兜底工具，无 params_schema，参数见 description；"
                    + "结果中存在等价 static 工具时请优先使用 static");
            }

            // 静态工具附参数 schema：模型据此组装 call_tool 的 params 键名
            if ("static".equals(entry.type())) {
                try {
                    JsonNode schema = MAPPER.readTree(entry.callback().getToolDefinition().inputSchema());
                    item.set("params_schema", schema);
                } catch (Exception ignore) {
                    // schema 解析失败时跳过，仅保留描述信息
                }
            }

            item.put("description", truncate(entry.description()));
            array.add(item);
        }
        return array;
    }

    /** 截断描述，避免超长 DB 描述把检索结果撑大 */
    private String truncate(String description) {
        if (description == null || description.length() <= DESCRIPTION_MAX_LENGTH) {
            return description == null ? "" : description;
        }
        return description.substring(0, DESCRIPTION_MAX_LENGTH) + "...";
    }
}
