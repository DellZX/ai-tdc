package com.aitdc.rag;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.mcp.tool.DbQueryTools;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 表元数据辅助服务：批量重建向量 + 单表 LLM 重新生成元数据草稿。
 *
 * <p>全量自动同步已下线：元数据表由管理员人工挑选维护（约 98 张），
 * 单表描述经 {@link #regenerateTableMeta} 生成草稿后由人工校对保存（决策 D5）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class TableMetaSyncService {

    private static final Logger log = LoggerFactory.getLogger(TableMetaSyncService.class);

    /** 大表判定阈值：5000 万行以上需要"先时间收敛再计算"的查询提示 */
    private static final long BIG_TABLE_ROWS = 50_000_000L;

    private final DbQueryTools dbQueryTools;
    private final TableMetaStore tableMetaStore;
    private final ChatClient chatClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 重建任务状态（volatile + 原子计数，单实例内只有一个任务在跑） */
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger processed = new AtomicInteger();
    private final AtomicInteger failed = new AtomicInteger();
    private volatile int total;
    private volatile String lastError = "";

    public TableMetaSyncService(DbQueryTools dbQueryTools,
                                TableMetaStore tableMetaStore,
                                ChatClient.Builder chatClientBuilder) {
        this.dbQueryTools = dbQueryTools;
        this.tableMetaStore = tableMetaStore;
        this.chatClient = chatClientBuilder.build();
    }

    /**
     * 触发向量批量重建（异步执行）。
     *
     * @param keys "库.表" 键列表；空 = 全部元数据行
     * @return false 表示已有任务在跑
     */
    public boolean rebuildEmbeddings(java.util.List<String> keys) {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        List<String> targets = (keys == null || keys.isEmpty()) ? tableMetaStore.listAllKeys() : keys;
        CompletableFuture.runAsync(() -> doRebuildEmbeddings(targets));
        return true;
    }

    /** 批量重建向量：只写 embedding 不触碰描述等字段；单表失败不中断 */
    private void doRebuildEmbeddings(List<String> keys) {
        try {
            total = keys.size();
            processed.set(0);
            failed.set(0);
            lastError = "";
            for (String key : keys) {
                int dotIdx = key.indexOf('.');
                if (dotIdx <= 0 || dotIdx == key.length() - 1) {
                    failed.incrementAndGet();
                    lastError = key + ": 键格式非法（应为 库.表）";
                    continue;
                }
                String database = key.substring(0, dotIdx);
                String table = key.substring(dotIdx + 1);
                try {
                    if (tableMetaStore.rebuildRowEmbedding(database, table)) {
                        processed.incrementAndGet();
                    } else {
                        failed.incrementAndGet();
                        lastError = key + ": 元数据行不存在";
                    }
                } catch (Exception e) {
                    failed.incrementAndGet();
                    lastError = key + ": " + e.getMessage();
                    log.warn("[TableMetaSync] 重建向量失败 {}: {}", key, e.getMessage());
                }
            }
            log.info("[TableMetaSync] 向量重建完成: {}", statusText());
        } finally {
            running.set(false);
        }
    }

    /** 重建进度（给管理接口查） */
    public String statusText() {
        return (running.get() ? "运行中" : "空闲")
                + "，总计 " + total + " 张，已处理 " + processed.get()
                + "，失败 " + failed.get()
                + (lastError.isBlank() ? "" : "，最近错误: " + lastError);
    }

    /** 构造 LLM 生成元数据的 prompt（给表名+列名+注释，要结构化 JSON 返回） */
    private String buildPrompt(List<Map<String, Object>> batch,
                               Map<String, List<Map<String, Object>>> columnsByTable) {
        StringBuilder sb = new StringBuilder(
                "你是音乐数据平台的数据治理专家。为下列 ClickHouse 表生成元数据，用于数据表的语义检索。\n"
                + "按表名和列名语义推断表的业务含义。返回纯 JSON 数组（不要 markdown 代码块），每项格式：\n"
                + "{\"table\":\"表名\",\"comment\":\"一句话中文表描述（含数据粒度，如按天/按歌曲）\","
                + "\"domain\":\"业务域（播放日志/榜单/粉丝/演出/演出订单/抖音监控/版权结算/歌曲库/歌手库/专辑/访问统计/短链/其他）\","
                + "\"keywords\":\"中文同义词，逗号分隔，3~6 个\",\"bigTableHint\":\"查询建议或空字符串\"}\n\n"
                + "表清单：\n");
        for (Map<String, Object> table : batch) {
            String name = String.valueOf(table.get("name"));
            sb.append("表 ").append(name).append("（约 ").append(toLong(table.get("total_rows"))).append(" 行）：");
            List<Map<String, Object>> cols = columnsByTable.get(name);
            if (cols != null && !cols.isEmpty()) {
                sb.append("列: ");
                for (Map<String, Object> col : cols) {
                    sb.append(col.get("name")).append("(").append(col.get("type")).append("), ");
                }
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    /** 剥掉 LLM 返回中的思考文本与 markdown 代码块，提取 JSON 数组 */
    private JsonNode parseJsonArray(String raw) throws Exception {
        String text = raw == null ? "" : raw.trim();

        // MiniMax-M3 等推理模型可能在正文前输出 <think>...</think> 推理文本，
        // 其中的方括号会干扰 JSON 提取，先整体剥掉
        text = text.replaceAll("(?s)<think>.*?</think>", "").trim();

        // 优先取 markdown 代码块内容（```json ... ```）
        int fenceStart = text.indexOf("```");
        if (fenceStart >= 0) {
            int fenceEnd = text.indexOf("```", fenceStart + 3);
            if (fenceEnd > fenceStart) {
                String block = text.substring(fenceStart + 3, fenceEnd);
                // 去掉可能的 json 语言标记
                text = block.replaceFirst("(?i)^json\\s*", "").trim();
            }
        }

        // 提取第一个 [ 到最后一个 ] 之间的 JSON 数组
        int start = text.indexOf('[');
        int end = text.lastIndexOf(']');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("LLM 返回中未找到 JSON 数组: " + text.substring(0, Math.min(100, text.length())));
        }
        return objectMapper.readTree(text.substring(start, end + 1));
    }

    /** 从 LLM 返回的 JSON 数组中找到对应表的元数据项 */
    private JsonNode findMeta(JsonNode arr, String tableName) {
        for (JsonNode node : arr) {
            if (tableName.equalsIgnoreCase(node.path("table").asText())) {
                return node;
            }
        }
        return null;
    }

    /** 调 LLM 生成单表元数据并解析（prompt → JsonNode），失败统一转 IllegalStateException */
    private JsonNode generateMeta(String prompt, String table) {
        try {
            String raw = chatClient.prompt().user(prompt).call().content();
            JsonNode meta = findMeta(parseJsonArray(raw), table);
            if (meta == null) {
                throw new IllegalStateException("LLM 返回中未包含表 " + table + " 的元数据");
            }
            return meta;
        } catch (java.io.IOException e) {
            throw new IllegalStateException("LLM 返回解析失败: " + e.getMessage(), e);
        } catch (Exception e) {
            if (e instanceof IllegalStateException ise) {
                throw ise;
            }
            throw new IllegalStateException("LLM 生成失败: " + e.getMessage(), e);
        }
    }

    /** 列结构序列化为精简 JSON（name:type:comment），供元数据入库与后续展示 */
    private String buildColumnsJson(List<Map<String, Object>> columns) {
        if (columns == null || columns.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (Map<String, Object> col : columns) {
            if (sb.length() > 1) sb.append(",");
            sb.append("{\"name\":\"").append(col.get("name"))
              .append("\",\"type\":\"").append(col.get("type")).append("\"}");
        }
        return sb.append("]").toString();
    }

    /** 大表提示合并：LLM 建议存在则用之，否则用默认的时间收敛提示 */
    private String mergeBigHint(String llmHint, long totalRows) {
        String defaultHint = "大表(约 " + totalRows + " 行)，必须先按时间列(如 stat_date)过滤收敛再聚合，禁止全表扫描";
        return llmHint == null || llmHint.isBlank() ? defaultHint : llmHint;
    }

    /**
     * 人工挑选新增一张表的元数据：查 ClickHouse 结构 → LLM 生成草稿 → 入库并重建向量。
     *
     * <p>全量同步已下线，新表由管理员逐张挑选录入（对齐"人工挑表维护"的运维模式）。
     * embedding 先置空入库，再经 rebuildRowEmbedding 补齐。</p>
     *
     * @return {added, exists, embeddingRebuilt, tableComment, businessDomain, keywords}
     * @throws IllegalStateException 表不存在或 LLM 返回无法解析
     */
    public Map<String, Object> addTableMeta(String database, String table) {
        if (tableMetaStore.findByKey(database, table) != null) {
            return Map.of("added", false, "exists", true);
        }
        JdbcTemplate ch = dbQueryTools.jdbcFor(database);

        List<Map<String, Object>> columns = ch.queryForList(
            "SELECT name, type, comment FROM system.columns WHERE database = ? AND table = ? ORDER BY position",
            database, table);
        if (columns.isEmpty()) {
            throw new IllegalStateException("表 " + database + "." + table + " 不存在或无列结构");
        }

        Long rowsObj = ch.queryForObject(
            "SELECT total_rows FROM system.tables WHERE database = ? AND name = ?", Long.class, database, table);
        long totalRows = rowsObj == null ? 0 : rowsObj;

        // LLM 生成草稿：单表即单元素批次，复用 prompt 构造与解析
        List<Map<String, Object>> batch = List.of(Map.of(
            "database", database, "name", table, "total_rows", totalRows));
        JsonNode meta = generateMeta(buildPrompt(batch, Map.of(table, columns)), table);

        String comment = meta.path("comment").asText("");
        String domain = meta.path("domain").asText("其他");
        String keywords = meta.path("keywords").asText("");
        boolean bigTable = totalRows >= BIG_TABLE_ROWS;
        // 大表提示优先用 LLM 给的查询建议；行数达到阈值的表强制补充时间收敛提示
        String bigHint = bigTable
                ? mergeBigHint(meta.path("bigTableHint").asText(""), totalRows)
                : meta.path("bigTableHint").asText("");

        tableMetaStore.insertIfAbsent(database, table, comment, domain, keywords,
                bigTable, bigHint, buildColumnsJson(columns), totalRows, null);
        boolean embeddingRebuilt = tableMetaStore.rebuildRowEmbedding(database, table);
        log.info("[TableMetaSync] 新增表元数据 {}.{}（domain={}，向量重建={}）", database, table, domain, embeddingRebuilt);
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("added", true);
        result.put("exists", false);
        result.put("embeddingRebuilt", embeddingRebuilt);
        result.put("tableComment", comment);
        result.put("businessDomain", domain);
        result.put("keywords", keywords);
        return result;
    }

    /**
     * 单表 LLM 重新生成元数据草稿：查列结构 → 构造 prompt 与解析逻辑 → 返回草稿。
     *
     * <p><b>不落库</b>：草稿由前端填回编辑表单，人工确认后走 /update 保存（决策 D5）。</p>
     *
     * @return 草稿 Map（tableComment/businessDomain/keywords/bigTableHint/isBigTable）
     * @throws IllegalStateException 表不存在或 LLM 返回无法解析
     */
    public Map<String, Object> regenerateTableMeta(String database, String table) {
        JdbcTemplate ch = dbQueryTools.jdbcFor(database);

        List<Map<String, Object>> columns = ch.queryForList(
            "SELECT name, type, comment FROM system.columns WHERE database = ? AND table = ? ORDER BY position",
            database, table);
        if (columns.isEmpty()) {
            throw new IllegalStateException("表 " + database + "." + table + " 不存在或无列结构");
        }

        Long rowsObj = ch.queryForObject(
            "SELECT total_rows FROM system.tables WHERE database = ? AND name = ?", Long.class, database, table);
        long totalRows = rowsObj == null ? 0 : rowsObj;

        // 单表即单元素批次，复用 prompt 构造与 JSON 解析
        List<Map<String, Object>> batch = List.of(Map.of(
            "database", database, "name", table, "total_rows", totalRows));
        Map<String, List<Map<String, Object>>> columnsByTable = Map.of(table, columns);
        JsonNode meta = generateMeta(buildPrompt(batch, columnsByTable), table);

        boolean bigTable = totalRows >= BIG_TABLE_ROWS;
        Map<String, Object> draft = new java.util.LinkedHashMap<>();
        draft.put("database", database);
        draft.put("table", table);
        draft.put("tableComment", meta.path("comment").asText(""));
        draft.put("businessDomain", meta.path("domain").asText("其他"));
        draft.put("keywords", meta.path("keywords").asText(""));
        draft.put("bigTableHint", meta.path("bigTableHint").asText(""));
        draft.put("isBigTable", bigTable);
        draft.put("totalRows", totalRows);
        return draft;
    }

    private long toLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }
}
