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
            + "content（正文 Markdown，支持标题/段落/表格/列表/代码块/引用，内容需完整自包含）")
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

    @Tool(description = "生成 Excel 表格(.xlsx)并作为附件提供下载。"
            + "当用户需要把结构化数据（如收益测算、播放量统计、榜单数据）导出为 Excel 时使用。"
            + "参数：fileName（文件名，不含扩展名）、headers（表头，JSON 字符串数组，如"
            + " '[\\\"项目\\\",\\\"金额\\\"]'）、rows（数据行，JSON 二维字符串数组，如"
            + " '[[\\\"票房收入\\\",\\\"500万\\\"]]')")
    public String generateExcelDocument(
            @ToolParam(description = "文件名，不含扩展名") String fileName,
            @ToolParam(description = "表头，JSON 字符串数组，如 [\"项目\",\"金额\"]") String headers,
            @ToolParam(description = "数据行，JSON 二维字符串数组，如 [[\"票房收入\",\"500万\"]]") String rows) {
        try {
            List<String> headerList = parseStringArray(headers);
            List<List<String>> rowList = parseRows(rows);
            byte[] bytes = renderService.renderXlsx(fileName, headerList, rowList);
            ChatAttachment attachment = saveAttachment(fileName, "xlsx", bytes);
            return buildResultJson(attachment);
        } catch (IOException | IllegalArgumentException e) {
            return buildErrorJson(e.getMessage());
        }
    }

    @Tool(description = "生成 PDF 文档(.pdf)并作为附件提供下载。"
            + "当用户需要把报告导出为排版固定、适合打印或正式分发的 PDF 文件时使用。"
            + "参数：fileName（文件名，不含扩展名）、"
            + "content（正文 Markdown，支持标题/段落/表格/列表/代码块/引用，内容需完整自包含）")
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
                userId.longValue());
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

    /** 解析 JSON 字符串数组（表头） */
    private List<String> parseStringArray(String json) throws IOException {
        JsonNode node = objectMapper.readTree(json);
        if (!node.isArray() || node.isEmpty()) {
            throw new IllegalArgumentException("表头必须是 JSON 字符串数组且不能为空");
        }
        List<String> list = new ArrayList<>(node.size());
        for (JsonNode item : node) {
            list.add(item.asText());
        }
        return list;
    }

    /** 解析 JSON 二维字符串数组（数据行） */
    private List<List<String>> parseRows(String json) throws IOException {
        JsonNode node = objectMapper.readTree(json);
        if (!node.isArray()) {
            throw new IllegalArgumentException("数据行必须是 JSON 二维字符串数组");
        }
        List<List<String>> rows = new ArrayList<>(node.size());
        for (JsonNode rowNode : node) {
            List<String> row = new ArrayList<>(rowNode.size());
            for (JsonNode cell : rowNode) {
                row.add(cell.asText());
            }
            rows.add(row);
        }
        return rows;
    }
}
