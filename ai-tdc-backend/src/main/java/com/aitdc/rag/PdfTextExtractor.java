package com.aitdc.rag;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;

import com.aitdc.dto.EmbeddedImage;

/**
 * PDF 文本提取器（基于 Apache PDFBox 3.0）。
 *
 * <p>支持压缩文本流、中文 PDF、扫描件 OCR 之外的常规 PDF 文档。
 * 使用 PDFTextStripper 按页抽取文本，保留段落换行，便于后续分块。</p>
 *
 * <p>图片处理：逐页收集内嵌图片（含 Form XObject 嵌套），在每页文本末尾插入
 * {@code 【图N】} 全局占位符，图片字节交由 {@link ImageUnderstandingService} 转写后回填。</p>
 */
public class PdfTextExtractor {

    /** 页眉页脚判定阈值：短行出现次数达到该值即视为每页重复的装饰行 */
    private static final int HEADER_FOOTER_MIN_REPEAT = 3;

    /** 页眉页脚判定的行长上限：页脚公司名/页眉标题通常不超过 30 字符 */
    private static final int HEADER_FOOTER_MAX_LEN = 30;

    /** 图片最小边长（像素）：小于该值视为装饰性图标/分隔线，跳过不转写 */
    private static final int MIN_IMAGE_SIZE = 64;

    /** 单张图片字节上限：超过视为整页扫描位图，跳过防 VLM 请求超限 */
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;

    /**
     * 从输入流中提取 PDF 文本内容（忽略内嵌图片）。
     *
     * @param in PDF 输入流（会被完整读入内存）
     * @return 提取出的文本；若无法提取返回空字符串
     * @throws IOException 读取失败时抛出
     */
    public static String extract(InputStream in) throws IOException {
        return extractWithImages(in, null);
    }

    /**
     * 从输入流中提取 PDF 文本 + 内嵌图片（无 VLM 页面兜底）。
     */
    public static String extractWithImages(InputStream in, List<EmbeddedImage> imageSink) throws IOException {
        return extractWithImages(in, imageSink, null, 0);
    }

    /**
     * PDF 页面 VLM 兜底转写回调：把整页渲染出的 PNG 转写为文字（无线表格/扫描页兜底）。
     */
    public interface PageFallbackTranscriber {
        String transcribe(byte[] pagePng);
    }

    /**
     * 从输入流中提取 PDF 文本 + 内嵌图片 + 表格 Markdown。
     *
     * <p>逐页抽取文本，页内图片在页尾插入 {@code 【图N】} 占位符（N 为全局序号，
     * 全局唯一所以不会被页眉页脚频次清理误删）；图片字节追加到 {@code imageSink}，
     * 与占位符序号一一对应。{@code imageSink} 为 null 时退化为纯文本提取。</p>
     *
     * <p>表格处理：逐页用 {@link PdfTableExtractor} 检测有格线表格，命中的页面把表格转成
     * Markdown 并剔除表格区散行后重组页文本；无表格页面走常规 PDFTextStripper 路径。
     * {@code pageFallback} 非空时，对"整页无文本（扫描页）或疑似无线表格"的页面整页渲染成图
     * 送 VLM 转写（受 {@code maxFallbackPages} 限量），VLM 结果整页替换原文本。</p>
     *
     * @param in               PDF 输入流（会被完整读入内存）
     * @param imageSink        图片收集容器，null 表示不收集图片
     * @param pageFallback     页面 VLM 兜底转写回调，null 表示不启用
     * @param maxFallbackPages 单文档兜底转写页数上限（防 VLM 成本失控）
     * @return 提取出的文本（含图片占位符与 Markdown 表格）；若无法提取返回空字符串
     * @throws IOException 读取失败时抛出
     */
    public static String extractWithImages(InputStream in, List<EmbeddedImage> imageSink,
                                           PageFallbackTranscriber pageFallback, int maxFallbackPages) throws IOException {
        // PDFBox 3.x 要求 byte[]，统一读入内存（员工手册级别 PDF 体积可控）
        byte[] bytes = in.readAllBytes();
        if (bytes.length == 0) {
            return "";
        }
        StringBuilder text = new StringBuilder(bytes.length / 2);
        // loadPDF 会自动关闭底层资源；使用 try-with-resources 确保 PDDocument 释放
        try (PDDocument document = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            // 按页输出，页与页之间用空行分隔，便于后续按段落分块
            stripper.setSortByPosition(true);
            stripper.setParagraphStart("\n\n");
            stripper.setParagraphEnd("");
            stripper.setLineSeparator("\n");
            Set<String> seen = new HashSet<>();
            int[] fallbackBudget = {maxFallbackPages};
            int pageCount = document.getNumberOfPages();
            for (int page = 1; page <= pageCount; page++) {
                PDPage pdPage = document.getPage(page - 1);
                // 有格线表格的页面:表格转 Markdown + 表格区散行剔除,替代常规整页抽取
                List<PdfTableExtractor.PdfTable> tables = PdfTableExtractor.extractTables(pdPage);
                String pageText;
                if (tables.isEmpty()) {
                    stripper.setStartPage(page);
                    stripper.setEndPage(page);
                    pageText = stripper.getText(document);
                } else {
                    pageText = PdfTableExtractor.assembleMixedPageText(pdPage, tables);
                }
                // VLM 页面兜底(可选):扫描页/疑似无线表格页整页转写
                pageText = applyPageFallback(document, page, pageText, pageFallback, fallbackBudget);
                if (pageText != null && !pageText.isBlank()) {
                    text.append(pageText.trim()).append('\n');
                }
                appendPageImages(pdPage, imageSink, seen, text);
            }
        } catch (IOException e) {
            // PDFBox 解析失败时返回空字符串而非抛异常，避免上传接口直接 500
            // 上层 splitText 会处理空内容并给出友好提示
            return "";
        }
        return normalizeChapters(text.toString().trim());
    }

    /**
     * 页面 VLM 兜底：本页文本为空（扫描页）或疑似无线表格页时，整页渲染成 PNG 送转写。
     * 转写成功则整页替换原文本，失败或预算耗尽保持原样，不阻断导入。
     */
    private static String applyPageFallback(PDDocument document, int pageNo, String pageText,
                                            PageFallbackTranscriber fallback, int[] budget) {
        if (fallback == null || budget[0] <= 0) {
            return pageText;
        }
        boolean suspect = pageText == null || pageText.isBlank()
                || PdfTableExtractor.looksLikeBorderlessTable(pageText);
        if (!suspect) {
            return pageText;
        }
        byte[] png = PdfTableExtractor.renderPagePng(document, pageNo - 1);
        if (png == null) {
            return pageText;
        }
        String transcribed = fallback.transcribe(png);
        if (transcribed == null || transcribed.isBlank()) {
            return pageText;
        }
        budget[0]--;
        return transcribed;
    }

    /**
     * 收集单页内嵌图片，并在页尾追加占位符（页级插入，不解析图内坐标）。
     */
    private static void appendPageImages(PDPage page, List<EmbeddedImage> sink, Set<String> seen, StringBuilder text) {
        if (sink == null) {
            return;
        }
        int before = sink.size();
        collectImages(page.getResources(), sink, seen, new HashSet<>());
        // 本页新增的图片按全局序号在页尾占位，全局唯一可避免被页眉页脚清理误删
        for (int i = before; i < sink.size(); i++) {
            text.append("【图").append(i + 1).append("】\n");
        }
    }

    /**
     * 遍历页面资源收集图片；Form XObject 内可能嵌套图片（Word 转 PDF 的常见形态），递归并防环。
     */
    private static void collectImages(PDResources resources, List<EmbeddedImage> sink,
                                      Set<String> seen, Set<Object> visited) {
        if (resources == null) {
            return;
        }
        for (COSName name : resources.getXObjectNames()) {
            PDXObject xo;
            try {
                xo = resources.getXObject(name);
            } catch (IOException e) {
                // 单个 XObject 读取失败跳过，不阻断整页
                continue;
            }
            if (xo instanceof PDImageXObject image) {
                addImage(image, sink, seen);
            } else if (xo instanceof PDFormXObject form) {
                // 按底层 COS 对象判重防环；getResources 可能为 null，由 collectImages 兜底
                if (visited.add(form.getCOSObject())) {
                    collectImages(form.getResources(), sink, seen, visited);
                }
            }
        }
    }

    /**
     * 单图过滤与入列：小图/超大图/重复图（页眉 logo、水印）跳过，统一转 PNG。
     */
    private static void addImage(PDImageXObject image, List<EmbeddedImage> sink, Set<String> seen) {
        try {
            BufferedImage buffered = image.getImage();
            if (buffered.getWidth() < MIN_IMAGE_SIZE || buffered.getHeight() < MIN_IMAGE_SIZE) {
                return;
            }
            byte[] png = toPng(buffered);
            if (png == null) {
                return;
            }
            // 同一文档内重复图片只转写一次（按 PNG 编码字节 MD5 判重）
            if (!seen.add(md5Hex(png))) {
                return;
            }
            sink.add(new EmbeddedImage(png, "image/png"));
        } catch (Exception e) {
            // 单图处理失败跳过，不阻断整页
        }
    }

    /** BufferedImage 编码为 PNG 字节，超过上限返回 null。 */
    private static byte[] toPng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        byte[] bytes = out.toByteArray();
        return bytes.length > MAX_IMAGE_BYTES ? null : bytes;
    }

    /** MD5 十六进制摘要，用于图片字节判重。 */
    private static String md5Hex(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            // MD5 算法必然存在，兜底按长度近似判重
            return String.valueOf(data.length);
        }
    }

    /**
     * 文本规范化：清理 PDF 布局噪音 + 把"第X章 …"行转成 Markdown 二级标题。
     *
     * <p>PDF 提取的文本会混入大量布局噪音，若不清理会稀释分块 embedding 的语义
     * （实测员工手册考勤块因页脚噪音导致向量距离被拉远约 0.1，跌出 topK）：
     * <ol>
     *   <li>目录行（"第五章 考勤与休假 .........7"）：只含章节名+页码，没有正文语义，
     *       但因含章节关键词会被向量检索命中，挤占 topK 名额，直接删除；</li>
     *   <li>页码行（"第 7 页 / 共 21 页"）与行尾粘连的"共 N 页"：纯布局元素，删除；</li>
     *   <li>页眉/页脚（如"太合音乐集团员工手册"每页重复）：通过行频次统计识别
     *       （短行出现 ≥ {@value #HEADER_FOOTER_MIN_REPEAT} 次判定为装饰行），删除；</li>
     *   <li>跨页句子被页脚打断后重复输出两次：连续重复行去重；</li>
     *   <li>章标题行转 Markdown 二级标题，触发 MarkdownChunker 标题感知切段，
     *       避免固定窗口分块切断章节边界导致语义稀释。仅识别章级标题，
     *       "1.2.3"式条款编号格式不统一、误判风险高，不做处理。</li>
     * </ol></p>
     */
    static String normalizeChapters(String text) {
        // 1. 删除目录行：行中含 4 个以上连续点且以数字结尾（正文不会有这种格式）
        String noToc = text.replaceAll("(?m)^.*\\.{4,}\\s*\\d+\\s*$\\n?", "");
        // 2. 删除页码行：独立成行的"第 X 页 / 共 Y 页"
        String noPage = noToc.replaceAll("(?m)^第\\s*\\d+\\s*页\\s*/\\s*共\\s*\\d+\\s*页\\s*$\\n?", "");
        // 3. 清理行尾粘连的"共 N 页"（页脚与正文连在一行时出现，如"……服从安排。共 21 页"）
        String noTail = noPage.replaceAll("(?m)^(.*?)\\s*共\\s*\\d+\\s*页\\s*$", "$1");
        // 4. 按行频次删除页眉页脚（封面标题仅出现 1 次不受影响）
        String noHeaderFooter = removeHeaderFooterLines(noTail);
        // 5. 连续重复行去重（PDF 文本流交错导致跨页句子输出两次）
        String noDup = dedupConsecutiveLines(noHeaderFooter);
        // 6. 章标题行转 Markdown 二级标题，触发 MarkdownChunker 标题感知切段；
        //    负向前瞻排除表格行——表格单元格内容可能以"第X章"开头，不能被改成标题
        return noDup.replaceAll("(?m)^(?!\\|)(第[一二三四五六七八九十百零]+章\\s*[^\\n]+)$", "## $1");
    }

    /** 是否 Markdown 表格行：normalizeChapters 的清理步骤对表格行一律跳过，防止破坏表格结构 */
    private static boolean isTableRow(String line) {
        return line != null && line.trim().startsWith("|");
    }

    /**
     * 删除页眉页脚行：短行（≤{@value #HEADER_FOOTER_MAX_LEN} 字符）出现次数
     * ≥{@value #HEADER_FOOTER_MIN_REPEAT} 即判定为每页重复的装饰行。
     *
     * <p>原理：页脚公司名/页眉标题在 N 页文档中出现 N 次，频次远高于任何正文行；
     * 而封面大标题、章节标题最多出现 1-2 次，不会误伤。
     * 图片占位符（【图N】）为全局唯一序号，不会落入该清理范围。</p>
     */
    private static String removeHeaderFooterLines(String text) {
        String[] lines = text.split("\n", -1);
        Map<String, Integer> freq = new HashMap<>();
        for (String line : lines) {
            // 表格行不参与频次统计：跨页表格的表头行会重复出现，统计无意义
            if (isTableRow(line)) {
                continue;
            }
            String t = line.trim();
            if (!t.isEmpty() && t.length() <= HEADER_FOOTER_MAX_LEN) {
                freq.merge(t, 1, Integer::sum);
            }
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (String line : lines) {
            // 表格行不删除：短表头行跨页重复出现时会被误判为页眉页脚，删了会破坏表格结构
            if (isTableRow(line)) {
                sb.append(line).append('\n');
                continue;
            }
            String t = line.trim();
            if (!t.isEmpty() && t.length() <= HEADER_FOOTER_MAX_LEN
                    && freq.getOrDefault(t, 0) >= HEADER_FOOTER_MIN_REPEAT) {
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /**
     * 连续重复行去重：跨页句子被页脚打断后，PDF 文本流会输出两次相同的行，
     * 保留一次即可。仅比较非空行，空行原样保留（维持段落结构）。
     */
    private static String dedupConsecutiveLines(String text) {
        String[] lines = text.split("\n", -1);
        StringBuilder sb = new StringBuilder(text.length());
        String prev = null;
        for (String line : lines) {
            // 表格行不去重：数据表存在连续相同行（重复表头/相同数值），删除会丢数据；
            // 同时重置 prev，防止表格两侧的重复正文行被跨表误删
            if (isTableRow(line)) {
                sb.append(line).append('\n');
                prev = null;
                continue;
            }
            String t = line.trim();
            if (t.isEmpty()) {
                sb.append(line).append('\n');
                continue;
            }
            if (!t.equals(prev)) {
                sb.append(line).append('\n');
            }
            prev = t;
        }
        return sb.toString();
    }
}
