package com.aitdc.rag;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * PDF 文本提取器（基于 Apache PDFBox 3.0）。
 *
 * <p>支持压缩文本流、中文 PDF、扫描件 OCR 之外的常规 PDF 文档。
 * 使用 PDFTextStripper 按页抽取文本，保留段落换行，便于后续分块。
 */
public class PdfTextExtractor {

    /** 页眉页脚判定阈值：短行出现次数达到该值即视为每页重复的装饰行 */
    private static final int HEADER_FOOTER_MIN_REPEAT = 3;

    /** 页眉页脚判定的行长上限：页脚公司名/页眉标题通常不超过 30 字符 */
    private static final int HEADER_FOOTER_MAX_LEN = 30;

    /**
     * 从输入流中提取 PDF 文本内容。
     *
     * @param in PDF 输入流（会被完整读入内存）
     * @return 提取出的文本；若无法提取返回空字符串
     * @throws IOException 读取失败时抛出
     */
    public static String extract(InputStream in) throws IOException {
        // PDFBox 3.x 要求 byte[]，统一读入内存（员工手册级别 PDF 体积可控）
        byte[] bytes = in.readAllBytes();
        if (bytes.length == 0) {
            return "";
        }
        // loadPDF 会自动关闭底层资源；使用 try-with-resources 确保 PDDocument 释放
        try (PDDocument document = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            // 按页输出，页与页之间用空行分隔，便于后续按段落分块
            stripper.setSortByPosition(true);
            stripper.setParagraphStart("\n\n");
            stripper.setParagraphEnd("");
            stripper.setLineSeparator("\n");
            String text = stripper.getText(document);
            return text == null ? "" : normalizeChapters(text.trim());
        } catch (IOException e) {
            // PDFBox 解析失败时返回空字符串而非抛异常，避免上传接口直接 500
            // 上层 splitText 会处理空内容并给出友好提示
            return "";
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
        // 6. 章标题行转 Markdown 二级标题，触发 MarkdownChunker 标题感知切段
        return noDup.replaceAll("(?m)^(第[一二三四五六七八九十百零]+章\\s*[^\\n]+)$", "## $1");
    }

    /**
     * 删除页眉页脚行：短行（≤{@value #HEADER_FOOTER_MAX_LEN} 字符）出现次数
     * ≥{@value #HEADER_FOOTER_MIN_REPEAT} 即判定为每页重复的装饰行。
     *
     * <p>原理：页脚公司名/页眉标题在 N 页文档中出现 N 次，频次远高于任何正文行；
     * 而封面大标题、章节标题最多出现 1-2 次，不会误伤。</p>
     */
    private static String removeHeaderFooterLines(String text) {
        String[] lines = text.split("\n", -1);
        Map<String, Integer> freq = new HashMap<>();
        for (String line : lines) {
            String t = line.trim();
            if (!t.isEmpty() && t.length() <= HEADER_FOOTER_MAX_LEN) {
                freq.merge(t, 1, Integer::sum);
            }
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (String line : lines) {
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
