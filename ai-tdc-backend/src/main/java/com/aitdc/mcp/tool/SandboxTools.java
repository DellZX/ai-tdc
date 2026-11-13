package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.aitdc.model.SandboxDataset;
import com.aitdc.model.SandboxRecord;
import com.aitdc.service.sandbox.SandboxService;

/**
 * 数据沙箱工具集。
 *
 * <p>提供对数据沙箱的查询与删除能力：列出数据集、按名称查询某数据集的全部数据行、
 * 删除数据集；以及附件大表落库后的参数化分析三件套（describe/filter/aggregate，
 * 行数据内存过滤，不传 SQL 串）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Component
public class SandboxTools {

    private static final Logger log = LoggerFactory.getLogger(SandboxTools.class);

    /** 行 JSON 解析器（线程安全，只读复用） */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** filterDataset 单页返回行数上限：防止模型请求大页撑爆上下文 */
    private static final int FILTER_PAGE_SIZE_MAX = 100;

    /** filterDataset 默认页大小 */
    private static final int FILTER_PAGE_SIZE_DEFAULT = 20;

    /** filterDataset 最大返回页码上限：过滤命中行数过大时引导模型收窄过滤条件 */
    private static final int FILTER_PAGE_MAX = 500;

    /** describeDataset 每列样例值数量 */
    private static final int DESCRIBE_SAMPLE_VALUES = 3;

    private final SandboxService sandboxService;

    public SandboxTools(SandboxService sandboxService) {
        this.sandboxService = sandboxService;
    }

    @Tool(description = "列出数据沙箱中的全部数据集。"
            + "当用户想了解之前保存了哪些网页数据、想找一个数据集时使用。无需参数。")
    public String listDatasets() {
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
    }

    @Tool(description = "查询数据沙箱中某个数据集的全部数据行。仅适用于小数据集；"
            + "大表（如用户上传的 Excel/CSV）请改用 filterDataset 分页取数或 aggregateDataset 聚合。"
            + "参数：dataset_name（数据集名称，必填）")
    public String queryDataset(
            @ToolParam(description = "数据集名称") String datasetName) {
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
    }

    @Tool(description = "查看数据集结构概况：列名、推断类型（number/text）、空值率、"
            + "数值列的 min/avg/max 统计与样例值。分析用户上传的大表前先调用本工具了解数据，再决定过滤/聚合。"
            + "参数：dataset_id（数据集 ID，必填）")
    public String describeDataset(
            @ToolParam(description = "数据集 ID") Long datasetId) {
        List<Map<String, String>> rows = loadRows(datasetId);
        if (rows == null) {
            return describeTargetNotFound(datasetId);
        }
        if (rows.isEmpty()) {
            return "数据集 ID=" + datasetId + " 暂无数据行。";
        }

        List<String> columns = collectColumns(rows);
        StringBuilder sb = new StringBuilder()
                .append("数据集 ID=").append(datasetId)
                .append("，共 ").append(rows.size()).append(" 行 ").append(columns.size()).append(" 列。\n");
        for (String col : columns) {
            appendColumnProfile(sb, rows, col);
        }
        sb.append("后续请用 filterDataset 分页取数，或 aggregateDataset 做分组聚合。");
        return sb.toString();
    }

    @Tool(description = "按条件过滤数据集并分页返回命中行。行数据在内存过滤，支持的操作符："
            + "eq(等于)/ne(不等于)/contains(包含)/gt(大于)/gte(大于等于)/lt(小于)/lte(小于等于)，"
            + "数值条件自动按数字比较。参数示例："
            + "[{\"column\":\"平台\",\"op\":\"contains\",\"value\":\"抖音\"}]。"
            + "参数：dataset_id（必填）、filters_json（过滤条件 JSON 数组，可为空串表示不过滤）、"
            + "page_num（页码，默认 1）、page_size（每页行数，默认 20，最大 100）")
    public String filterDataset(
            @ToolParam(description = "数据集 ID") Long datasetId,
            @ToolParam(description = "过滤条件 JSON 数组，可为空") String filtersJson,
            @ToolParam(description = "页码，默认 1", required = false) Integer pageNum,
            @ToolParam(description = "每页行数，默认 20，最大 100", required = false) Integer pageSize) {
        List<Map<String, String>> rows = loadRows(datasetId);
        if (rows == null) {
            return describeTargetNotFound(datasetId);
        }

        List<Map<String, Object>> filters = parseFilters(filtersJson);
        if (filters == null) {
            return "filters_json 解析失败，请传入合法 JSON 数组，"
                    + "格式：[{\"column\":\"列名\",\"op\":\"eq|ne|contains|gt|gte|lt|lte\",\"value\":\"值\"}]";
        }
        List<Map<String, String>> matched = rows.stream()
                .filter(row -> matchesFilters(row, filters))
                .toList();
        if (matched.isEmpty()) {
            return "数据集 ID=" + datasetId + " 没有命中过滤条件的行。";
        }

        int size = normalizePageSize(pageSize);
        int maxPage = (matched.size() + size - 1) / size;
        int page = Math.min(Math.max(pageNum == null || pageNum < 1 ? 1 : pageNum, 1),
                Math.min(maxPage, FILTER_PAGE_MAX));

        StringBuilder sb = new StringBuilder()
                .append("命中 ").append(matched.size()).append(" 行，共 ").append(maxPage).append(" 页，")
                .append("当前第 ").append(page).append("/").append(Math.min(maxPage, FILTER_PAGE_MAX))
                .append(" 页：\n");
        int from = (page - 1) * size;
        int to = Math.min(from + size, matched.size());
        for (Map<String, String> row : matched.subList(from, to)) {
            sb.append(" - ").append(toJson(row)).append("\n");
        }
        if (maxPage > FILTER_PAGE_MAX) {
            sb.append("（命中行数过多仅展示前 ").append(FILTER_PAGE_MAX)
              .append(" 页，请收窄过滤条件或改用 aggregateDataset 聚合）");
        }
        return sb.toString();
    }

    @Tool(description = "对数据集做分组聚合统计：count/sum/avg/min/max。"
            + "适合\"按平台统计销量总和\"\"各分类平均价格\"这类问题，避免全量翻页。"
            + "参数示例：groupByColumns=[\"平台\"]，metricsJson=[{\"column\":\"销量\",\"func\":\"sum\"}]"
            + "（func 取 count/sum/avg/min/max，count 可省略 column）。"
            + "参数：dataset_id（必填）、group_by_columns（分组列名数组，可为空表示全表聚合）、"
            + "metrics_json（指标 JSON 数组，必填）、filters_json（先过滤再聚合，可为空串）")
    public String aggregateDataset(
            @ToolParam(description = "数据集 ID") Long datasetId,
            @ToolParam(description = "分组列名数组，可为空") List<String> groupByColumns,
            @ToolParam(description = "指标 JSON 数组") String metricsJson,
            @ToolParam(description = "过滤条件 JSON 数组，可为空") String filtersJson) {
        List<Map<String, String>> rows = loadRows(datasetId);
        if (rows == null) {
            return describeTargetNotFound(datasetId);
        }

        List<Map<String, Object>> metrics = parseFilters(metricsJson);
        if (metrics == null || metrics.isEmpty()) {
            return "metrics_json 解析失败，请传入合法 JSON 数组，"
                    + "格式：[{\"column\":\"列名\",\"func\":\"count|sum|avg|min|max\"}]";
        }
        List<Map<String, Object>> filters = parseFilters(filtersJson);
        if (filters == null) {
            return "filters_json 解析失败，请传入合法 JSON 数组，可为空串表示不过滤。";
        }

        List<Map<String, String>> matched = rows.stream()
                .filter(row -> matchesFilters(row, filters))
                .toList();
        if (matched.isEmpty()) {
            return "数据集 ID=" + datasetId + " 没有命中过滤条件的行。";
        }

        List<String> groupColumns = groupByColumns == null ? List.of()
                : groupByColumns.stream().filter(StringUtils::hasText).toList();
        // 分组键 → 命中行列表：聚合在分组内完成
        Map<String, List<Map<String, String>>> grouped = new LinkedHashMap<>();
        for (Map<String, String> row : matched) {
            grouped.computeIfAbsent(groupKey(row, groupColumns), k -> new ArrayList<>()).add(row);
        }

        StringBuilder sb = new StringBuilder("聚合结果（共 ").append(grouped.size()).append(" 组）：\n");
        for (Map.Entry<String, List<Map<String, String>>> entry : grouped.entrySet()) {
            sb.append(" - ").append(entry.getKey()).append("：");
            appendMetrics(sb, entry.getValue(), metrics);
        }
        return sb.toString();
    }

    @Tool(description = "删除数据沙箱中某个数据集及其全部数据行。"
            + "当用户想清理某个保存的数据集时使用。"
            + "参数：dataset_name（数据集名称，必填）")
    public String deleteDataset(
            @ToolParam(description = "数据集名称") String datasetName) {
        SandboxDataset dataset = sandboxService.findDataset(datasetName);
        if (dataset == null) {
            return "未找到名为「" + datasetName + "」的数据集，无需删除。";
        }
        sandboxService.deleteDataset(dataset.getId());
        return "已删除数据集「" + datasetName + "」（ID=" + dataset.getId() + "）及其全部数据行。";
    }

    // ==================== 行加载与列结构 ====================

    /** 加载数据集全部行并解析为「列名 → 字符串值」Map 列表；数据集不存在返回 null */
    private List<Map<String, String>> loadRows(Long datasetId) {
        SandboxDataset dataset = sandboxService.findDatasetById(datasetId);
        if (dataset == null) {
            return null;
        }
        List<Map<String, String>> rows = new ArrayList<>(sandboxService.listRecords(datasetId).size());
        for (SandboxRecord record : sandboxService.listRecords(datasetId)) {
            rows.add(parseRecordRow(record.getContentJson()));
        }
        return rows;
    }

    /** 单行 JSON 解析为有序 Map；解析失败返回空 Map 不阻断整表 */
    private Map<String, String> parseRecordRow(String contentJson) {
        try {
            JsonNode node = OBJECT_MAPPER.readTree(contentJson);
            Map<String, String> row = new LinkedHashMap<>();
            node.properties().forEach(entry -> row.put(entry.getKey(), cellText(entry.getValue())));
            return row;
        } catch (Exception e) {
            log.warn("沙箱行 JSON 解析失败: {}", e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    /** 单元格统一转字符串：文本取原文，数字/布尔取字面量，其余转 JSON 文本 */
    private String cellText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isNumber() || node.isBoolean()) {
            return node.asText();
        }
        return node.toString();
    }

    /** 收集全部行的列名并集（按首次出现顺序，保证列展示稳定） */
    private List<String> collectColumns(List<Map<String, String>> rows) {
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, String> row : rows) {
            seen.addAll(row.keySet());
        }
        return new ArrayList<>(seen);
    }

    /** 单列画像：类型推断（数值占比≥80% 视为 number）+ 空值率 + 数值统计 + 样例 */
    private void appendColumnProfile(StringBuilder sb, List<Map<String, String>> rows, String column) {
        int nonEmpty = 0;
        int numeric = 0;
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        double sum = 0;
        List<String> samples = new ArrayList<>(DESCRIBE_SAMPLE_VALUES);

        for (Map<String, String> row : rows) {
            String value = row.getOrDefault(column, "");
            if (!StringUtils.hasText(value)) {
                continue;
            }
            nonEmpty++;
            if (samples.size() < DESCRIBE_SAMPLE_VALUES) {
                samples.add(value);
            }
            Double number = tryParseNumber(value);
            if (number != null) {
                numeric++;
                min = Math.min(min, number);
                max = Math.max(max, number);
                sum += number;
            }
        }

        sb.append(" - ").append(column)
          .append("：").append(numeric >= nonEmpty * 0.8 ? "number" : "text")
          .append("，空值率 ").append(String.format("%.1f%%", (rows.size() - nonEmpty) * 100.0 / rows.size()));
        if (numeric > 0) {
            sb.append("，min=").append(trimNumber(min))
              .append("，avg=").append(trimNumber(sum / numeric))
              .append("，max=").append(trimNumber(max));
        }
        if (!samples.isEmpty()) {
            sb.append("，样例：").append(String.join(" / ", samples));
        }
        sb.append('\n');
    }

    // ==================== 过滤与聚合 ====================

    /** 解析条件/指标 JSON 数组；非法返回 null 便于工具层提示模型重试 */
    private List<Map<String, Object>> parseFilters(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            JsonNode node = OBJECT_MAPPER.readTree(json);
            if (!node.isArray()) {
                return null;
            }
            List<Map<String, Object>> result = new ArrayList<>();
            node.forEach(item -> {
                Map<String, Object> one = new LinkedHashMap<>();
                item.properties().forEach(entry -> one.put(entry.getKey(), entry.getValue().asText()));
                result.add(one);
            });
            return result;
        } catch (Exception e) {
            log.warn("条件 JSON 解析失败: {}", e.getMessage());
            return null;
        }
    }

    /** 逐条条件判断（AND 语义）；数值条件优先按数字比较，无法解析时退化为字符串比较 */
    private boolean matchesFilters(Map<String, String> row, List<Map<String, Object>> filters) {
        for (Map<String, Object> filter : filters) {
            String column = String.valueOf(filter.getOrDefault("column", ""));
            String op = String.valueOf(filter.getOrDefault("op", "eq")).toLowerCase();
            String expected = filter.get("value") == null ? "" : String.valueOf(filter.get("value"));
            String actual = row.getOrDefault(column, "");
            if (!matchesOne(actual, op, expected)) {
                return false;
            }
        }
        return true;
    }

    /** 单条件比较：contains 走包含，gt/lt 系列先尝试数值再退化字符串，eq/ne 直接比较 */
    private boolean matchesOne(String actual, String op, String expected) {
        switch (op) {
            case "contains":
                return actual.contains(expected);
            case "ne":
                return !actual.equals(expected);
            case "gt":
            case "gte":
            case "lt":
            case "lte":
                return compareRange(actual, op, expected);
            case "eq":
            default:
                return actual.equals(expected);
        }
    }

    /** 范围比较：两侧都可解析为数字时按数值，否则按字符串字典序 */
    private boolean compareRange(String actual, String op, String expected) {
        Double actualNum = tryParseNumber(actual);
        Double expectedNum = tryParseNumber(expected);
        int cmp = actualNum != null && expectedNum != null
                ? Double.compare(actualNum, expectedNum)
                : actual.compareTo(expected);
        return switch (op) {
            case "gt" -> cmp > 0;
            case "gte" -> cmp >= 0;
            case "lt" -> cmp < 0;
            case "lte" -> cmp <= 0;
            default -> false;
        };
    }

    /** 生成分组键：无分组列时统一为"全部" */
    private String groupKey(Map<String, String> row, List<String> groupColumns) {
        if (groupColumns.isEmpty()) {
            return "全部";
        }
        List<String> parts = new ArrayList<>(groupColumns.size());
        for (String column : groupColumns) {
            parts.add(column + "=" + row.getOrDefault(column, ""));
        }
        return String.join("，", parts);
    }

    /** 在分组结果后追加各指标计算输出 */
    private void appendMetrics(StringBuilder sb, List<Map<String, String>> rows,
                               List<Map<String, Object>> metrics) {
        List<String> outputs = new ArrayList<>(metrics.size());
        for (Map<String, Object> metric : metrics) {
            String func = String.valueOf(metric.getOrDefault("func", "count")).toLowerCase();
            String column = metric.get("column") == null ? "" : String.valueOf(metric.get("column"));
            outputs.add(column + " " + func + " = " + computeMetric(rows, func, column));
        }
        sb.append(String.join("，", outputs)).append('\n');
    }

    /** 单指标计算：count 直接取行数，其余对列做数值归集（无法解析的值跳过） */
    private String computeMetric(List<Map<String, String>> rows, String func, String column) {
        if ("count".equals(func) || !StringUtils.hasText(column)) {
            return String.valueOf(rows.size());
        }
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        double sum = 0;
        int count = 0;
        for (Map<String, String> row : rows) {
            Double number = tryParseNumber(row.getOrDefault(column, ""));
            if (number == null) {
                continue;
            }
            count++;
            min = Math.min(min, number);
            max = Math.max(max, number);
            sum += number;
        }
        if (count == 0) {
            return "无有效数值";
        }
        return switch (func) {
            case "sum" -> trimNumber(sum);
            case "avg" -> trimNumber(sum / count);
            case "min" -> trimNumber(min);
            case "max" -> trimNumber(max);
            default -> String.valueOf(rows.size());
        };
    }

    // ==================== 通用辅助 ====================

    /** 数字尝试解析：成功返回值，失败返回 null（用于类型推断/数值比较/聚合归集） */
    private Double tryParseNumber(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Double.parseDouble(value.trim().replace(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 数值展示裁剪：整数去掉小数点，小数最多保留 2 位 */
    private String trimNumber(double value) {
        if (value == Math.rint(value) && !Double.isInfinite(value)) {
            return String.valueOf((long) value);
        }
        return String.format("%.2f", value);
    }

    /** 页大小归一化：默认 20，上限 100 */
    private int normalizePageSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) {
            return FILTER_PAGE_SIZE_DEFAULT;
        }
        return Math.min(pageSize, FILTER_PAGE_SIZE_MAX);
    }

    /** 数据集/行不存在时的统一提示 */
    private String describeTargetNotFound(Long datasetId) {
        return "未找到数据集 ID=" + datasetId + "。可先 list_datasets 查看已有数据集，"
                + "或确认上下文里给出的附件数据集 ID 是否正确。";
    }

    /** Map 转 JSON 字符串（行输出用，解析失败兜底 toString） */
    private String toJson(Map<String, String> row) {
        try {
            return OBJECT_MAPPER.writeValueAsString(row);
        } catch (Exception e) {
            return row.toString();
        }
    }
}
