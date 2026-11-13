package com.aitdc.service.feishu;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 飞书回复 markdown 整形器:把回复里的 ```echarts 围栏块转成 GFM 表格。
 *
 * <p>背景:Web 端会把 ```echarts 块渲染成图表,但飞书卡片 markdown 不支持,
 * 只能按普通代码块展示原始 JSON。本类只作用于飞书渠道(注入方仅
 * {@link FeishuChatBridgeService}),在文本即将进入卡片前做一次展示层转换,
 * 不影响 Web 端对话与渲染。</p>
 *
 * <p>转换规则:</p>
 * <ul>
 *   <li>line/bar:xAxis.data 作首列,每个 series 一列,逐行铺开数据</li>
 *   <li>pie:series[0].data 的 name/value 两列</li>
 *   <li>容错:先剥离模型可能输出的 JS 函数(如 itemStyle.color)与尾逗号再解析;
 *       解析或形状不匹配时保留原代码块兜底,数据始终可见</li>
 *   <li>流式期间未闭合的围栏从起始处截断展示,避免半截 JSON 闪现,闭合后表格自然出现</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-11-02
 */
@Component
public class FeishuReplyMarkdownFormatter {

    /** 完整 echarts 围栏块(非贪婪匹配到最近的闭合围栏) */
    private static final Pattern ECHARTS_BLOCK = Pattern.compile("```echarts\\s*\\n(.*?)```", Pattern.DOTALL);

    /** 模型偶尔输出的 JS 函数字面量(单层大括号),转 JSON 前替换为 null */
    private static final Pattern JS_FUNCTION = Pattern.compile("function\\s*\\([^()]*\\)\\s*\\{[^{}]*\\}");

    /** 对象/数组末尾的尾逗号(ECharts option 手写时常见) */
    private static final Pattern TRAILING_COMMA = Pattern.compile(",\\s*([}\\]])");

    /** 表格行数上限:防止大数据集撑爆卡片 */
    private static final int MAX_ROWS = 20;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 把回复 markdown 中所有完整 echarts 块替换为 GFM 表格,未闭合的围栏尾部截断。
     *
     * @param markdown 原始回复 markdown
     * @return 飞书展示用 markdown(转换失败的部分保留原代码块)
     */
    public String format(String markdown) {
        if (markdown == null || markdown.isEmpty()) {
            return markdown;
        }

        StringBuilder out = new StringBuilder(markdown.length());
        int cursor = 0;
        Matcher matcher = ECHARTS_BLOCK.matcher(markdown);
        while (matcher.find()) {
            String table = toTable(matcher.group(1));
            out.append(markdown, cursor, matcher.start());
            // 转换成功用表格,失败保留原始围栏块兜底(数据仍可见)
            out.append(table != null ? table : matcher.group(0));
            cursor = matcher.end();
        }
        out.append(markdown, cursor, markdown.length());

        return stripUnclosedFence(out.toString());
    }

    /**
     * 截断流式期间未闭合的 echarts 围栏:已转换成功的块不含围栏,保留兜底的完整块自带
     * 闭合围栏,因此这里若发现最后一个 echarts 围栏后没有闭合符,即为未流入完整的半截块。
     */
    private String stripUnclosedFence(String text) {
        int start = text.lastIndexOf("```echarts");
        if (start < 0) {
            return text;
        }
        if (text.indexOf("```", start + "```echarts".length()) < 0) {
            return text.substring(0, start).stripTrailing();
        }
        return text;
    }

    /**
     * 单个 echarts option JSON → GFM 表格;任何解析/形状失败返回 null(由调用方保留原块)。
     */
    private String toTable(String jsonBody) {
        try {
            String cleaned = TRAILING_COMMA.matcher(JS_FUNCTION.matcher(jsonBody).replaceAll("null")).replaceAll("$1");
            JsonNode root = objectMapper.readTree(cleaned);

            // series 兼容数组与单对象两种写法
            JsonNode seriesNode = root.path("series");
            List<JsonNode> series = new ArrayList<>();
            if (seriesNode.isArray()) {
                seriesNode.forEach(series::add);
            } else if (seriesNode.isObject()) {
                series.add(seriesNode);
            }
            if (series.isEmpty()) {
                return null;
            }

            boolean pie = "pie".equals(series.get(0).path("type").asText())
                || isNameValueData(series.get(0).path("data"));
            return pie ? pieTable(series.get(0)) : cartesianTable(root, series);
        } catch (Exception e) {
            return null;
        }
    }

    /** data 元素是否为 {name,value} 对象形态(饼图数据特征) */
    private boolean isNameValueData(JsonNode data) {
        return data.isArray() && data.size() > 0 && data.get(0).isObject() && data.get(0).has("value");
    }

    /**
     * 饼图 → 「名称 | 数值」两列表格。
     */
    private String pieTable(JsonNode series) {
        StringBuilder table = new StringBuilder("| 名称 | 数值 |\n| --- | --- |\n");
        int rows = 0;
        for (JsonNode item : series.path("data")) {
            if (rows >= MAX_ROWS || !item.isObject()) {
                break;
            }
            table.append("| ").append(escapeCell(item.path("name").asText("")))
                .append(" | ").append(escapeCell(item.path("value").asText("")))
                .append(" |\n");
            rows++;
        }
        return table.toString();
    }

    /**
     * line/bar → 类目列 + 每个 series 一列的表格;类目缺省时用序号补位。
     */
    private String cartesianTable(JsonNode root, List<JsonNode> series) {
        // xAxis 兼容单对象与数组(多轴)两种写法,取第一根
        JsonNode xAxis = root.path("xAxis");
        if (xAxis.isArray() && xAxis.size() > 0) {
            xAxis = xAxis.get(0);
        }
        JsonNode categories = xAxis.path("data");
        String firstCol = xAxis.path("name").asText("").isBlank() ? "类目" : xAxis.path("name").asText("").trim();

        // 表头:首列 + 各系列名(缺名用「系列N」)
        StringBuilder table = new StringBuilder("| ").append(firstCol);
        for (int i = 0; i < series.size(); i++) {
            String name = series.get(i).path("name").asText("").isBlank()
                ? "系列" + (i + 1) : series.get(i).path("name").asText("").trim();
            table.append(" | ").append(name);
        }
        table.append(" |\n");

        // 分隔行
        table.append("| ---");
        for (int i = 0; i < series.size(); i++) {
            table.append(" | ---");
        }
        table.append(" |\n");

        // 数据行:类目缺失用序号;系列数据元素兼容纯值与 {value} 对象
        int rowCount = Math.min(categories.size() > 0 ? categories.size() : maxSeriesSize(series), MAX_ROWS);
        for (int row = 0; row < rowCount; row++) {
            String category = categories.size() > 0
                ? cellText(categories.get(row)) : String.valueOf(row + 1);
            table.append("| ").append(category);
            for (JsonNode s : series) {
                JsonNode data = s.path("data");
                JsonNode value = row < data.size() ? data.get(row) : null;
                if (value != null && value.isObject()) {
                    value = value.path("value");
                }
                table.append(" | ").append(value == null || value.isNull() ? "-" : cellText(value));
            }
            table.append(" |\n");
        }
        return table.toString();
    }

    /** 系列中最长 data 的长度(类目缺省时决定行数) */
    private int maxSeriesSize(List<JsonNode> series) {
        int max = 0;
        for (JsonNode s : series) {
            max = Math.max(max, s.path("data").size());
        }
        return max;
    }

    /** 单元格文本:字符串取原文,数值用 JSON 字面量;竖线转义防破坏表格 */
    private String cellText(JsonNode node) {
        String text = node.isTextual() ? node.asText() : node.toString();
        return escapeCell(text);
    }

    private String escapeCell(String text) {
        return text.replace("|", "\\|");
    }
}
