package com.aitdc.controller.rag;

import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.rag.TableMetaStore;
import com.aitdc.rag.TableMetaSyncService;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 表元数据管理接口（AI 数据库管理页后端）。
 *
 * <p>路径前缀 /ai-tdc/table-meta/manage，落在已注册的 operation ai-tdc:table-meta 权限下。
 * 元数据表由管理员人工挑选维护，不做全量自动同步。</p>
 *
 * <ul>
 *   <li>GET /list：分页 + 筛选（table_name/keyword/database/domain/whitelisted），行含向量状态</li>
 *   <li>GET /detail：单表全字段 + embedding 预览文本（buildEmbeddingText 拼接结果）</li>
 *   <li>POST /update：保存人工可维护字段 + 同步重建向量（决策 D4），并即时失效白名单缓存</li>
 *   <li>POST /add：人工挑表新增元数据（ClickHouse 结构 → LLM 草稿 → 入库 + 向量）</li>
 *   <li>POST /regenerate：单表 LLM 重新生成草稿（不落库，决策 D5）</li>
 *   <li>POST /rebuild：批量重建向量（异步），进度经 statusText 随响应返回</li>
 *   <li>POST /whitelist：单表白名单开关（写库后即时失效白名单缓存）</li>
 *   <li>GET /domains：域清单</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
@RestController
@RequestMapping("/ai-tdc/table-meta/manage")
@Validated
public class TableMetaManageController {

    private final TableMetaStore tableMetaStore;
    private final TableMetaSyncService syncService;

    public TableMetaManageController(TableMetaStore tableMetaStore, TableMetaSyncService syncService) {
        this.tableMetaStore = tableMetaStore;
        this.syncService = syncService;
    }

    /** 管理列表：分页 + 筛选，每行含向量状态 has_embedding */
    @GetMapping("/list")
    public Map<String, Object> list(
            @Positive @RequestParam(name = "page_num", defaultValue = "1") int pageNum,
            @Min(1) @Max(500) @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
            @Size(max = 200) @RequestParam(name = "table_name", required = false) String tableName,
            @Size(max = 100) @RequestParam(name = "keyword", required = false) String keyword,
            @Size(max = 100) @RequestParam(name = "database", required = false) String database,
            @Size(max = 100) @RequestParam(name = "domain", required = false) String domain,
            @RequestParam(name = "whitelisted", required = false) Boolean whitelisted) {
        return tableMetaStore.pageMeta(tableName, keyword, database, domain, whitelisted, pageNum, pageSize);
    }

    /** 单表详情：全字段 + columns_json + embedding 预览文本（前端编辑回显与预览校验共用） */
    @GetMapping("/detail")
    public Map<String, Object> detail(
            @Size(max = 100) @RequestParam(name = "database") String database,
            @Size(max = 200) @RequestParam(name = "table") String table) {
        Map<String, Object> row = tableMetaStore.findByKey(database, table);
        if (row == null) {
            throw new IllegalStateException("表 " + database + "." + table + " 不在元数据中，请先执行同步");
        }
        // 预览文本与向量重建共用同一拼接方法，保证所见即所嵌入
        row.put("preview_text", tableMetaStore.buildEmbeddingText(database, table,
            String.valueOf(row.get("table_comment")),
            String.valueOf(row.get("business_domain")),
            String.valueOf(row.get("keywords")),
            String.valueOf(row.get("columns_json"))));
        return row;
    }

    /**
     * 保存人工可维护字段并同步重建向量（决策 D4：保存 = 字段更新 + embedding 即时重建）。
     * 布尔字段缺省时回填库中现值，避免表单漏传导致标志被误翻转。
     */
    @PostMapping("/update")
    public Map<String, Object> update(
            @Size(max = 100) @RequestParam(name = "database") String database,
            @Size(max = 200) @RequestParam(name = "table") String table,
            @RequestParam(name = "table_comment", required = false) String tableComment,
            @RequestParam(name = "business_domain", required = false) String businessDomain,
            @Size(max = 1000) @RequestParam(name = "keywords", required = false) String keywords,
            @Size(max = 500) @RequestParam(name = "big_table_hint", required = false) String bigTableHint,
            @RequestParam(name = "is_big_table", required = false) Boolean isBigTable,
            @RequestParam(name = "whitelisted", required = false) Boolean whitelisted) {
        Map<String, Object> existing = tableMetaStore.findByKey(database, table);
        if (existing == null) {
            throw new IllegalStateException("表 " + database + "." + table + " 不在元数据中，无法更新");
        }
        String comment = tableComment == null ? String.valueOf(existing.get("table_comment")) : tableComment;
        String domain = businessDomain == null ? String.valueOf(existing.get("business_domain")) : businessDomain;
        String kws = keywords == null ? String.valueOf(existing.get("keywords")) : keywords;
        String hint = bigTableHint == null ? String.valueOf(existing.get("big_table_hint")) : bigTableHint;
        boolean big = isBigTable != null ? isBigTable : Boolean.TRUE.equals(existing.get("is_big_table"));
        boolean white = whitelisted != null ? whitelisted : Boolean.TRUE.equals(existing.get("whitelisted"));

        int updated = tableMetaStore.updateMetaFields(database, table, comment, domain, kws, hint, big, white);

        // 保存即重建向量，保证检索语义与人工校对后的字段一致（决策 D4）
        boolean embeddingRebuilt = tableMetaStore.rebuildRowEmbedding(database, table);
        tableMetaStore.refreshWhitelistCache();
        return Map.of("updated", updated > 0, "embeddingRebuilt", embeddingRebuilt);
    }

    /** 新增表元数据（人工挑表录入）：ClickHouse 结构 → LLM 草稿 → 入库并重建向量 */
    @PostMapping("/add")
    public Map<String, Object> add(
            @Size(max = 100) @RequestParam(name = "database") String database,
            @Size(max = 200) @RequestParam(name = "table") String table) {
        return syncService.addTableMeta(database, table);
    }

    /** 单表 LLM 重新生成草稿（不落库，由前端填回表单，决策 D5） */
    @PostMapping("/regenerate")
    public Map<String, Object> regenerate(
            @Size(max = 100) @RequestParam(name = "database") String database,
            @Size(max = 200) @RequestParam(name = "table") String table) {
        return syncService.regenerateTableMeta(database, table);
    }

    /** 批量重建向量：keys 为 "库.表" 数组，空 = 全部元数据行；异步执行 */
    @PostMapping("/rebuild")
    public Map<String, Object> rebuild(
            @RequestParam(name = "keys", required = false) List<String> keys) {
        boolean started = syncService.rebuildEmbeddings(keys);
        return Map.of("started", started, "status", syncService.statusText());
    }

    /** 单表白名单开关（写库后即时失效缓存，绕过 60s TTL） */
    @PostMapping("/whitelist")
    public Map<String, Object> whitelist(
            @Size(max = 100) @RequestParam(name = "database") String database,
            @Size(max = 200) @RequestParam(name = "table") String table,
            @RequestParam(name = "whitelisted") boolean whitelisted) {
        int updated = tableMetaStore.updateWhitelisted(database, table, whitelisted);
        tableMetaStore.refreshWhitelistCache();
        return Map.of("updated", updated > 0, "whitelisted", whitelisted);
    }

    /** 域清单：[{domain, table_count, embedding_count}]，域下拉数据源 */
    @GetMapping("/domains")
    public List<Map<String, Object>> domains() {
        return tableMetaStore.listDomains();
    }
}
