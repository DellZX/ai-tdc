package com.aitdc.service.chat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.aitdc.dto.EmbeddedImage;
import com.aitdc.model.ChatAttachment;
import com.aitdc.model.Kb;
import com.aitdc.model.SandboxDataset;
import com.aitdc.rag.DocxTextExtractor;
import com.aitdc.rag.ImageUnderstandingService;
import com.aitdc.rag.PdfTextExtractor;
import com.aitdc.rag.RagService;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.document.FastdfsStorageService;
import com.aitdc.service.sandbox.SandboxService;

/**
 * 附件上下文服务：把用户上传的附件内容转成文本，追加到用户消息后送模型。
 *
 * <p>按文件类型分流（大厂 agent 通用做法——内容进上下文，文件不进上下文）：
 * <ul>
 *   <li>图片 → 视觉模型转写为文字（qwen3-vl-plus，主模型不做 vision 直传）</li>
 *   <li>纯文本/代码/CSV → 直接读入（超上限走大文件通道）</li>
 *   <li>PDF/DOCX → 抽取文本（超上限走大文件通道）</li>
 *   <li>Excel → 落数据沙箱表，模型用参数化工具查询（见 SandboxTools）</li>
 * </ul></p>
 *
 * <p>越权防护：附件按 user_id 归属校验（SQL 内过滤），读不到的 id 静默跳过。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@Service
public class AttachmentContextService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentContextService.class);

    /** 单附件内联注入的文本上限（字符）：超过走大文件通道（沙箱落表/私有知识库） */
    private static final int INLINE_TEXT_LIMIT = 20000;

    /** 大文档解析入库存放的知识库名（懒建，scope=private 按用户隔离），检索工具 KbSearchTools 同名引用 */
    public static final String ATTACHMENT_KB_NAME = "对话文件解析库";
    /** 附件解析库图标（知识库列表展示用） */
    private static final String ATTACHMENT_KB_ICON = "📎";

    /** 行 JSON 序列化器（静态复用，只读线程安全） */
    private static final ObjectMapper ROW_MAPPER = new ObjectMapper();

    /** 图片扩展名 → 走视觉模型转写 */
    private static final Set<String> IMAGE_EXTS = Set.of("png", "jpg", "jpeg", "webp", "gif");

    /** 可直接按 UTF-8 读取的纯文本扩展名（含代码与结构化文本） */
    private static final Set<String> PLAIN_TEXT_EXTS = Set.of(
            "txt", "md", "csv", "json",
            "java", "py", "sql", "ts", "tsx", "js", "html", "css", "xml", "yml", "yaml");

    private final ChatAttachmentService attachmentService;
    private final FastdfsStorageService fastdfsStorageService;
    private final SandboxService sandboxService;
    private final RagService ragService;
    /** 图片转写服务为条件装配（ai.tdc.rag.image-understanding.enabled），用 Provider 容错缺省 */
    private final ObjectProvider<ImageUnderstandingService> imageUnderstandingProvider;

    public AttachmentContextService(ChatAttachmentService attachmentService,
                                    FastdfsStorageService fastdfsStorageService,
                                    SandboxService sandboxService,
                                    RagService ragService,
                                    ObjectProvider<ImageUnderstandingService> imageUnderstandingProvider) {
        this.attachmentService = attachmentService;
        this.fastdfsStorageService = fastdfsStorageService;
        this.sandboxService = sandboxService;
        this.ragService = ragService;
        this.imageUnderstandingProvider = imageUnderstandingProvider;
    }

    /**
     * 构建附件上下文文本（追加到用户消息后送模型，不落历史库）。
     *
     * @param attachmentIds 前端回传的附件 id 列表
     * @param userId        当前用户 id（归属校验）
     * @return 上下文文本；无有效附件返回 null
     */
    public String buildAttachmentContext(List<Long> attachmentIds, Long userId) {
        if (attachmentIds == null || attachmentIds.isEmpty() || userId == null) {
            return null;
        }
        List<ChatAttachment> attachments = attachmentService.getAttachmentsForUser(attachmentIds, userId);
        if (attachments.isEmpty()) {
            log.warn("附件上下文构建为空: requested={}, userId={}", attachmentIds, userId);
            return null;
        }

        StringBuilder context = new StringBuilder(1024)
                .append("【用户上传附件】共 ").append(attachments.size()).append(" 个，内容如下：");
        for (ChatAttachment attachment : attachments) {
            context.append("\n\n---\n附件：").append(attachment.getFileName()).append('\n');
            context.append(resolveAttachmentContent(attachment));
        }
        return context.toString();
    }

    /**
     * 按文件类型分流解析单个附件；单附件失败不阻断其他附件，返回失败说明。
     */
    private String resolveAttachmentContent(ChatAttachment attachment) {
        String ext = attachment.getFileType() == null ? "" : attachment.getFileType().toLowerCase(Locale.ROOT);
        try {
            if (IMAGE_EXTS.contains(ext)) {
                return transcribeImage(attachment, ext);
            }
            if ("pdf".equals(ext)) {
                return extractPdf(attachment);
            }
            if ("docx".equals(ext)) {
                return extractDocx(attachment);
            }
            if ("xlsx".equals(ext) || "xls".equals(ext)) {
                return loadExcelToSandbox(attachment);
            }
            if (PLAIN_TEXT_EXTS.contains(ext)) {
                return readPlainText(attachment);
            }
            // else: 老版 doc 等不支持解析的格式，给出明确说明而非静默忽略
            return "（暂不支持读取 ." + ext + " 格式内容，请转换为 PDF/DOCX 后重试）";
        } catch (Exception e) {
            log.warn("附件内容注入失败: id={}, name={}, error={}",
                    attachment.getId(), attachment.getFileName(), e.getMessage());
            return "（附件内容读取失败：" + e.getMessage() + "）";
        }
    }

    /** 图片转写：下载字节送视觉模型，转写失败由服务内返回失败占位文本 */
    private String transcribeImage(ChatAttachment attachment, String ext) throws IOException {
        ImageUnderstandingService service = imageUnderstandingProvider.getIfAvailable();
        if (service == null) {
            return "（图片解析服务未启用，无法读取图片内容）";
        }
        byte[] bytes = fastdfsStorageService.download(attachment.getFilePath());
        String mimeType = "jpg".equals(ext) || "jpeg".equals(ext) ? "image/jpeg" : "image/" + ext;
        List<String> results = service.transcribeAll(List.of(new EmbeddedImage(bytes, mimeType)));
        return results.isEmpty() ? "（图片内容解析失败）" : "图片内容转写：\n" + results.get(0);
    }

    /** PDF 抽取：文本超上限走大文件通道（会话级私有知识库） */
    private String extractPdf(ChatAttachment attachment) throws IOException {
        byte[] bytes = fastdfsStorageService.download(attachment.getFilePath());
        String text = PdfTextExtractor.extract(new ByteArrayInputStream(bytes));
        if (text.isBlank()) {
            return "（PDF 无法提取文本，可能是扫描件，暂不支持识别）";
        }
        if (text.length() > INLINE_TEXT_LIMIT) {
            return loadDocumentToPrivateKb(attachment, text);
        }
        return "文档内容：\n" + text;
    }

    /** DOCX 抽取：同 PDF 口径 */
    private String extractDocx(ChatAttachment attachment) throws IOException {
        byte[] bytes = fastdfsStorageService.download(attachment.getFilePath());
        String text = DocxTextExtractor.extractWithImages(new ByteArrayInputStream(bytes), null);
        if (text.isBlank()) {
            return "（DOCX 无法提取文本）";
        }
        if (text.length() > INLINE_TEXT_LIMIT) {
            return loadDocumentToPrivateKb(attachment, text);
        }
        return "文档内容：\n" + text;
    }

    /** 纯文本/代码/CSV 直读：超限时 CSV 走沙箱落表，其余文本入会话级私有 KB */
    private String readPlainText(ChatAttachment attachment) throws IOException {
        byte[] bytes = fastdfsStorageService.download(attachment.getFilePath());
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.length() > INLINE_TEXT_LIMIT) {
            String ext = attachment.getFileType() == null ? "" : attachment.getFileType().toLowerCase(Locale.ROOT);
            if ("csv".equals(ext)) {
                return loadTabularToSandbox(attachment, text);
            }
            return loadDocumentToPrivateKb(attachment, text);
        }
        return "文件内容：\n" + text;
    }

    /**
     * Excel 落沙箱：POI 解析首个 Sheet（表头 + 数据行），整表写入数据沙箱，
     * 上下文只注入数据集 ID/列名/行数/前 3 行样例，模型用 SandboxTools 参数化工具按需查询。
     */
    private String loadExcelToSandbox(ChatAttachment attachment) throws IOException {
        byte[] bytes = fastdfsStorageService.download(attachment.getFilePath());
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            if (workbook.getNumberOfSheets() == 0) {
                return "（Excel 无工作表，无法解析）";
            }
            Sheet sheet = workbook.getSheetAt(0);
            Row headerRow = sheet.getRow(0);
            if (headerRow == null) {
                return "（Excel 首行为空，暂无法解析表结构）";
            }
            DataFormatter formatter = new DataFormatter();
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();

            List<String> headers = readSheetHeaders(headerRow, formatter, evaluator);
            List<String> rowJsonList = readSheetRowJson(sheet, formatter, evaluator, headers);
            return saveTabularDataset(attachment, headers, rowJsonList, "Excel");
        }
    }

    /** 读取 Excel 表头：空单元格按「列N」兜底命名 */
    private List<String> readSheetHeaders(Row headerRow, DataFormatter formatter, FormulaEvaluator evaluator) {
        int lastCellNum = headerRow.getLastCellNum();
        List<String> headers = new ArrayList<>(Math.max(lastCellNum, 0));
        for (int c = 0; c < lastCellNum; c++) {
            String name = formatCell(headerRow.getCell(c), formatter, evaluator);
            headers.add(name.isEmpty() ? "列" + (c + 1) : name);
        }
        return headers;
    }

    /** 读取 Excel 数据行并序列化为 JSON（表头 → 单元格值），全空行跳过 */
    private List<String> readSheetRowJson(Sheet sheet, DataFormatter formatter,
                                          FormulaEvaluator evaluator, List<String> headers) {
        List<String> rowJsonList = new ArrayList<>();
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            Map<String, String> record = new LinkedHashMap<>(headers.size());
            boolean hasValue = false;
            for (int c = 0; c < headers.size(); c++) {
                String value = formatCell(row.getCell(c), formatter, evaluator);
                record.put(headers.get(c), value);
                hasValue = hasValue || !value.isEmpty();
            }
            if (hasValue) {
                rowJsonList.add(toJson(record));
            }
        }
        return rowJsonList;
    }

    /** 单元格格式化取值：按显示格式转文本（日期/数字/公式统一处理），空单元格返回空串 */
    private String formatCell(org.apache.poi.ss.usermodel.Cell cell,
                              DataFormatter formatter, FormulaEvaluator evaluator) {
        return cell == null ? "" : formatter.formatCellValue(cell, evaluator).trim();
    }

    /**
     * 超限 CSV 落沙箱：解析表头 + 数据行写入数据沙箱，上下文注入与 Excel 同口径。
     */
    private String loadTabularToSandbox(ChatAttachment attachment, String text) {
        List<List<String>> lines = parseCsv(text);
        if (lines.size() < 2) {
            return "（CSV 除表头外无数据行，无法落表）";
        }
        List<String> headers = lines.get(0);
        List<String> rowJsonList = new ArrayList<>(lines.size() - 1);
        for (int i = 1; i < lines.size(); i++) {
            List<String> cells = lines.get(i);
            Map<String, String> record = new LinkedHashMap<>(headers.size());
            boolean hasValue = false;
            for (int c = 0; c < headers.size(); c++) {
                String value = c < cells.size() ? cells.get(c).trim() : "";
                record.put(headers.get(c), value);
                hasValue = hasValue || !value.isEmpty();
            }
            if (hasValue) {
                rowJsonList.add(toJson(record));
            }
        }
        return saveTabularDataset(attachment, headers, rowJsonList, "CSV");
    }

    /**
     * 结构化数据统一落沙箱：同名旧数据集先删再建（附件重复发送防行重复累积），
     * 批量写行后返回带数据集 ID/列名/行数/样例与工具引导的上下文文案。
     */
    private String saveTabularDataset(ChatAttachment attachment, List<String> headers,
                                      List<String> rowJsonList, String kindName) {
        if (rowJsonList.isEmpty()) {
            return "（" + kindName + " 除表头外无数据行，无法落表）";
        }

        String datasetName = "附件:" + attachment.getId() + "-" + attachment.getFileName();
        SandboxDataset existing = sandboxService.findDataset(datasetName);
        if (existing != null) {
            sandboxService.deleteDataset(existing.getId());
        }
        SandboxDataset dataset = sandboxService.ensureDataset(datasetName, "file:" + attachment.getId(),
                "用户上传附件解析：" + attachment.getFileName(),
                attachment.getUserId() == null ? null : String.valueOf(attachment.getUserId()));
        sandboxService.appendRecordsBatch(dataset.getId(), rowJsonList);

        StringBuilder context = new StringBuilder(512)
                .append("该").append(kindName).append("已解析入数据沙箱：数据集 ID=").append(dataset.getId())
                .append("，共 ").append(rowJsonList.size()).append(" 行 ")
                .append(headers.size()).append(" 列（").append(String.join("、", headers)).append("）。\n")
                .append("样例前 3 行：\n");
        rowJsonList.stream().limit(3).forEach(json -> context.append(" - ").append(json).append('\n'));
        context.append("内容不整体展开，请用 describeDataset(dataset_id=").append(dataset.getId())
                .append(") 了解结构，用 filterDataset 分页取数，用 aggregateDataset 做分组聚合。");
        return context.toString();
    }

    /** 简化 CSV 解析（RFC4180 常见情形）：支持引号包裹、双引号转义，按行切分 */
    private static List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> current = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                // 双引号转义："" 输出一个字面引号，单个引号结束包裹
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',') {
                current.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n') {
                current.add(cell.toString());
                cell.setLength(0);
                rows.add(current);
                current = new ArrayList<>();
            } else if (c != '\r') {
                cell.append(c);
            }
        }
        // 末行无换行符的收尾
        if (cell.length() > 0 || !current.isEmpty()) {
            current.add(cell.toString());
            rows.add(current);
        }
        return rows;
    }

    /** 行 Map 序列化为 JSON 字符串（失败兜底 toString，不阻断落表） */
    private String toJson(Map<String, String> record) {
        try {
            return ROW_MAPPER.writeValueAsString(record);
        } catch (Exception e) {
            return record.toString();
        }
    }

    /**
     * 超限大文档入会话级私有知识库：全文分块向量化，上下文只注入入库说明，
     * 模型用 KbSearchTools.searchKbDocs 按关键词检索原文片段回答（避免把全文烧进上下文）。
     */
    private String loadDocumentToPrivateKb(ChatAttachment attachment, String text) {
        int ownerId = attachment.getUserId() == null ? 0 : attachment.getUserId().intValue();
        try {
            Long kbId = ensureAttachmentKb(ownerId);
            if (kbId == null) {
                return "（文档内容超过 " + INLINE_TEXT_LIMIT + " 字符，知识库服务暂不可用，无法解析全文）";
            }
            // 同名文件幂等：uploadTextToKb 内部先清同名旧分块再入库，同一附件重复上传不冗余
            ragService.uploadTextToKb(kbId, ownerId, text,
                    "附件:" + attachment.getId() + "-" + attachment.getFileName());
            return "（该文档共 " + text.length() + " 字符，超出内联上限，已全文解析入库「" + ATTACHMENT_KB_NAME
                    + "」。回答与该文档相关的问题前，必须先用 searchKbDocs 工具按关键词检索原文片段，"
                    + "基于检索结果作答，禁止凭记忆概括文档内容）";
        } catch (Exception e) {
            // 入库失败必须落完整堆栈:Spring 包装的 message 只有 SQL 片段,PG 真实错误在 cause 里
            log.warn("大文档入库失败: id={}, name={}",
                    attachment.getId(), attachment.getFileName(), e);
            return "（文档内容超过 " + INLINE_TEXT_LIMIT + " 字符，入库解析失败：" + e.getMessage() + "）";
        }
    }

    /**
     * 懒建用户的附件解析库：已存在（按名称+私有 scope+归属过滤）直接复用，否则创建。
     * 创建/查询失败返回 null，由调用方降级为提示文本。
     */
    private Long ensureAttachmentKb(int ownerId) {
        List<Kb> kbs = ragService.listAvailableKbs(ownerId);
        for (Kb kb : kbs) {
            if (ATTACHMENT_KB_NAME.equals(kb.getName())
                    && "private".equals(kb.getScope())
                    && kb.getOwnerId() != null && kb.getOwnerId() == ownerId) {
                return kb.getId();
            }
        }
        Kb created = ragService.createKb(ATTACHMENT_KB_NAME,
                "对话中上传的超限大文档自动解析入库（系统创建）",
                "private", null, ownerId, ATTACHMENT_KB_ICON);
        return created == null ? null : created.getId();
    }
}
