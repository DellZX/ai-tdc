package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.rag.TableMetaStore;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 表结构探索工具集（深度思考专用，配合 {@link DbQueryTools} 的 queryDb 使用）。
 *
 * <p>提供"搜表 → 列表 → 学结构"三件套，全部支持 view_data / center_data 双库：</p>
 * <ul>
 *   <li>{@link #searchTables}：语义检索元数据库（中文描述/业务域/关键词），精准定位该查哪些表</li>
 *   <li>{@link #listDbTables}：列出指定库的表清单</li>
 *   <li>{@link #describeTable}：查看某表的列结构</li>
 * </ul>
 *
 * <p>searchTables 依赖元数据表 ai_td_table_meta（由 TableMetaSyncService 用 LLM 批量生成），
 * 未同步时返回提示引导模型降级到 listDbTables。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class TableExploreTools extends LocalToolSupport {

    private final DbQueryTools dbQueryTools;
    private final TableMetaStore tableMetaStore;

    public TableExploreTools(McpToolLogService mcpToolLogService,
                             DbQueryTools dbQueryTools,
                             TableMetaStore tableMetaStore) {
        super(mcpToolLogService);
        this.dbQueryTools = dbQueryTools;
        this.tableMetaStore = tableMetaStore;
    }

    @Tool(description = "按自然语言问题检索相关数据表（深度思考模式查数据库的第一步）。"
            + "基于表元数据（中文描述/业务域/关键词）语义匹配，返回最相关的表及说明。"
            + "例如：query='最近一个月抖音歌曲播放量' 会返回播放日志类表。"
            + "拿到候选表后用 describeTable 看列结构，再写 SELECT 用 queryDb 执行。"
            + "参数：query（业务问题描述，如：版权结算金额明细）。")
    public String searchTables(@ToolParam(description = "业务问题描述，如：网易云歌手粉丝变化") String query) {
        return run("searchTables", "query=" + query, () -> tableMetaStore.searchAsText(query, 5));
    }

    @Tool(description = "列出指定 ClickHouse 库的数据表清单。database 可选 view_data（主查询库，"
            + "含播放日志/榜单/粉丝/演出/抖音监控等业务表）或 center_data（业务明细库，"
            + "含 DMH 版权结算/歌曲清单/专辑等表），默认 view_data。")
    public String listDbTables(
            @ToolParam(description = "库名：view_data 或 center_data，默认 view_data", required = false)
            String database) {
        return run("listDbTables", "database=" + database, () -> {
            String resolved = dbQueryTools.resolveDatabase(database);
            // 过滤 ClickHouse 内部表（.inner_id.* 物化视图内部表），只展示业务表
            List<Map<String, Object>> rows = dbQueryTools.jdbcTemplate().queryForList(
                    "SELECT name, comment, total_rows FROM system.tables "
                            + "WHERE database = ? AND name NOT LIKE '.inner%' ORDER BY name", resolved);

            StringBuilder sb = new StringBuilder("库 ").append(resolved).append(" 共有 ")
                    .append(rows.size()).append(" 张表：\n");
            for (Map<String, Object> row : rows) {
                sb.append("- ").append(row.get("name"));
                Object comment = row.get("comment");
                if (comment != null && !comment.toString().isBlank()) {
                    sb.append("（").append(comment).append("）");
                }
                Object totalRows = row.get("total_rows");
                if (totalRows != null) {
                    sb.append(" 约 ").append(totalRows).append(" 行");
                }
                sb.append("\n");
            }
            return sb.toString();
        });
    }

    @Tool(description = "查看某张表的列结构（列名/类型/注释）。database 可选 view_data / center_data，"
            + "默认 view_data。确定相关表后先用它了解怎么查，再写 SELECT 语句用 queryDb 执行。")
    public String describeTable(
            @ToolParam(description = "表名，如 dmh_taihe_track_list") String tableName,
            @ToolParam(description = "库名：view_data 或 center_data，默认 view_data", required = false)
            String database) {
        return run("describeTable", "table=" + tableName + ", database=" + database, () -> {
            String resolved = dbQueryTools.resolveDatabase(database);
            List<Map<String, Object>> rows = dbQueryTools.jdbcTemplate().queryForList(
                    "SELECT name, type, comment FROM system.columns "
                            + "WHERE database = ? AND table = ? ORDER BY position", resolved, tableName);

            if (rows.isEmpty()) {
                return "表 " + tableName + " 在库 " + resolved + " 中不存在，"
                        + "请先用 searchTables 检索或 listDbTables 查看可用表。";
            }

            StringBuilder sb = new StringBuilder("表 ").append(resolved).append(".").append(tableName)
                    .append(" 共 ").append(rows.size()).append(" 列：\n");
            for (Map<String, Object> row : rows) {
                sb.append("- ").append(row.get("name")).append(" ").append(row.get("type"));
                Object comment = row.get("comment");
                if (comment != null && !comment.toString().isBlank()) {
                    sb.append("（").append(comment).append("）");
                }
                sb.append("\n");
            }
            return sb.toString();
        });
    }
}
