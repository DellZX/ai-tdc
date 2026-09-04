package com.aitdc.mcp.tool;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.model.SandboxDataset;
import com.aitdc.model.SandboxRecord;
import com.aitdc.service.mcp.McpToolLogService;
import com.aitdc.service.sandbox.SandboxService;

/**
 * 数据沙箱工具集。
 *
 * <p>提供对数据沙箱的查询与删除能力：列出数据集、按名称查询某数据集的全部数据行、
 * 删除数据集。抓取入库本身由 {@link CrawlerTools#fetchAndSave} 完成。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Component
public class SandboxTools extends LocalToolSupport {

    private final SandboxService sandboxService;

    public SandboxTools(McpToolLogService mcpToolLogService, SandboxService sandboxService) {
        super(mcpToolLogService);
        this.sandboxService = sandboxService;
    }

    @Tool(description = "列出数据沙箱中的全部数据集。"
            + "当用户想了解之前保存了哪些网页数据、想找一个数据集时使用。无需参数。")
    public String listDatasets() {
        return run("listDatasets", "", () -> {
            List<SandboxDataset> datasets = sandboxService.listDatasets();
            if (datasets.isEmpty()) {
                return "数据沙箱中暂无数据集。可先用 fetch_and_save 抓取 URL 入库。";
            }
            StringBuilder sb = new StringBuilder("数据沙箱数据集列表：\n");
            for (SandboxDataset d : datasets) {
                sb.append(" - ID=").append(d.getId())
                  .append("，名称=").append(d.getName())
                  .append("，来源URL=").append(d.getSourceUrl() == null ? "-" : d.getSourceUrl())
                  .append("\n");
            }
            return sb.toString();
        });
    }

    @Tool(description = "查询数据沙箱中某个数据集的全部数据行。"
            + "当用户想把之前抓取保存的数据取出来看时使用。"
            + "参数：dataset_name（数据集名称，必填）")
    public String queryDataset(
            @ToolParam(description = "数据集名称") String datasetName) {
        return run("queryDataset", datasetName, () -> {
            SandboxDataset dataset = sandboxService.findDataset(datasetName);
            if (dataset == null) {
                return "未找到名为「" + datasetName + "」的数据集。可先 list_datasets 查看已有数据集。";
            }
            List<SandboxRecord> records = sandboxService.listRecords(dataset.getId());
            if (records.isEmpty()) {
                return "数据集「" + dataset.getName() + "」暂无数据行。";
            }
            StringBuilder sb = new StringBuilder("数据集「" + dataset.getName() + "」共 " + records.size() + " 条数据：\n");
            for (SandboxRecord r : records) {
                sb.append(" - ").append(r.getContentJson()).append("\n");
            }
            return sb.toString();
        });
    }

    @Tool(description = "删除数据沙箱中某个数据集及其全部数据行。"
            + "当用户想清理某个保存的数据集时使用。"
            + "参数：dataset_name（数据集名称，必填）")
    public String deleteDataset(
            @ToolParam(description = "数据集名称") String datasetName) {
        return run("deleteDataset", datasetName, () -> {
            SandboxDataset dataset = sandboxService.findDataset(datasetName);
            if (dataset == null) {
                return "未找到名为「" + datasetName + "」的数据集，无需删除。";
            }
            sandboxService.deleteDataset(dataset.getId());
            return "已删除数据集「" + datasetName + "」（ID=" + dataset.getId() + "）及其全部数据行。";
        });
    }
}