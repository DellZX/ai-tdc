package com.aitdc.service.document;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.springframework.stereotype.Service;

import com.aitdc.config.DocumentProperties;
import com.aitdc.dto.ExcelSheetData;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.vladsch.flexmark.ast.BlockQuote;
import com.vladsch.flexmark.ast.BulletList;
import com.vladsch.flexmark.ast.FencedCodeBlock;
import com.vladsch.flexmark.ast.Heading;
import com.vladsch.flexmark.ast.OrderedList;
import com.vladsch.flexmark.ast.OrderedListItem;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.ext.tables.TableBlock;
import com.vladsch.flexmark.ext.tables.TableBody;
import com.vladsch.flexmark.ext.tables.TableCell;
import com.vladsch.flexmark.ext.tables.TableHead;
import com.vladsch.flexmark.ext.tables.TableRow;
import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.data.MutableDataSet;

/**
 * 文档渲染服务：把 LLM 产出的中间产物（Markdown / 结构化表格数据）
 * 渲染为 Word、Excel、PDF 文件。
 *
 * <p>核心原则（对标大厂文档生成方案）：LLM 不直接生成二进制文件，
 * 只产出 Markdown/JSON 中间产物，由本服务统一渲染落盘，保证样式可控。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class DocumentRenderService {

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final DocumentProperties properties;

    /** flexmark 解析器（GFM 表格扩展），线程安全可复用 */
    private final Parser markdownParser;

    /** flexmark HTML 渲染器（PDF 管线复用同一解析结果），线程安全可复用 */
    private final HtmlRenderer htmlRenderer;

    public DocumentRenderService(DocumentProperties properties) {
        this.properties = properties;
        MutableDataSet options = new MutableDataSet();
        options.set(Parser.EXTENSIONS, List.of(TablesExtension.create()));
        this.markdownParser = Parser.builder(options).build();
        this.htmlRenderer = HtmlRenderer.builder(options).build();
    }

    // ==================== 入口：内容校验 ====================

    /**
     * 校验 Markdown 内容长度，超限抛出友好异常（防模型输出打爆内存）。
     */
    public void validateContent(String content) {
        int max = properties.getMaxContentChars();
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("文档内容不能为空");
        }
        if (content.length() > max) {
            throw new IllegalArgumentException("文档内容超过上限（" + max + " 字符），请精简后重试");
        }
    }

    // ==================== Word（Markdown -> DOCX） ====================

    /**
     * 把 Markdown 渲染为 Word 文档。
     *
     * @param title    文档标题（首页大标题）
     * @param markdown 正文 Markdown（支持标题/段落/GFM 表格/列表/代码块/引用）
     * @return docx 文件字节
     */
    public byte[] renderDocx(String title, String markdown) throws IOException {
        validateContent(markdown);
        Node document = markdownParser.parse(markdown);

        try (XWPFDocument doc = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            appendCoverTitle(doc, title);

            // 遍历顶层块节点，按类型分发渲染
            for (Node node : document.getChildren()) {
                if (node instanceof Heading heading) {
                    appendHeading(doc, heading);
                } else if (node instanceof TableBlock table) {
                    appendTable(doc, table);
                } else if (node instanceof BulletList || node instanceof OrderedList) {
                    appendList(doc, node, 0);
                } else if (node instanceof FencedCodeBlock code) {
                    appendCodeBlock(doc, code.getContentChars().toString());
                } else if (node instanceof BlockQuote quote) {
                    appendQuote(doc, quote);
                } else {
                    appendParagraph(doc, node);
                }
            }
            doc.write(out);
            return out.toByteArray();
        }
    }

    /** 封面标题：大号加粗居中 + 生成时间灰色小字 */
    private void appendCoverTitle(XWPFDocument doc, String title) {
        XWPFParagraph titlePara = doc.createParagraph();
        titlePara.setAlignment(ParagraphAlignment.CENTER);
        titlePara.setSpacingAfter(200);
        XWPFRun titleRun = titlePara.createRun();
        titleRun.setText(title);
        titleRun.setBold(true);
        titleRun.setFontSize(20);

        XWPFParagraph metaPara = doc.createParagraph();
        metaPara.setAlignment(ParagraphAlignment.CENTER);
        metaPara.setSpacingAfter(400);
        XWPFRun metaRun = metaPara.createRun();
        metaRun.setText("生成时间：" + LocalDateTime.now().format(DATE_FORMATTER));
        metaRun.setFontSize(9);
        metaRun.setColor("888888");
    }

    /** 标题：按级别映射字号（H1=16 / H2=14 / H3=12，其余 11） */
    private void appendHeading(XWPFDocument doc, Heading heading) {
        XWPFParagraph para = doc.createParagraph();
        para.setSpacingBefore(200);
        para.setSpacingAfter(100);
        XWPFRun run = para.createRun();
        run.setText(heading.getText().toString());
        run.setBold(true);
        run.setFontSize(switch (heading.getLevel()) {
            case 1 -> 16;
            case 2 -> 14;
            case 3 -> 12;
            default -> 11;
        });
    }

    /** 普通段落：行内节点递归渲染（加粗/斜体/行内代码），空段落跳过 */
    private void appendParagraph(XWPFDocument doc, Node block) {
        String text = block.getChildChars().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        XWPFParagraph para = doc.createParagraph();
        para.setSpacingAfter(80);
        appendInlineRuns(para, block, false, false);
    }

    /** 引用块：灰色 + 左缩进 */
    private void appendQuote(XWPFDocument doc, BlockQuote quote) {
        for (Node child : quote.getChildren()) {
            String text = child.getChildChars().toString().trim();
            if (text.isEmpty()) {
                continue;
            }
            XWPFParagraph para = doc.createParagraph();
            para.setIndentationLeft(480);
            para.setSpacingAfter(80);
            appendInlineRuns(para, child, false, true);
        }
    }

    /** 列表：BulletList/OrderedList 递归渲染，"• "/"N. " 文本前缀 + 层级缩进 */
    private void appendList(XWPFDocument doc, Node listNode, int level) {
        int orderedIndex = 1;
        for (Node item : listNode.getChildren()) {
            // ListItem 的第一个子节点才是内容段落，其余子列表递归降级
            for (Node itemChild : item.getChildren()) {
                if (itemChild instanceof BulletList || itemChild instanceof OrderedList) {
                    appendList(doc, itemChild, level + 1);
                } else {
                    String text = itemChild.getChildChars().toString().trim();
                    if (text.isEmpty()) {
                        continue;
                    }
                    String prefix = item instanceof OrderedListItem
                            ? (orderedIndex + ". ")
                            : "• ";
                    XWPFParagraph para = doc.createParagraph();
                    para.setIndentationLeft(360 + level * 360);
                    para.setSpacingAfter(40);
                    XWPFRun run = para.createRun();
                    run.setText(prefix);
                    appendInlineRuns(para, itemChild, false, false);
                }
            }
            if (item instanceof OrderedListItem) {
                orderedIndex++;
            }
        }
    }

    /** 代码块：等宽字体 + 浅灰底色段落 */
    private void appendCodeBlock(XWPFDocument doc, String code) {
        for (String line : code.split("\n", -1)) {
            XWPFParagraph para = doc.createParagraph();
            para.setSpacingAfter(0);
            para.setIndentationLeft(240);
            XWPFRun run = para.createRun();
            run.setText(line);
            run.setFontFamily("Consolas");
            run.setFontSize(9);
            run.setColor("333333");
        }
        // 代码块尾部补一个空段与后文隔开
        doc.createParagraph().setSpacingAfter(80);
    }

    /** GFM 表格：首行表头加粗灰底，其余行正常填充 */
    private void appendTable(XWPFDocument doc, TableBlock table) {
        // 先收集全部行（表头 + 表体），表格行数以内容为准
        List<TableRow> rows = new java.util.ArrayList<>();
        for (Node section : table.getChildren()) {
            if (section instanceof TableHead || section instanceof TableBody) {
                for (Node row : section.getChildren()) {
                    if (row instanceof TableRow tableRow) {
                        rows.add(tableRow);
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        int colCount = cellsOf(rows.get(0)).size();
        XWPFTable xwpfTable = doc.createTable(rows.size(), Math.max(colCount, 1));
        xwpfTable.setWidth("100%");

        for (int r = 0; r < rows.size(); r++) {
            XWPFTableRow xwpfRow = xwpfTable.getRow(r);
            List<TableCell> cells = cellsOf(rows.get(r));
            for (int c = 0; c < xwpfRow.getTableCells().size(); c++) {
                XWPFTableCell cell = xwpfRow.getCell(c);
                String text = c < cells.size()
                        ? cells.get(c).getText().toString()
                        : "";
                // 单元格默认自带一个空段落，直接在其上写入文本
                XWPFParagraph para = cell.getParagraphs().get(0);
                XWPFRun run = para.createRun();
                run.setText(text);
                run.setFontSize(10);
                if (r == 0) {
                    run.setBold(true);
                    cell.setColor("F2F2F2");
                }
            }
        }
        // 表格尾部补一个空段与后文隔开
        doc.createParagraph().setSpacingAfter(80);
    }

    /** 提取表格行的全部单元格（flexmark 0.64.8 的 TableRow 无 getCells()，遍历子节点获取） */
    private List<TableCell> cellsOf(TableRow row) {
        List<TableCell> cells = new java.util.ArrayList<>();
        for (Node child : row.getChildren()) {
            if (child instanceof TableCell cell) {
                cells.add(cell);
            }
        }
        return cells;
    }

    /**
     * 递归渲染行内节点为 Word Run：加粗/斜体/行内代码生效，其余文本原样输出。
     *
     * @param para  目标段落
     * @param node  行内节点（Text/StrongEmphasis/Emphasis/Code 等）
     * @param bold  父级是否已加粗（StrongEmphasis 传递）
     * @param italic 為引用块整体斜体
     */
    private void appendInlineRuns(XWPFParagraph para, Node node, boolean bold, boolean italic) {
        for (Node child : node.getChildren()) {
            if (child instanceof com.vladsch.flexmark.ast.StrongEmphasis) {
                appendInlineRuns(para, child, true, italic);
            } else if (child instanceof com.vladsch.flexmark.ast.Emphasis) {
                appendInlineRuns(para, child, bold, true);
            } else if (child instanceof com.vladsch.flexmark.ast.Code code) {
                XWPFRun run = para.createRun();
                run.setText(code.getText().toString());
                run.setFontFamily("Consolas");
                run.setFontSize(10);
                run.setColor("C7254E");
            } else if (child instanceof com.vladsch.flexmark.ast.SoftLineBreak
                    || child instanceof com.vladsch.flexmark.ast.HardLineBreak) {
                // 软换行渲染为空格（Word 段落内不强制换行，保持排版自然）
                para.createRun().setText(" ");
            } else if (child.getChars().length() > 0 && !child.hasChildren()) {
                // 注意用 getChars() 而非 getChildChars()：后者是"子节点 chars 拼接"，
                // 叶子 Text 节点恒为空，会导致普通段落文本全部丢失
                XWPFRun run = para.createRun();
                run.setText(child.getChars().toString());
                run.setBold(bold);
                run.setItalic(italic);
            } else {
                appendInlineRuns(para, child, bold, italic);
            }
        }
    }

    // ==================== Excel（结构化表格数据 -> XLSX） ====================

    /**
     * 把多个 Sheet 的表头 + 行数据渲染为 Excel 工作簿（多 Sheet）。
     *
     * <p>Sheet 名重复时自动追加序号去重（Excel 禁止重名 Sheet）；同时按
     * max-content-chars 对全部单元格字符总量做防护，防止模型产出超大数据打爆内存。</p>
     *
     * @param sheets 各 Sheet 数据（每项表头不能为空）
     * @return xlsx 文件字节
     */
    public byte[] renderXlsx(List<ExcelSheetData> sheets) throws IOException {
        if (sheets == null || sheets.isEmpty()) {
            throw new IllegalArgumentException("至少需要一个 Sheet");
        }
        for (ExcelSheetData sheet : sheets) {
            if (sheet.getHeaders() == null || sheet.getHeaders().isEmpty()) {
                throw new IllegalArgumentException("每个 Sheet 的表头不能为空");
            }
        }
        validateTotalChars(sheets);

        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            // 表头样式全工作簿共享：加粗 + 灰底
            XSSFFont headerFont = workbook.createFont();
            headerFont.setBold(true);
            XSSFCellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(
                    org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex());
            headerStyle.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);

            // Sheet 名去重（Excel 禁止重名），重名时追加序号
            Map<String, Integer> usedNames = new LinkedHashMap<>();
            for (ExcelSheetData sheetData : sheets) {
                String name = dedupeSheetName(sanitizeSheetName(sheetData.getSheetName()), usedNames);
                XSSFSheet sheet = workbook.createSheet(name);
                writeSheet(sheet, sheetData, headerStyle);
            }

            workbook.write(out);
            return out.toByteArray();
        }
    }

    /** 写单个 Sheet：表头 + 数据行 + 自动列宽 + 冻结首行 */
    private void writeSheet(XSSFSheet sheet, ExcelSheetData sheetData, XSSFCellStyle headerStyle) {
        List<String> headers = sheetData.getHeaders();
        List<List<String>> rows = sheetData.getRows() == null ? List.of() : sheetData.getRows();

        // 写表头
        org.apache.poi.ss.usermodel.Row headerRow = sheet.createRow(0);
        for (int c = 0; c < headers.size(); c++) {
            org.apache.poi.ss.usermodel.Cell cell = headerRow.createCell(c);
            cell.setCellValue(headers.get(c) == null ? "" : headers.get(c));
            cell.setCellStyle(headerStyle);
        }

        // 写数据行
        for (int r = 0; r < rows.size(); r++) {
            org.apache.poi.ss.usermodel.Row row = sheet.createRow(r + 1);
            List<String> rowData = rows.get(r);
            for (int c = 0; c < headers.size(); c++) {
                String value = c < rowData.size() && rowData.get(c) != null ? rowData.get(c) : "";
                row.createCell(c).setCellValue(value);
            }
        }

        // 自动列宽（限制最大宽度避免超长文本撑爆）+ 冻结首行
        for (int c = 0; c < headers.size(); c++) {
            sheet.autoSizeColumn(c);
            if (sheet.getColumnWidth(c) > 12_000) {
                sheet.setColumnWidth(c, 12_000);
            }
        }
        sheet.createFreezePane(0, 1);
    }

    /** 全部 Sheet 的单元格字符总量防护（与 Markdown 文档共用 max-content-chars 上限） */
    private void validateTotalChars(List<ExcelSheetData> sheets) {
        int max = properties.getMaxContentChars();
        int total = 0;
        for (ExcelSheetData sheet : sheets) {
            for (String header : sheet.getHeaders()) {
                total += header == null ? 0 : header.length();
            }
            if (sheet.getRows() == null) {
                continue;
            }
            for (List<String> row : sheet.getRows()) {
                if (row == null) {
                    continue;
                }
                for (String cell : row) {
                    total += cell == null ? 0 : cell.length();
                }
            }
        }
        if (total > max) {
            throw new IllegalArgumentException("Excel 数据总量超过上限（" + max + " 字符），请精简数据或拆分为多个文件");
        }
    }

    /** Sheet 名去重：重名时追加 (2)/(3)... 序号 */
    private String dedupeSheetName(String name, Map<String, Integer> usedNames) {
        Integer count = usedNames.get(name);
        if (count == null) {
            usedNames.put(name, 1);
            return name;
        }
        usedNames.put(name, count + 1);
        // 追加序号后可能超 31 字符，再次截断（Excel Sheet 名上限 31）
        String suffixed = name + "(" + (count + 1) + ")";
        return suffixed.length() > 31 ? suffixed.substring(0, 31) : suffixed;
    }

    /** Sheet 名清洗：去除 Excel 不允许的字符，限长 31 字符，空则默认名 */
    private String sanitizeSheetName(String name) {
        String cleaned = name == null ? "" : name.replaceAll("[\\\\/:*?\\[\\]]", "").trim();
        if (cleaned.isEmpty()) {
            return "数据";
        }
        return cleaned.length() > 31 ? cleaned.substring(0, 31) : cleaned;
    }

    // ==================== PDF（Markdown -> HTML -> PDF） ====================

    /** PDF 内置样式：中文字体 + 表格边框 + 代码块底色，输出 A4 纸 */
    private static final String PDF_CSS = """
            body { font-family: 'cjk'; font-size: 11pt; line-height: 1.6; color: #222; }
            h1 { font-size: 18pt; } h2 { font-size: 15pt; } h3 { font-size: 13pt; }
            table { border-collapse: collapse; width: 100%; margin: 8pt 0; }
            th, td { border: 0.5pt solid #999; padding: 4pt 6pt; font-size: 10pt; }
            th { background-color: #f0f0f0; }
            pre { background-color: #f5f5f5; padding: 8pt; font-size: 9pt; white-space: pre-wrap; }
            code { font-family: monospace; font-size: 10pt; color: #c7254e; }
            blockquote { border-left: 3pt solid #ccc; color: #666; padding-left: 8pt; margin-left: 0; }
            """;

    /**
     * 把 Markdown 渲染为 PDF（Markdown -> HTML -> openhtmltopdf）。
     *
     * @param title    文档标题（PDF 首行大标题）
     * @param markdown 正文 Markdown
     * @return pdf 文件字节
     */
    public byte[] renderPdf(String title, String markdown) throws IOException {
        validateContent(markdown);
        File fontFile = resolveChineseFont();
        if (fontFile == null) {
            throw new IllegalArgumentException(
                    "服务器缺少可用的中文字体（.ttf/.otf），无法生成 PDF；可通过 ai.tdc.document.pdf-font-path 配置指定");
        }

        // Markdown -> HTML 片段，再套上标题与样式模板
        String bodyHtml = htmlRenderer.render(markdownParser.parse(markdown));
        String html = "<html><head><meta charset='utf-8'/><style>" + PDF_CSS + "</style></head><body>"
                + "<h1 style='text-align:center'>" + escapeHtml(title) + "</h1>"
                + bodyHtml + "</body></html>";

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            // 注册中文字体，family 名与 CSS 中 font-family 对应
            builder.useFont(fontFile, "cjk");
            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        }
    }

    /** 解析中文字体文件：优先配置项，其次按常见路径探测（Windows/Linux） */
    private File resolveChineseFont() {
        if (properties.getPdfFontPath() != null && !properties.getPdfFontPath().isBlank()) {
            File configured = new File(properties.getPdfFontPath());
            if (configured.isFile()) {
                return configured;
            }
        }
        // Windows 常见中文字体（SimHei/Deng 为单文件 ttf，优先级高于 ttc）
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            for (String name : new String[]{"simhei.ttf", "Deng.ttf", "simkai.ttf", "simfang.ttf"}) {
                File font = new File("C:\\Windows\\Fonts", name);
                if (font.isFile()) {
                    return font;
                }
            }
        } else {
            // Linux 常见思源黑体单文件字体路径（注意：ttc 集合字体 openhtmltopdf 不支持，
            // 若服务器只有 ttc，请下载单文件 otf 后通过 pdf-font-path 配置指定）
            String[] candidates = {
                    "/usr/share/fonts/opentype/source-han-sans/SourceHanSansSC-Regular.otf",
                    "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
            };
            for (String path : candidates) {
                File font = new File(path);
                // 仅接受单文件字体（ttc 集合字体 PDType0Font 无法直接加载）
                if (font.isFile() && (path.endsWith(".ttf") || path.endsWith(".otf"))) {
                    return font;
                }
            }
        }
        return null;
    }

    /** HTML 转义，防止标题中的特殊字符破坏文档结构 */
    private String escapeHtml(String text) {
        return text == null ? "" : text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
