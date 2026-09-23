package com.aitdc.controller.rag;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.rag.TableMetaStore;
import com.aitdc.rag.TableMetaSyncService;

/**
 * 表元数据管理接口（深度思考"表精准定位"的元数据管道入口）。
 *
 * <ul>
 *   <li>POST /sync：触发全量同步（ClickHouse 结构 → LLM 生成中文描述 → 向量入库，异步执行）</li>
 *   <li>GET /status：查询同步进度</li>
 *   <li>GET /big-tables：大表 Top N 元数据清单（供人工校对 LLM 生成的描述）</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@RestController
@RequestMapping("/ai-tdc/table-meta")
public class TableMetaController {

    private final TableMetaSyncService syncService;
    private final TableMetaStore tableMetaStore;

    public TableMetaController(TableMetaSyncService syncService, TableMetaStore tableMetaStore) {
        this.syncService = syncService;
        this.tableMetaStore = tableMetaStore;
    }

    /**
     * 触发同步。默认 force=false 只增不改（保护页面校对过的字段）；
     * force=true 全字段覆盖已存在的表，仅在确认要重置人工校对结果时使用。
     */
    @PostMapping("/sync")
    public Map<String, Object> sync(@RequestParam(defaultValue = "false") boolean missingOnly,
                                    @RequestParam(defaultValue = "false") boolean force) {
        boolean started = syncService.startSync(missingOnly, force);
        return Map.of(
                "started", started,
                "status", syncService.statusText(),
                "force", force,
                "hint", started ? "同步为异步任务，稍后用 GET /ai-tdc/table-meta/status 查询进度" : "已有同步任务在运行"
        );
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of("status", syncService.statusText(), "metaCount", tableMetaStore.count());
    }

    /** 大表 Top N 元数据清单：人工校对 LLM 生成的中文描述与大表提示是否准确 */
    @GetMapping("/big-tables")
    public List<Map<String, Object>> bigTables(@RequestParam(defaultValue = "20") int limit) {
        return tableMetaStore.topBigTables(Math.min(Math.max(limit, 1), 100));
    }
}
