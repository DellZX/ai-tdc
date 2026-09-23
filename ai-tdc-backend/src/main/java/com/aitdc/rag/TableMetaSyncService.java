package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.mcp.tool.DbQueryTools;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 表元数据同步服务：ClickHouse 表结构 → LLM 批量生成中文描述 → 向量入库。
 *
 * <p>这是"表精准定位"的元数据生成管道（Vanna 模式的 DDL 训练阶段）：</p>
 * <ol>
 *   <li>读 ClickHouse system.tables / system.columns，取全部业务表结构；</li>
 *   <li>按批（8 张/批）交主模型（百炼 deepseek-v4.1-flash）生成：中文表描述 / 业务域 / 同义词关键词 / 大表查询提示；</li>
 *   <li>拼接"表名+描述+业务域+关键词"文本做 embedding，UPSERT 进 ai_td_table_meta。</li>
 * </ol>
 *
 * <p>同步为异步任务（约 50 次 LLM 调用），进度通过 {@link #statusText()} 查询；
 * 重复执行幂等（覆盖更新），新表自动补齐。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class TableMetaSyncService {

    private static final Logger log = LoggerFactory.getLogger(TableMetaSyncService.class);

    /** 大表判定阈值：5000 万行以上需要"先时间收敛再计算"的查询提示 */
    private static final long BIG_TABLE_ROWS = 50_000_000L;

    /** 每次 LLM 调用处理的表数量：8 张一批，兼顾 prompt 长度与调用次数 */
    private static final int BATCH_SIZE = 8;

    private final DbQueryTools dbQueryTools;
    private final TableMetaStore tableMetaStore;
    private final EmbeddingModel embeddingModel;
    private final ChatClient chatClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 同步任务状态（volatile + 原子计数，单实例内只有一个同步任务在跑） */
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger processed = new AtomicInteger();
    private final AtomicInteger failed = new AtomicInteger();
    private volatile int total;
    private volatile String lastError = "";

    public TableMetaSyncService(DbQueryTools dbQueryTools,
                                TableMetaStore tableMetaStore,
                                EmbeddingModel embeddingModel,
                                ChatClient.Builder chatClientBuilder) {
        this.dbQueryTools = dbQueryTools;
        this.tableMetaStore = tableMetaStore;
        this.embeddingModel = embeddingModel;
        this.chatClient = chatClientBuilder.build();
    }

    /**
     * 触发同步（异步执行）。返回 false 表示已有任务在跑。
     *
     * @param missingOnly true=增量模式，只生成 PG 中还没有元数据的表（补齐失败/新增的表）
     * @param force       true=覆盖更新已存在的表（upsertForce）；
     *                    false=只增不改（insertIfAbsent），保护页面人工校对过的字段（决策 D3）
     */
    public boolean startSync(boolean missingOnly, boolean force) {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        CompletableFuture.runAsync(() -> syncAll(missingOnly, force));
        return true;
    }

    /**
     * 触发向量批量重建（异步执行）。复用同步任务的 running/进度模型。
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

    /** 同步进度（给管理接口查） */
    public String statusText() {
        return (running.get() ? "运行中" : "空闲")
                + "，总计 " + total + " 张，已处理 " + processed.get()
                + "，失败 " + failed.get()
                + (lastError.isBlank() ? "" : "，最近错误: " + lastError);
    }

    /** 同步主流程：拉取业务表（增量模式跳过已有元数据的）→ 分批 LLM 生成 → 向量入库 */
    private void syncAll(boolean missingOnly, boolean force) {
        try {
            // 增量模式：先为"有描述但缺向量"的表补齐 embedding（手工灌入审查过的表）。
            // 只写向量不覆盖描述，不调 LLM、不查 ClickHouse——跨库只读权限未开时也能补
            int filled = missingOnly ? fillMissingEmbeddings() : 0;

            List<Map<String, Object>> tables = loadAllTables();

            // 表级白名单生效时只同步对 AI 开放的表：
            // 管理员从 ai_td_table_meta 删除/关闭的表不会被同步任务重新灌回（新行默认开放，属高危）
            if (tableMetaStore.whitelistActive()) {
                java.util.Set<String> whitelist = tableMetaStore.whitelistedTables();
                tables = tables.stream()
                        .filter(t -> whitelist.contains(
                                String.valueOf(t.get("database")) + "." + t.get("name")))
                        .toList();
            }

            // 增量模式：只保留 PG 中尚无元数据（或缺向量）的表，避免重复调 LLM 覆盖已校对的数据
            if (missingOnly) {
                java.util.Set<String> existing = tableMetaStore.existingKeys();
                tables = tables.stream()
                        .filter(t -> !existing.contains(t.get("database") + "." + t.get("name")))
                        .toList();
            }

            // 统计口径：补向量张数（仅增量模式有）+ 本轮 LLM 处理表数
            total = filled + tables.size();
            processed.set(filled);
            failed.set(0);

            for (int i = 0; i < tables.size(); i += BATCH_SIZE) {
                List<Map<String, Object>> batch = tables.subList(i, Math.min(i + BATCH_SIZE, tables.size()));
                processBatch(batch, force);
            }
            log.info("[TableMetaSync] 元数据同步完成: {}", statusText());
        } catch (Exception e) {
            lastError = e.getMessage();
            log.error("[TableMetaSync] 元数据同步失败: {}", e.getMessage(), e);
        } finally {
            running.set(false);
        }
    }

    /**
     * 为"有描述但缺向量"的表补齐 embedding（手工灌入/审查过的表）。
     * 只写 embedding 不覆盖其他字段，不调 LLM、不查 ClickHouse；返回补齐张数（不计入 processed）。
     */
    private int fillMissingEmbeddings() {
        List<Map<String, Object>> rows = tableMetaStore.rowsWithoutEmbedding();
        if (rows.isEmpty()) {
            return 0;
        }
        log.info("[TableMetaSync] 补向量：{} 张表缺 embedding，仅生成向量不覆盖描述", rows.size());
        for (Map<String, Object> row : rows) {
            String database = String.valueOf(row.get("database_name"));
            String table = String.valueOf(row.get("table_name"));
            try {
                String text = tableMetaStore.buildEmbeddingText(database, table,
                        String.valueOf(row.get("table_comment")),
                        String.valueOf(row.get("business_domain")),
                        String.valueOf(row.get("keywords")),
                        String.valueOf(row.get("columns_json")));
                tableMetaStore.updateEmbedding(database, table, embeddingModel.embed(text));
            } catch (Exception e) {
                lastError = database + "." + table + ": " + e.getMessage();
                log.warn("[TableMetaSync] 补向量失败 {}.{}: {}", database, table, e.getMessage());
            }
        }
        return rows.size();
    }

    /** 读取两个库的全部业务表（过滤 ClickHouse 内部表），带行数与列结构 */
    private List<Map<String, Object>> loadAllTables() {
        JdbcTemplate ch = dbQueryTools.jdbcTemplate();
        List<Map<String, Object>> tables = new ArrayList<>();
        for (String database : List.of("view_data", "center_data")) {
            tables.addAll(ch.queryForList(
                "SELECT database, name, total_rows FROM system.tables "
                    + "WHERE database = ? AND name NOT LIKE '.inner%'", database));
        }
        return tables;
    }

    /** 处理一批表：LLM 生成元数据 → 逐表 embedding 入库；单批失败不中断整体。
     * force=false 走 insertIfAbsent（只增不改），true 走 upsertForce（全字段覆盖） */
    private void processBatch(List<Map<String, Object>> batch, boolean force) {
        Map<String, List<Map<String, Object>>> columnsByTable = loadColumns(batch);

        try {
            // LLM 一次生成整批表的描述，返回 JSON 数组
            String prompt = buildPrompt(batch, columnsByTable);
            String raw = chatClient.prompt().user(prompt).call().content();
            JsonNode arr = parseJsonArray(raw);

            for (Map<String, Object> table : batch) {
                String name = String.valueOf(table.get("name"));
                JsonNode meta = findMeta(arr, name);
                if (meta == null) {
                    failed.incrementAndGet();
                    continue;
                }

                long totalRows = toLong(table.get("total_rows"));
                boolean bigTable = totalRows >= BIG_TABLE_ROWS;
                String comment = meta.path("comment").asText("");
                String domain = meta.path("domain").asText("其他");
                String keywords = meta.path("keywords").asText("");
                // 大表提示优先用 LLM 给的查询建议；行数达到阈值的表强制补充时间收敛提示
                String bigHint = bigTable
                        ? mergeBigHint(meta.path("bigTableHint").asText(""), totalRows)
                        : meta.path("bigTableHint").asText("");

                String columnsJson = buildColumnsJson(columnsByTable.get(name));
                String embeddingText = tableMetaStore.buildEmbeddingText(
                        String.valueOf(table.get("database")), name, comment, domain, keywords, columnsJson);

                float[] embedding = embeddingModel.embed(embeddingText);
                if (force) {
                    tableMetaStore.upsertForce(
                            String.valueOf(table.get("database")), name, comment, domain, keywords,
                            bigTable, bigHint, columnsJson, totalRows, embedding);
                } else {
                    // 默认只增不改: 已校对的描述/关键词/白名单不被同步任务覆盖（决策 D3）
                    tableMetaStore.insertIfAbsent(
                            String.valueOf(table.get("database")), name, comment, domain, keywords,
                            bigTable, bigHint, columnsJson, totalRows, embedding);
                }
                processed.incrementAndGet();
            }
        } catch (Exception e) {
            // 整批失败（LLM 超时/解析异常）：计入失败数，继续下一批
            failed.addAndGet(batch.size());
            lastError = e.getMessage();
            log.warn("[TableMetaSync] 批次失败(跳过 {} 张): {}", batch.size(), e.getMessage());
        }
    }

    /** 一次查询本批全部表的列结构（system.columns IN 批量，避免逐表往返） */
    private Map<String, List<Map<String, Object>>> loadColumns(List<Map<String, Object>> batch) {
        Map<String, List<Map<String, Object>>> grouped = new java.util.LinkedHashMap<>();
        // 按库分组查询（view_data / center_data 同实例不同库，IN 批量各查一次）
        Map<String, List<String>> tablesByDb = new java.util.LinkedHashMap<>();
        for (Map<String, Object> table : batch) {
            tablesByDb.computeIfAbsent(String.valueOf(table.get("database")), k -> new ArrayList<>())
                    .add(String.valueOf(table.get("name")));
        }
        for (Map.Entry<String, List<String>> entry : tablesByDb.entrySet()) {
            List<String> names = entry.getValue();
            String placeholders = String.join(",", names.stream().map(n -> "?").toArray(String[]::new));
            // 参数顺序：database 占位符 + 各表名占位符
            Object[] params = new String[names.size() + 1];
            params[0] = entry.getKey();
            for (int i = 0; i < names.size(); i++) {
                params[i + 1] = names.get(i);
            }
            List<Map<String, Object>> all = dbQueryTools.jdbcTemplate().queryForList(
                    "SELECT table, name, type, comment FROM system.columns "
                            + "WHERE database = ? AND table IN (" + placeholders + ")",
                    params);
            for (Map<String, Object> col : all) {
                grouped.computeIfAbsent(String.valueOf(col.get("table")), k -> new ArrayList<>()).add(col);
            }
        }
        return grouped;
    }

    /** 构造 LLM 批量生成元数据的 prompt（给表名+列名+注释，要结构化 JSON 返回） */
    private String buildPrompt(List<Map<String, Object>> batch,
                               Map<String, List<Map<String, Object>>> columnsByTable) {
        StringBuilder sb = new StringBuilder(
                "你是音乐数据平台的数据治理专家。为下列 ClickHouse 表生成元数据，用于数据表的语义检索。\n"
                + "按表名和列名语义推断表的业务含义。返回纯 JSON 数组（不要 markdown 代码块），每项格式：\n"
                + "{\"table\":\"表名\",\"comment\":\"一句话中文表描述（含数据粒度，如按天/按歌曲）\","
                + "\"domain\":\"业务域（播放日志/榜单/粉丝/演出/抖音监控/版权结算/歌曲库/歌手库/专辑/其他）\","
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

    /**
     * 单表 LLM 重新生成元数据草稿：查列结构 → 复用批量 prompt 与解析逻辑 → 返回草稿。
     *
     * <p><b>不落库</b>：草稿由前端填回编辑表单，人工确认后走 /update 保存（决策 D5）。</p>
     *
     * @return 草稿 Map（tableComment/businessDomain/keywords/bigTableHint/isBigTable）
     * @throws IllegalStateException 表不存在或 LLM 返回无法解析
     */
    public Map<String, Object> regenerateTableMeta(String database, String table) {
        JdbcTemplate ch = dbQueryTools.jdbcTemplate();

        List<Map<String, Object>> columns = ch.queryForList(
            "SELECT name, type, comment FROM system.columns WHERE database = ? AND table = ? ORDER BY position",
            database, table);
        if (columns.isEmpty()) {
            throw new IllegalStateException("表 " + database + "." + table + " 不存在或无列结构");
        }

        Long rowsObj = ch.queryForObject(
            "SELECT total_rows FROM system.tables WHERE database = ? AND name = ?", Long.class, database, table);
        long totalRows = rowsObj == null ? 0 : rowsObj;

        // 复用批量管道的 prompt 构造与 JSON 解析，单表即单元素批次
        List<Map<String, Object>> batch = List.of(Map.of(
            "database", database, "name", table, "total_rows", totalRows));
        Map<String, List<Map<String, Object>>> columnsByTable = Map.of(table, columns);
        String prompt = buildPrompt(batch, columnsByTable);
        try {
            String raw = chatClient.prompt().user(prompt).call().content();
            JsonNode meta = findMeta(parseJsonArray(raw), table);
            if (meta == null) {
                throw new IllegalStateException("LLM 返回中未包含表 " + table + " 的元数据");
            }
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
        } catch (java.io.IOException e) {
            throw new IllegalStateException("LLM 返回解析失败: " + e.getMessage(), e);
        } catch (Exception e) {
            if (e instanceof IllegalStateException ise) {
                throw ise;
            }
            throw new IllegalStateException("LLM 生成失败: " + e.getMessage(), e);
        }
    }

    /** 大表提示合并：LLM 建议存在则用之，否则用默认的时间收敛提示 */
    private String mergeBigHint(String llmHint, long totalRows) {
        String defaultHint = "大表(约 " + totalRows + " 行)，必须先按时间列(如 stat_date)过滤收敛再聚合，禁止全表扫描";
        return llmHint == null || llmHint.isBlank() ? defaultHint : llmHint;
    }

    private long toLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }
}
