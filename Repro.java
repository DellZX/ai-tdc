import java.sql.*;
import java.util.*;

public class Repro {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        Properties p = new Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        try (Connection c = DriverManager.getConnection(url, p)) {
            System.out.println("== connected\n");

            String vec = vecText(1536);
            String vec1024 = vecText(1024);

            // A'. 修复后的顺序: [qv, kbIds, qv, topK]
            run(c, "A' 修复后顺序(1536维)",
                "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "WHERE kb_id IN (?,?) ORDER BY embedding::vector <=> ?::vector LIMIT ?",
                new Object[]{vec, 2L, 1L, vec, 6});

            // B. 同 SQL, 但查询向量是 1024 维(错配)
            run(c, "B 维度错配(1024 vs 1536)",
                "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "WHERE kb_id IN (?) ORDER BY embedding::vector <=> ?::vector LIMIT ?",
                new Object[]{1L, vec1024, vec1024, 6});

            // C. 无 WHERE 的 2-arg 版
            run(c, "C 无WHERE版本(1536维)",
                "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT ?",
                new Object[]{vec, vec, 6});
        }
    }

    static void run(Connection c, String label, String sql, Object[] args) {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                Object a = args[i];
                if (a instanceof Long) ps.setLong(i + 1, (Long) a);
                else if (a instanceof Integer) ps.setInt(i + 1, (Integer) a);
                else ps.setString(i + 1, String.valueOf(a));
            }
            try (ResultSet rs = ps.executeQuery()) {
                int n = 0; while (rs.next()) n++;
                System.out.println("[" + label + "] 成功, 命中 " + n + " 条");
            }
        } catch (SQLException e) {
            System.out.println("[" + label + "] 失败: state=" + e.getSQLState()
                + " msg=" + e.getMessage());
        }
    }

    static String vecText(int dim) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < dim; i++) { if (i > 0) sb.append(","); sb.append("0.0"); }
        sb.append("]");
        return sb.toString();
    }
}