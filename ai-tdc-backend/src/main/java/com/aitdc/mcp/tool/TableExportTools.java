package com.aitdc.mcp.tool;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.dto.ExcelSheetData;
import com.aitdc.model.ChatAttachment;
import com.aitdc.model.SandboxDataset;
import com.aitdc.model.SandboxRecord;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.document.DocumentRenderService;
import com.aitdc.service.sandbox.SandboxService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 分片表导出工具集（begin/append/finish 三段式）：模型分批把数据行送服务端暂存，
 * 全部追加完后一次性渲染 Excel 附件——行数据不经过模型输出长文本，规避单次工具
 * 返回 5 万字符截断与"手拼 rows 烧两遍上下文"的问题。
 *
 * <p>暂存复用数据沙箱两表（ai_td_sandbox_dataset/ai_td_sandbox_record）：
 * begin 建数据集（列名存 remark），append 分批追加行（≤200 行/次），
 * finish 全量渲染 xlsx 落 FastDFS + ai_td_chat_attachment（source=ai_generated），
 * 导出完成即删除暂存数据集。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@Component
public class TableExportTools {

    private static final Logger log = LoggerFactory.getLogger(TableExportTools.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** 附件下载相对路径模板（对齐 DataExportTools，走后端代理接口鉴权下载） */
    private static final String DOWNLOAD_URL_TEMPLATE = "/ai-tdc/chat/attachments/%d/download";

    /** 单次 append 行数上限：控制单工具调用请求体规模，超出分批调用 */
    private static final int APPEND_ROWS_LIMIT = 200;

    /** 导出总行数硬上限（finish 时校验，防无限 append 撑爆渲染与存储） */
    private static final int MAX_TOTAL_ROWS = 20000;

    /** 列数上限：防脏数据撑爆表头 */
    private static final int MAX_COLUMNS = 50;

    /** 列名长度上限 */
    private static final int MAX_COLUMN_LENGTH = 100;

    private final SandboxService sandboxService;
    private final DocumentRenderService renderService;
    private final ChatAttachmentService attachmentService;

    public TableExportTools(SandboxService sandboxService,
                            DocumentRenderService renderService,
                            ChatAttachmentService attachmentService) {
        this.sandboxService = sandboxService;
        this.renderService = renderService;
        this.attachmentService = attachmentService;
    }

    @Tool(description = "分片导出第一步：建一张服务端暂存表并声明列名。适用于工具结果被截断"
            + "（truncated=true）且 exportData 不适用的场景——把已拿到的数据分批 append 后合成 Excel。"
            + "返回 dataset_id，后续 appendTableRows/finishTableExport 均传该 id。")
    public String beginTableExport(
            @ToolParam(description = "文件名，不含扩展名") String fileName,
            @ToolParam(description = "列名 JSON 数组字符串，如 [\"歌曲名\",\"播放量\"]；顺序与后续每行数据一一对应") String columnsJson) {
        try {
            List<String> columns = parseColumns(columnsJson);
            Integer userId = AuthContextHolder.getUserId();
            String sessionId = ChatContextHolder.getSessionId();
            if (userId == null || sessionId == null) {
                return errorJson("无法识别当前用户/会话，导出失败");
            }
            // 唯一命名保证每次 begin 新建数据集（时间戳防同名复用串数据）
            String datasetName = "AI导出:" + sessionId + "-" + fileName + "-" + System.currentTimeMillis();
            SandboxDataset dataset = sandboxService.ensureDataset(datasetName, "table-export",
                    String.join("|", columns), String.valueOf(userId));
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("dataset_id", dataset.getId());
            node.put("columns", columns.size());
            node.put("message", "暂存表已创建，请分批调用 appendTableRows（每次 ≤ " + APPEND_ROWS_LIMIT
                    + " 行）追加数据，全部追加完后调用 finishTableExport 生成 Excel 附件");
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            log.warn("beginTableExport failed: file={}, error={}", fileName, e.getMessage());
            return errorJson("暂存表创建失败：" + e.getMessage());
        }
    }

    @Tool(description = "分片导出第二步：向暂存表追加一批数据行（≤ 200 行/次，超出请分批调用）。"
            + "rowsJson 为 JSON 数组的数组，每行与 beginTableExport 声明的列顺序一一对应，"
            + "如 [[\"歌名A\",123],[\"歌名B\",456]]。")
    public String appendTableRows(
            @ToolParam(description = "beginTableExport 返回的 dataset_id") Long datasetId,
            @ToolParam(description = "数据行 JSON 数组的数组，每行与列顺序对齐") String rowsJson) {
        try {
            SandboxDataset dataset = sandboxService.findDatasetById(datasetId);
            if (dataset == null) {
                return errorJson("暂存表不存在，请先调用 beginTableExport");
            }
            List<List<String>> rows = parseRows(rowsJson);
            if (rows.isEmpty()) {
                return errorJson("rowsJson 未解析出有效数据行");
            }
            if (rows.size() > APPEND_ROWS_LIMIT) {
                return errorJson("单次最多追加 " + APPEND_ROWS_LIMIT + " 行，当前 " + rows.size()
                        + " 行，请分批调用");
            }
            List<String> contentJsonList = new ArrayList<>(rows.size());
            for (List<String> row : rows) {
                contentJsonList.add(OBJECT_MAPPER.writeValueAsString(row));
            }
            sandboxService.appendRecordsBatch(datasetId, contentJsonList);
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("dataset_id", datasetId);
            node.put("appended", rows.size());
            node.put("message", "已追加 " + rows.size() + " 行，还有数据继续调用本工具，追加完调用 finishTableExport");
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            log.warn("appendTableRows failed: datasetId={}, error={}", datasetId, e.getMessage());
            return errorJson("追加数据失败：" + e.getMessage());
        }
    }

    @Tool(description = "分片导出第三步：把暂存表全量渲染为 Excel(.xlsx) 附件并返回下载信息。"
            + "全部数据追加完毕后调用。生成成功后暂存数据自动清理。")
    public String finishTableExport(
            @ToolParam(description = "beginTableExport 返回的 dataset_id") Long datasetId) {
        try {
            SandboxDataset dataset = sandboxService.findDatasetById(datasetId);
            if (dataset == null) {
                return errorJson("暂存表不存在或已清理");
            }
            List<SandboxRecord> records = sandboxService.listRecords(datasetId);
            if (records.isEmpty()) {
                sandboxService.deleteDataset(datasetId);
                return errorJson("暂存表无数据行，未生成附件");
            }
            if (records.size() > MAX_TOTAL_ROWS) {
                return errorJson("累计 " + records.size() + " 行超出导出上限 " + MAX_TOTAL_ROWS
                        + " 行，请收窄数据范围");
            }
            List<String> columns = resolveColumns(dataset.getRemark());
            List<List<String>> excelRows = new ArrayList<>(records.size());
            for (SandboxRecord record : records) {
                excelRows.add(toExcelRow(record.getContentJson(), columns));
            }

            String fileName = trimFileName(dataset.getName());
            byte[] bytes = renderService.renderXlsx(List.of(new ExcelSheetData("数据", columns, excelRows)));
            ChatAttachment attachment = saveAttachment(fileName, bytes);
            // 导出完成即清理暂存数据，不留垃圾数据集
            sandboxService.deleteDataset(datasetId);
            return buildResultJson(attachment, excelRows.size());
        } catch (IllegalArgumentException e) {
            log.warn("finishTableExport rejected: datasetId={}, error={}", datasetId, e.getMessage());
            return errorJson(e.getMessage());
        } catch (Exception e) {
            log.error("finishTableExport failed: datasetId={}", datasetId, e);
            return errorJson("Excel 生成失败，请稍后重试");
        }
    }

    // ==================== 解析与渲染 ====================

    /** 解析列名声明：JSON 数组，去空、限长、上限 50 列 */
    private List<String> parseColumns(String columnsJson) {
        if (columnsJson == null || columnsJson.isBlank()) {
            throw new IllegalArgumentException("columns 不能为空");
        }
        JsonNode node;
        try {
            node = OBJECT_MAPPER.readTree(columnsJson);
        } catch (IOException e) {
            throw new IllegalArgumentException("columns 必须是合法 JSON 数组字符串");
        }
        if (!node.isArray() || node.isEmpty()) {
            throw new IllegalArgumentException("columns 必须是非空 JSON 数组");
        }
        List<String> columns = new ArrayList<>();
        for (JsonNode item : node) {
            String name = item.asText("").trim();
            if (!name.isEmpty()) {
                columns.add(name.length() > MAX_COLUMN_LENGTH ? name.substring(0, MAX_COLUMN_LENGTH) : name);
            }
            if (columns.size() >= MAX_COLUMNS) {
                break;
            }
        }
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("columns 未解析出有效列名");
        }
        return columns;
    }

    /** 解析数据行：JSON 数组的数组，每行元素按文本取值（非标量转 JSON 文本） */
    private List<List<String>> parseRows(String rowsJson) {
        if (rowsJson == null || rowsJson.isBlank()) {
            return List.of();
        }
        JsonNode node;
        try {
            node = OBJECT_MAPPER.readTree(rowsJson);
        } catch (IOException e) {
            throw new IllegalArgumentException("rows 必须是合法 JSON 数组的数组字符串");
        }
        List<List<String>> rows = new ArrayList<>();
        if (!node.isArray()) {
            return rows;
        }
        for (JsonNode row : node) {
            List<String> cells = new ArrayList<>();
            if (row.isArray()) {
                row.forEach(cell -> cells.add(cellText(cell)));
            } else {
                cells.add(cellText(row));
            }
            rows.add(cells);
        }
        return rows;
    }

    /** 列名来源：remark 存的是竖线连接的列名串（begin 时写入） */
    private List<String> resolveColumns(String remark) {
        List<String> columns = new ArrayList<>();
        if (remark != null && !remark.isBlank()) {
            for (String part : remark.split("\\|")) {
                if (!part.isBlank()) {
                    columns.add(part);
                }
            }
        }
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("暂存表缺少列定义，请重新 beginTableExport");
        }
        return columns;
    }

    /** 行 JSON → Excel 行：按列下标取值，缺列补空串，多列截齐 */
    private List<String> toExcelRow(String contentJson, List<String> columns) {
        List<String> cells = new ArrayList<>(columns.size());
        try {
            JsonNode node = OBJECT_MAPPER.readTree(contentJson);
            for (int i = 0; i < columns.size(); i++) {
                cells.add(node.isArray() && i < node.size() ? cellText(node.get(i)) : "");
            }
        } catch (Exception e) {
            // 单行解析失败不阻断导出，整行按原文塞第一列
            cells.clear();
            cells.add(contentJson);
            for (int i = 1; i < columns.size(); i++) {
                cells.add("");
            }
        }
        return cells;
    }

    /** 单元格取值：标量按文本，缺失/Null 为空串，数组/对象转 JSON 文本 */
    private String cellText(JsonNode value) {
        if (value == null || value.isMissingNode() || value.isNull()) {
            return "";
        }
        return value.isValueNode() ? value.asText() : value.toString();
    }

    /** 数据集名 "AI导出:<sessionId>-<fileName>-<ts>" → 去掉前缀与时间戳，还原文件名 */
    private String trimFileName(String datasetName) {
        String name = datasetName == null ? "导出" : datasetName;
        int first = name.indexOf(':');
        int lastDash = name.lastIndexOf('-');
        if (first >= 0 && lastDash > first) {
            name = name.substring(first + 1, lastDash);
        }
        // 文件名里可能还带着 sessionId 前缀，仅保留最后一段短横线前内容
        return name.isBlank() ? "导出" : name;
    }

    /** 落盘入库：口径对齐 DataExportTools（FastDFS + ai_td_chat_attachment，source=ai_generated） */
    private ChatAttachment saveAttachment(String fileName, byte[] bytes) throws IOException {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            throw new IllegalArgumentException("无法识别当前用户，导出失败");
        }
        return attachmentService.saveAttachment(fileName, "xlsx", bytes,
                ChatContextHolder.getSessionId(), ChatContextHolder.getTurnId(), userId.longValue(),
                ChatAttachmentService.SOURCE_AI_GENERATED);
    }

    /**
     * 结果 JSON：attachment_id/file_name/file_type/download_url 排最前，
     * 保证被截到 200 字符的工具摘要仍含前端文档卡片所需字段。
     */
    private String buildResultJson(ChatAttachment attachment, int rowCount) {
        try {
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("attachment_id", attachment.getId());
            node.put("file_name", attachment.getFileName());
            node.put("file_type", attachment.getFileType());
            node.put("download_url", String.format(DOWNLOAD_URL_TEMPLATE, attachment.getId()));
            node.put("row_count", rowCount);
            node.put("message", "已生成 Excel 附件，暂存数据已清理");
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return errorJson("导出已完成但结果信息序列化失败，请联系管理员");
        }
    }

    /** 结构化错误 JSON（与 DataExportTools 错误格式对齐） */
    private String errorJson(String message) {
        try {
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("error_code", "table_export_failed");
            node.put("error_message", message);
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"error_code\":\"table_export_failed\",\"error_message\":\"分片导出失败\"}";
        }
    }
}
