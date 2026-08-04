package com.aitdc.rag;

import java.io.IOException;
import java.io.InputStream;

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
            return text == null ? "" : text.trim();
        } catch (IOException e) {
            // PDFBox 解析失败时返回空字符串而非抛异常，避免上传接口直接 500
            // 上层 splitText 会处理空内容并给出友好提示
            return "";
        }
    }
}
