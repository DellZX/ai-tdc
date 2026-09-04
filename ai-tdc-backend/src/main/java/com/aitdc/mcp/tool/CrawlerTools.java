package com.aitdc.mcp.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.model.SandboxDataset;
import com.aitdc.service.crawler.HtmlCrawlerService;
import com.aitdc.service.mcp.McpToolLogService;
import com.aitdc.service.sandbox.SandboxService;

/**
 * 通用爬虫工具集（HtmlUnit 无头浏览器）。
 *
 * <p>提供"抓取任意 URL 交给 AI 提炼展示"与"抓取后结构化入库数据沙箱"两类能力，
 * 属于纯本地实现，不依赖 center-data 后端。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Component
public class CrawlerTools extends LocalToolSupport {

    private final HtmlCrawlerService crawlerService;
    private final SandboxService sandboxService;

    public CrawlerTools(McpToolLogService mcpToolLogService,
                        HtmlCrawlerService crawlerService,
                        SandboxService sandboxService) {
        super(mcpToolLogService);
        this.crawlerService = crawlerService;
        this.sandboxService = sandboxService;
    }

    @Tool(description = "抓取指定 URL 的网页内容并返回正文文本。"
            + "当用户想查看某个页面的数据、要求把某 URL 上的内容抓下来看看或做总结时使用。"
            + "返回的是页面正文文本，由模型进一步提炼；若想长期保存请配合 save_to_sandbox 入库。"
            + "参数：url（目标链接，必填，必须以 http:// 或 https:// 开头）")
    public String fetchUrl(
            @ToolParam(description = "目标链接，如 https://example.com/page") String url) {
        return run("fetchUrl", url, () -> {
            String text = crawlerService.fetchText(url);
            return "已抓取页面正文（长度 " + text.length() + "）：\n" + text;
        });
    }

    @Tool(description = "抓取指定 URL 的网页并把正文作为一条记录保存到数据沙箱的数据集。"
            + "当用户要求把某个 URL 的数据抓下来存起来、便于后续查询时使用。"
            + "参数：url（目标链接，必填）、dataset_name（数据集名称，必填，同名复用已有数据集）、"
            + "remark（备注，可选）")
    public String fetchAndSave(
            @ToolParam(description = "目标链接") String url,
            @ToolParam(description = "数据集名称，同名会复用已有数据集") String datasetName,
            @ToolParam(description = "数据集备注，可选", required = false) String remark) {
        return run("fetchAndSave", "url=" + url + ", dataset=" + datasetName, () -> {
            SandboxDataset dataset = sandboxService.ensureDataset(datasetName, url, remark, null);
            String text = crawlerService.fetchText(url);
            sandboxService.appendRecords(dataset.getId(), java.util.List.of(
                "{\"url\": \"" + escape(url) + "\", \"page_text\": \"" + escape(text)
                    + "\", \"length\": " + text.length() + "}"));
            return "已抓取并保存到数据集「" + dataset.getName() + "」（数据集ID=" + dataset.getId()
                + "，正文长度=" + text.length() + "）。可通过 list_datasets / query_dataset 查看。";
        });
    }

    private String escape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }
}