import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;

/**
 * 重新分块探针：按 chunk_index 拼回手册全文，应用与 PdfTextExtractor.normalizeChapters
 * 同口径的噪音清理（目录行/页码行/页眉页脚/重复行），写入本地 txt 供重新上传。
 */
public class RechunkProbe {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        Properties p = new Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        try (Connection c = DriverManager.getConnection(url, p)) {
            String fileName = "handbook-rechunk.txt";
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM ai_td_rag_document WHERE kb_id=1 AND file_name='" + fileName + "'")) {
                rs.next();
                if (rs.getInt(1) == 0) { System.out.println("未找到手册分块数据"); return; }
            }
            System.out.println("手册文件名: " + fileName);

            // 按 chunk_index 顺序拼回全文
            StringBuilder sb = new StringBuilder();
            int chunks = 0;
            try (PreparedStatement ps = c.prepareStatement(
                     "SELECT content FROM ai_td_rag_document WHERE kb_id=1 AND file_name=? ORDER BY chunk_index")) {
                ps.setString(1, fileName);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(rs.getString(1));
                        chunks++;
                    }
                }
            }
            System.out.println("拼接分块数: " + chunks + ", 全文长度: " + sb.length());

            String normalized = normalize(sb.toString());
            System.out.println("规范化后长度: " + normalized.length());

            try (Writer w = new OutputStreamWriter(new FileOutputStream("handbook-rechunk.txt"), StandardCharsets.UTF_8)) {
                w.write(normalized);
            }
            System.out.println("已写入 handbook-rechunk.txt");
            int chapterIdx = normalized.indexOf("## 第五章");
            if (chapterIdx >= 0) {
                System.out.println("第五章转换预览: " + normalized.substring(chapterIdx, Math.min(chapterIdx + 200, normalized.length())));
            } else {
                System.out.println("警告: 未找到 ## 第五章 标记");
            }
            // 验证考勤时间条款仍在
            System.out.println("含考勤时间条款(10:00-19:00): " + normalized.contains("10：00-19：00"));
        }
    }

    /** 与 PdfTextExtractor.normalizeChapters 同口径的噪音清理 */
    static String normalize(String text) {
        String s = text.replaceAll("(?m)^.*\\.{4,}\\s*\\d+\\s*$\\n?", "");                        // 目录行
        s = s.replaceAll("(?m)^第\\s*\\d+\\s*页\\s*/\\s*共\\s*\\d+\\s*页\\s*$\\n?", "");           // 页码行
        s = s.replaceAll("(?m)^(.*?)\\s*共\\s*\\d+\\s*页\\s*$", "$1");                             // 行尾粘连"共 N 页"
        s = s.replaceAll("(?m)^(.+?)(第[一二三四五六七八九十百零]+章\\s*[^\\n]+)$", "$1\n$2");      // 分块拼接导致章标题粘在行尾，拆成独立行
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
