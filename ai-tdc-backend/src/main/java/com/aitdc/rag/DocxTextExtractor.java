package com.aitdc.rag;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFPicture;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import com.aitdc.dto.EmbeddedImage;

/**
 * DOCX 文本提取器（基于 Apache POI XWPF）。
 *
 * <p>按文档 body 顺序抽取：段落文本原样保留、表格转 Markdown 表格、
 * 段内嵌图在原位置插入 {@code 【图N】} 占位符（段落级精确定位，图片字节与序号一一对应），
 * 图片交由 {@link ImageUnderstandingService} 转写后回填。</p>
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
public class DocxTextExtractor {

    /** 单张图片字节上限：超过跳过，防 VLM 请求超限 */
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;

    /** VLM 支持的位图扩展名；wmf/emf 等矢量格式不在列，直接跳过 */
    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "bmp", "webp");

    /**
     * 从输入流中提取 DOCX 文本 + 内嵌图片。
     *
     * <p>图片在原段落位置插入 {@code 【图N】} 占位符（N 为全局序号），
     * 图片字节按序追加到 {@code imageSink}，与占位符序号一一对应；
     * {@code imageSink} 为 null 时退化为纯文本提取。</p>
     *
     * @param in        DOCX 输入流
     * @param imageSink 图片收集容器，null 表示不收集图片
     * @return 提取出的文本（含图片占位符与 Markdown 表格）
     * @throws IOException 读取失败时抛出
     */
    public static String extractWithImages(InputStream in, List<EmbeddedImage> imageSink) throws IOException {
        StringBuilder text = new StringBuilder(4096);
        Set<String> seen = new HashSet<>();
        try (XWPFDocument doc = new XWPFDocument(in)) {
            for (IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph para) {
                    appendParagraph(text, para, imageSink, seen);
                } else if (element instanceof XWPFTable table) {
                    appendTable(text, table);
                }
            }
        }
        return text.toString().trim();
    }

    /**
     * 段落抽取：按 run 顺序拼接文本，run 内嵌图在原位置插占位符。
     */
    private static void appendParagraph(StringBuilder sb, XWPFParagraph para,
                                        List<EmbeddedImage> sink, Set<String> seen) {
        for (XWPFRun run : para.getRuns()) {
            if (sink != null) {
                for (XWPFPicture picture : run.getEmbeddedPictures()) {
                    appendPicture(sb, picture, sink, seen);
                }
            }
            String runText = run.text();
            if (runText != null && !runText.isEmpty()) {
                sb.append(runText);
            }
        }
        sb.append('\n');
    }

    /**
     * 单图过滤与入列：不支持格式/超大图/重复图（页眉 logo、水印）跳过。
     */
    private static void appendPicture(StringBuilder sb, XWPFPicture picture,
                                      List<EmbeddedImage> sink, Set<String> seen) {
        XWPFPictureData data = picture.getPictureData();
        if (data == null) {
            return;
        }
        byte[] bytes = data.getData();
        String ext = data.suggestFileExtension() == null ? "" : data.suggestFileExtension().toLowerCase();
        if (bytes == null || bytes.length == 0 || !SUPPORTED_EXTENSIONS.contains(ext) || bytes.length > MAX_IMAGE_BYTES) {
            return;
        }
        // 同一文档内重复图片只转写一次（按原始字节 MD5 判重）
        if (!seen.add(md5Hex(bytes))) {
            return;
        }
        sink.add(new EmbeddedImage(bytes, "image/" + ("jpg".equals(ext) ? "jpeg" : ext)));
        sb.append("【图").append(sink.size()).append("】");
    }

    /**
     * 表格转 Markdown 表格：首行表头 + 对齐分隔行，单元格内换行压成空格。
     */
    private static void appendTable(StringBuilder sb, XWPFTable table) {
        List<XWPFTableRow> rows = table.getRows();
        for (int r = 0; r < rows.size(); r++) {
            List<XWPFTableCell> cells = rows.get(r).getTableCells();
            sb.append("| ");
            for (XWPFTableCell cell : cells) {
                String cellText = cell.getText() == null ? "" : cell.getText().trim().replaceAll("\\s*\r?\n\\s*", " ");
                sb.append(cellText).append(" | ");
            }
            sb.append('\n');
            if (r == 0) {
                sb.append('|');
                for (int c = 0; c < cells.size(); c++) {
                    sb.append(" --- |");
                }
                sb.append('\n');
            }
        }
        sb.append('\n');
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
}
