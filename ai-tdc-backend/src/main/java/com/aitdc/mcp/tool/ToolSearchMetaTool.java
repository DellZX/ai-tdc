package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.service.mcp.ToolRegistryStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 工具检索元工具：大模型通过它按业务关键词检索可用工具，而不是把全部工具
 * schema 塞进上下文。
 *
 * <p>检索为混合模式（2026-10-10）：词法粗排（候选池 30）+ 注册中心向量精排（top 30）
 * → RRF 融合（score = Σ 1/(60+rank)）→ 截取 limit 条；向量链路任何失败
 * （网络/维度不一致/注册表异常）降级纯词法，检索永不因精排挂掉。</p>
 *
 * <p>返回结果为 JSON 数组，每项含工具名、类型、方法、路径、描述（截断）；
 * 所有工具均携带 params_schema：静态工具为完整 input schema，动态工具为
 * 扁平参数说明（param_desc 人工优先 + 反射元数据补位），使模型无需看到完整
 * 工具列表即可正确组装 call_tool 的参数（2026-10-12：动态工具此前不带任何
 * 参数信息，模型只能凭语义猜参数名，导致 artist_name/platform 之类错传）。</p>
 *
 * @author ai-tdc
 * @date 2026-08-31
 */
public class ToolSearchMetaTool implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(ToolSearchMetaTool.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 搜索结果中工具描述的截断长度：描述权重已提升，精修描述可放宽到 500 字（2026-10-10） */
    private static final int DESCRIPTION_MAX_LENGTH = 500;

    /** 默认/最大返回条数：默认 15 给动态工具留位（旧值 10 易被静态占满，大麦 bug 场景） */
    private static final int DEFAULT_LIMIT = 15;
    private static final int MAX_LIMIT = 30;

    /** 词法/向量各自候选池大小：比 limit 大，保证 RRF 融合后有得选 */
    private static final int CANDIDATE_POOL = 30;

    /** RRF 融合常数（业界常用 60）：rank 越前贡献越大，双路命中条目天然靠前 */
    private static final double RRF_K = 60;

    private final ToolCatalog catalog;
    /** 工具注册中心（可空：为空时纯词法检索） */
    private final ToolRegistryStore registryStore;
    /** 语义向量模型（可空：为空时纯词法检索） */
    private final EmbeddingModel embeddingModel;

    public ToolSearchMetaTool(ToolCatalog catalog) {
        this(catalog, null, null);
    }

    public ToolSearchMetaTool(ToolCatalog catalog, ToolRegistryStore registryStore,
            EmbeddingModel embeddingModel) {
        this.catalog = catalog;
        this.registryStore = registryStore;
        this.embeddingModel = embeddingModel;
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
                    + "结果中每项均携带 params_schema（参数名→说明），组装 call_tool 的 params 时"
                    + "必须严格使用 params_schema 里的键名，禁止自造参数名（如把 artist_id 写成 artist_name）。"
                    + "若需要 ID 类参数（artist_id/plat_id 等）但只有名称，先搜索对应的查询/列表工具拿到 ID 再调用。"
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

            List<ToolCatalogEntry> results = hybridSearch(query, limit);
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

    /**
     * 混合检索：词法粗排 + 注册中心向量精排 → RRF 融合。
     * 注册中心/向量模型未接入或链路失败时降级纯词法。
     */
    private List<ToolCatalogEntry> hybridSearch(String query, int limit) {
        List<ToolCatalogEntry> lexicalHits = catalog.search(query, CANDIDATE_POOL);
        if (registryStore == null || embeddingModel == null) {
            return trimToLimit(lexicalHits, limit);
        }

        try {
            List<ToolRegistryEntry> semanticHits =
                registryStore.searchByVector(embeddingModel.embed(query), CANDIDATE_POOL);
            return trimToLimit(fuseRrf(lexicalHits, semanticHits), limit);
        } catch (Exception e) {
            // 向量链路任何异常降级纯词法：检索是主链路，精排只是增强
            log.warn("工具语义检索失败，降级纯词法: {}", e.getMessage());
            return trimToLimit(lexicalHits, limit);
        }
    }

    /** RRF 融合：score = Σ 1/(60+rank)，双路同时命中的条目天然排前 */
    private List<ToolCatalogEntry> fuseRrf(List<ToolCatalogEntry> lexicalHits,
            List<ToolRegistryEntry> semanticHits) {
        Map<String, Double> scores = new LinkedHashMap<>();
        Map<String, ToolCatalogEntry> entryByKey = new LinkedHashMap<>();

        // 词法侧：按 toolKey 约定（static:<name> / dynamic:<apiId>）记账
        int rank = 1;
        for (ToolCatalogEntry entry : lexicalHits) {
            String key = toolKeyOf(entry);
            if (key != null) {
                scores.merge(key, 1.0 / (RRF_K + rank), Double::sum);
                entryByKey.putIfAbsent(key, entry);
            }
            rank++;
        }

        // 向量侧：注册中心行映射回目录条目（不在当前用户目录内的行自动丢弃）；
        // 表内只有动态行，沿用 dynamic:<apiId> 约定与词法侧记账对齐
        rank = 1;
        for (ToolRegistryEntry row : semanticHits) {
            ToolCatalogEntry entry = mapRegistryRow(row);
            String key = registryKeyOf(row);
            if (entry != null && key != null) {
                scores.merge(key, 1.0 / (RRF_K + rank), Double::sum);
                entryByKey.putIfAbsent(key, entry);
            }
            rank++;
        }

        List<Map.Entry<String, Double>> sorted = new ArrayList<>(scores.entrySet());
        sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        List<ToolCatalogEntry> merged = new ArrayList<>(sorted.size());
        for (Map.Entry<String, Double> item : sorted) {
            merged.add(entryByKey.get(item.getKey()));
        }
        return merged;
    }

    /** 目录条目 → 注册中心 toolKey（与登记侧约定同构） */
    private String toolKeyOf(ToolCatalogEntry entry) {
        if ("static".equals(entry.type())) {
            return "static:" + entry.name();
        }
        if (entry.callback() instanceof DynamicApiToolCallback dynamic
                && dynamic.getApiId() != null) {
            return "dynamic:" + dynamic.getApiId();
        }
        return null;
    }

    /** 注册中心行 → 记账键（表内只有动态行，沿用 dynamic:<apiId> 约定与词法侧对齐） */
    private String registryKeyOf(ToolRegistryEntry row) {
        return row.getApiId() == null ? null : "dynamic:" + row.getApiId();
    }

    /** 注册中心行 → 目录条目：按 apiId 查目录 */
    private ToolCatalogEntry mapRegistryRow(ToolRegistryEntry row) {
        return row.getApiId() == null ? null : catalog.findByApiId(row.getApiId());
    }

    /** 截取前 limit 条（融合结果可能超 limit） */
    private List<ToolCatalogEntry> trimToLimit(List<ToolCatalogEntry> hits, int limit) {
        return hits.size() > limit ? new ArrayList<>(hits.subList(0, limit)) : hits;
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

            // 动态工具：附扁平参数说明（param_desc 人工优先 + 反射元数据补位），
            // 让模型看到确切的参数名（如 artist_id/platform_id）而不是凭语义猜
            if ("dynamic".equals(entry.type())) {
                if (entry.callback() instanceof DynamicApiToolCallback dynamic) {
                    ObjectNode paramGuide = dynamic.buildParamGuide();
                    if (paramGuide.size() > 0) {
                        item.set("params_schema", paramGuide);
                        item.put("note", "接口直连工具，call_tool 的 params 按 params_schema 的键名平铺传入");
                    } else {
                        item.put("note", "接口直连兜底工具，暂无参数说明，参数见 description；"
                            + "结果中存在等价 static 工具时请优先使用 static");
                    }
                } else {
                    item.put("note", "接口直连兜底工具，参数见 description；"
                        + "结果中存在等价 static 工具时请优先使用 static");
                }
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
