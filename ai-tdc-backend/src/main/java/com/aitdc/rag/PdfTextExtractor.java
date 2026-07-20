package com.aitdc.rag;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * PDF 文本提取器（简易版）。
 *
 * <p>当前不引入 PDFBox 等外部库，PDF 上传时返回友好提示；
 * 后续可通过引入 org.apache.pdfbox:pdfbox 替换 extract() 的实现。
 */
public class PdfTextExtractor {

    public static String extract(InputStream in) throws IOException {
        // 简单读入 bytes 后尝试从 PDF 流中抽取可读文本片段（仅能处理未压缩的纯文本流，
        // 绝大多数 PDF 无法完整提取）。建议用户上传 txt/md 以获得最佳效果。
        byte[] bytes = in.readAllBytes();
        String raw = new String(bytes, StandardCharsets.ISO_8859_1);
        StringBuilder sb = new StringBuilder();
        // 在 BT ... ET 段中抽取 Tj / TJ 里的字符串
        int i = 0;
        while (i < raw.length()) {
            int bt = raw.indexOf("BT", i);
            if (bt < 0) break;
            int et = raw.indexOf("ET", bt);
            if (et < 0) break;
            String seg = raw.substring(bt, et);
            extractTj(seg, sb);
            i = et + 2;
        }
        String text = sb.toString().trim();
        if (text.isBlank()) {
            return "[提示] 该 PDF 未能自动提取文字（可能是扫描件或压缩文本）。建议上传 TXT/Markdown/Word 格式以获得最佳识别效果。\n";
        }
        return text;
    }

    private static void extractTj(String seg, StringBuilder sb) {
        int i = 0;
        while (i < seg.length()) {
            int p = seg.indexOf("(", i);
            if (p < 0) break;
            int depth = 1;
            int q = p + 1;
            StringBuilder s = new StringBuilder();
            while (q < seg.length() && depth > 0) {
                char c = seg.charAt(q);
                if (c == '\\' && q + 1 < seg.length()) {
                    char n = seg.charAt(q + 1);
                    if (n >= '0' && n <= '7') {
                        int oct = 0;
                        int k = 0;
                        while (k < 3 && q + 1 + k < seg.length() && seg.charAt(q + 1 + k) >= '0' && seg.charAt(q + 1 + k) <= '7') {
                            oct = oct * 8 + (seg.charAt(q + 1 + k) - '0');
                            k++;
                        }
                        s.append((char) oct);
                        q += 1 + k;
                    } else {
                        switch (n) {
                            case 'n': s.append('\n'); break;
                            case 'r': s.append('\r'); break;
                            case 't': s.append('\t'); break;
                            case 'b': s.append('\b'); break;
                            case 'f': s.append('\f'); break;
                            case '(': s.append('('); break;
                            case ')': s.append(')'); break;
                            case '\\': s.append('\\'); break;
                            default: s.append(n);
                        }
                        q += 2;
                    }
                } else if (c == '(') {
                    depth++;
                    s.append(c);
                    q++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0) break;
                    s.append(c);
                    q++;
                } else {
                    s.append(c);
                    q++;
                }
            }
            sb.append(s).append("\n");
            i = q + 1;
        }
    }
}
