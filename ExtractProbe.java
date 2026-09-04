import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * 从原始 PDF 提取手册全文（与后端 PdfTextExtractor 同参数），
 * 应用完整噪音清理后写入 handbook-rechunk.txt 供重新上传。
 * 替代基于数据库分块拼接的 RechunkProbe——多轮拼接会累积交错重复噪音并丢失条款。
 */
public class ExtractProbe {
    public static void main(String[] args) throws Exception {
        Path pdf = Path.of("E:\\workSpace\\trae-solo\\refact\\.trae\\documents\\《员工手册（2023年版）》.pdf");
        byte[] bytes = Files.readAllBytes(pdf);

        // 与后端 PdfTextExtractor.extract 完全一致的提取参数
        String text;
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setParagraphStart("\n\n");
            stripper.setParagraphEnd("");
            stripper.setLineSeparator("\n");
            text = stripper.getText(doc).trim();
        }
        System.out.println("PDF 原始提取长度: " + text.length());

        String normalized = normalize(text);
        System.out.println("清理后长度: " + normalized.length());

        try (Writer w = new OutputStreamWriter(new FileOutputStream("handbook-rechunk.txt"), StandardCharsets.UTF_8)) {
            w.write(normalized);
        }

        // 关键验证点
        System.out.println("含 1.1.1(每周5天8小时): " + normalized.contains("每周工作5天"));
        System.out.println("含 1.1.2(10:00-19:00): " + normalized.contains("10：00-19：00"));
        System.out.println("含 1.1.3(调整上下班时间): " + normalized.contains("调整员工上下班时间"));
        System.out.println("含年假: " + normalized.contains("3.1.年假"));
        System.out.println("含病假: " + normalized.contains("3.2.病假"));
        int idx = normalized.indexOf("## 第五章");
        System.out.println(idx >= 0 ? "第五章预览:\n" + normalized.substring(idx, Math.min(idx + 400, normalized.length()))
            : "警告: 未找到 ## 第五章");
        // 统计章标题
        Matcher m = new Matcher(normalized);
        System.out.println("Markdown 章标题数: " + m.countChapters());
    }

    /** 与 PdfTextExtractor.normalizeChapters 同口径的噪音清理 */
    static String normalize(String text) {
        String s = text.replaceAll("(?m)^.*\\.{4,}\\s*\\d+\\s*$\\n?", "");                        // 目录行
        s = s.replaceAll("(?m)^第\\s*\\d+\\s*页\\s*/\\s*共\\s*\\d+\\s*页\\s*$\\n?", "");           // 页码行
        s = s.replaceAll("(?m)^(.*?)\\s*共\\s*\\d+\\s*页\\s*$", "$1");                             // 行尾粘连"共 N 页"
        s = removeHeaderFooterLines(s);                                                           // 页眉页脚(高频短行)
        s = dedupConsecutiveLines(s);                                                             // 连续重复行
        return s.replaceAll("(?m)^(第[一二三四五六七八九十百零]+章\\s*[^\\n]+)$", "## $1");        // 章标题Markdown化
    }

    static String removeHeaderFooterLines(String text) {
        String[] lines = text.split("\n", -1);
        Map<String, Integer> freq = new HashMap<>();
        for (String line : lines) {
            String t = line.trim();
            if (!t.isEmpty() && t.length() <= 30) {
                freq.merge(t, 1, Integer::sum);
            }
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (String line : lines) {
            String t = line.trim();
            if (!t.isEmpty() && t.length() <= 30 && freq.getOrDefault(t, 0) >= 3) {
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    static String dedupConsecutiveLines(String text) {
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

/** 简单统计 "## 第X章" 出现次数 */
class Matcher {
    private final String text;
    Matcher(String text) { this.text = text; }
    int countChapters() {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf("## 第", idx)) >= 0) {
            count++;
            idx += 4;
        }
        return count;
    }
}
