package com.aitdc.mcp.tool;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.dto.ExcelSheetData;
import com.aitdc.model.ChatAttachment;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.document.DocumentRenderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 文档生成工具集：把 LLM 产出的中间产物（Markdown/结构化表格）渲染为
 * Word / Excel / PDF 附件，落盘入库后返回下载信息。
 *
 * <p>设计原则（对标大厂文档生成方案）：模型不直接生成二进制，
 * 只产出 Markdown/JSON 中间产物，由 {@link DocumentRenderService} 统一渲染，
 * 保证样式可控、内容可校验（长度上限防打爆内存）。</p>
 *
 * <p>注意：工具结果 JSON 必须保持精简（&lt;200 字符），
 * 因为工具调用记录只保存结果摘要（前 200 字符），前端文档卡片依赖其中的
 * attachment_id/file_name/file_type/download_url 字段渲染。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class DocumentTools {

    private static final Logger log = LoggerFactory.getLogger(DocumentTools.class);

    /** 下载接口路径前缀（前端拼接 baseURL /api 访问） */
    private static final String DOWNLOAD_URL_TEMPLATE = "/ai-tdc/chat/attachments/%d/download";

    private final DocumentRenderService renderService;
    private final ChatAttachmentService attachmentService;
    private final ObjectMapper objectMapper;

    public DocumentTools(DocumentRenderService renderService, ChatAttachmentService attachmentService) {
        this.renderService = renderService;
        this.attachmentService = attachmentService;
        this.objectMapper = new ObjectMapper();
    }

    @Tool(description = "生成 Word 文档(.docx)并作为附件提供下载。"
            + "当用户需要把报告/调研结果/汇总内容导出为 Word 文件时使用。"
            + "参数：file_name（文件名，不含扩展名，如'许嵩潮汕演唱会调研报告'）、"
            + "content（正文 Markdown，支持标题/段落/表格/列表/代码块/引用，内容需完整自包含）。"
            + "如需导出多个 Word 文件，可多次调用本工具，每次生成一个独立附件。")
    public String generateWordDocument(
            @ToolParam(description = "文件名，不含扩展名") String fileName,
            @ToolParam(description = "正文内容，Markdown 格式，需完整自包含") String content) {
        try {
            byte[] bytes = renderService.renderDocx(fileName, content);
            ChatAttachment attachment = saveAttachment(fileName, "docx", bytes);
            return buildResultJson(attachment);
        } catch (IOException | IllegalArgumentException e) {
            return buildErrorJson(e.getMessage());
        } catch (Exception e) {
            // FastDFS 上传等运行时异常：兜底转为友好错误，不中断对话
            log.error("Generate word document failed: {}", e.getMessage(), e);
            return buildErrorJson("文件存储服务异常，请稍后重试");
        }
    }

    @Tool(description = "生成 Excel 表格(.xlsx)并作为附件提供下载，支持多 Sheet。"
            + "当用户需要把结构化数据（如收益测算、播放量统计、榜单数据）导出为 Excel 时使用。"
            + "参数：fileName（文件名，不含扩展名）、sheets（Sheet 数组 JSON，每个元素含 sheet_name（可空）/headers（必填）/rows，"
            + "如 '[{\"sheet_name\":\"播放量\",\"headers\":[\"歌曲\",\"播放量\"],\"rows\":[[\"晴天\",\"1亿\"]]},"
            + "{\"sheet_name\":\"收益\",\"headers\":[\"项目\",\"金额\"],\"rows\":[[\"票房\",\"500万\"]]}]'）。"
            + "需要按主题拆分多个工作表（如分平台、分月份、汇总+明细）时，全部放进 sheets 数组一次生成。"
            + "如需导出多个 Excel 文件，可多次调用本工具，每次生成一个独立附件。")
    public String generateExcelDocument(
            @ToolParam(description = "文件名，不含扩展名") String fileName,
            @ToolParam(description = "Sheet 数组 JSON，每个元素含 sheet_name（可空）、headers（必填字符串数组）、rows（二维字符串数组），"
                    + "如 [{\"sheet_name\":\"播放量\",\"headers\":[\"歌曲\"],\"rows\":[[\"晴天\"]]}]") String sheets) {
        try {
            List<ExcelSheetData> sheetList = parseSheets(sheets);
            byte[] bytes = renderService.renderXlsx(sheetList);
            ChatAttachment attachment = saveAttachment(fileName, "xlsx", bytes);
            return buildResultJson(attachment);
        } catch (IOException | IllegalArgumentException e) {
            return buildErrorJson(e.getMessage());
        }
    }

    @Tool(description = "生成 PDF 文档(.pdf)并作为附件提供下载。"
            + "当用户需要把报告导出为排版固定、适合打印或正式分发的 PDF 文件时使用。"
            + "参数：fileName（文件名，不含扩展名）、"
            + "content（正文 Markdown，支持标题/段落/表格/列表/代码块/引用，内容需完整自包含）。"
            + "如需导出多个 PDF 文件，可多次调用本工具，每次生成一个独立附件。")
    public String generatePdfDocument(
            @ToolParam(description = "文件名，不含扩展名") String fileName,
            @ToolParam(description = "正文内容，Markdown 格式，需完整自包含") String content) {
        try {
            byte[] bytes = renderService.renderPdf(fileName, content);
            ChatAttachment attachment = saveAttachment(fileName, "pdf", bytes);
            return buildResultJson(attachment);
        } catch (IOException | IllegalArgumentException e) {
            return buildErrorJson(e.getMessage());
        } catch (Exception e) {
            // FastDFS 上传等运行时异常：兜底转为友好错误，不中断对话
            log.error("Generate pdf document failed: {}", e.getMessage(), e);
            return buildErrorJson("文件存储服务异常，请稍后重试");
        }
    }

    // ==================== 内部方法 ====================

    /** 落盘入库：从 ThreadLocal 取当前用户/会话上下文关联附件 */
    private ChatAttachment saveAttachment(String fileName, String fileType, byte[] bytes) throws IOException {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            throw new IllegalArgumentException("无法识别当前用户，文档生成失败");
        }
        return attachmentService.saveAttachment(
                fileName, fileType, bytes,
                ChatContextHolder.getSessionId(), ChatContextHolder.getTurnId(),
                userId.longValue(), ChatAttachmentService.SOURCE_AI_GENERATED);
    }

    /**
     * 构造工具结果 JSON（精简字段，控制在 200 字符内，
     * 前端文档卡片从 tool_calls 记录中解析这些字段）。
     */
    private String buildResultJson(ChatAttachment attachment) {
        try {
            var node = objectMapper.createObjectNode();
            node.put("attachment_id", attachment.getId());
            node.put("file_name", attachment.getFileName());
            node.put("file_type", attachment.getFileType());
            node.put("download_url", String.format(DOWNLOAD_URL_TEMPLATE, attachment.getId()));
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.error("Build attachment result json failed: {}", e.getMessage());
            return buildErrorJson("文档已生成但返回信息序列化失败，请联系管理员");
        }
    }

    /** 结构化错误 JSON（与 ToolCallbackEventWrapper 错误格式对齐） */
    private String buildErrorJson(String message) {
        try {
            var node = objectMapper.createObjectNode();
            node.put("error_code", "document_generate_failed");
            node.put("error_message", message != null ? message : "文档生成失败");
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"error_code\":\"document_generate_failed\",\"error_message\":\"文档生成失败\"}";
        }
    }

    /**
     * 解析 sheets JSON 为 Sheet 数据列表。
     *
     * <p>入参形如：[{"sheet_name":"播放量","headers":["歌曲"],"rows":[["晴天"]]}]，
     * sheet_name 可空（渲染层按"数据"兜底），headers 必填，rows 可空。</p>
     */
    private List<ExcelSheetData> parseSheets(String json) throws IOException {
        JsonNode root = objectMapper.readTree(json);
        if (!root.isArray() || root.isEmpty()) {
            throw new IllegalArgumentException("sheets 必须是非空 JSON 数组");
        }
        List<ExcelSheetData> sheets = new ArrayList<>(root.size());
        for (JsonNode item : root) {
            if (!item.isObject()) {
                throw new IllegalArgumentException("sheets 每个元素必须是对象（含 sheet_name/headers/rows）");
            }

            // sheet_name 可空，空值交给渲染层兜底
            JsonNode nameNode = item.get("sheet_name");
            String sheetName = nameNode == null || nameNode.isNull() ? null : nameNode.asText();

            // headers 必填且为非空字符串数组
            JsonNode headersNode = item.get("headers");
            if (headersNode == null || !headersNode.isArray() || headersNode.isEmpty()) {
                throw new IllegalArgumentException("每个 Sheet 的 headers 必须是非空字符串数组");
            }
            List<String> headers = new ArrayList<>(headersNode.size());
            for (JsonNode header : headersNode) {
                headers.add(header.asText());
            }

            // rows 可空，为二维字符串数组
            List<List<String>> rows = new ArrayList<>();
            JsonNode rowsNode = item.get("rows");
            if (rowsNode != null && !rowsNode.isNull()) {
                if (!rowsNode.isArray()) {
                    throw new IllegalArgumentException("rows 必须是二维字符串数组");
                }
                for (JsonNode rowNode : rowsNode) {
                    List<String> row = new ArrayList<>(rowNode.size());
                    for (JsonNode cell : rowNode) {
                        row.add(cell.asText());
                    }
                    rows.add(row);
                }
            }
            sheets.add(new ExcelSheetData(sheetName, headers, rows));
        }
        return sheets;
    }
}
