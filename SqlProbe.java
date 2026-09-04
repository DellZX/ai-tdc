import java.sql.*;
import java.util.*;

public class SqlProbe {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        Properties p = new Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        String qv = vec(1536);
        try (Connection c = DriverManager.getConnection(url, p)) {
            System.out.println("connected, stringtype=unspecified");

            // 场景 A：带 kbIds，当前项目里的写法（?::vector + WHERE kb_id IN (?)）
            test(c, "A current",
                "SELECT content FROM ai_td_rag_document "
                + "WHERE kb_id IN (?) ORDER BY embedding::vector <=> ?::vector LIMIT ?",
                new Object[]{qv, 1L, qv, 4});

            // 场景 B：去掉 ?::vector，直接 embedding <=> ?（stringtype=unspecified 应能推断 vector）
            test(c, "B no-cast + IN",
                "SELECT content FROM ai_td_rag_document "
                + "WHERE kb_id IN (?) ORDER BY embedding <=> ? LIMIT ?",
                new Object[]{1L, qv, 4});

            // 场景 C：参数顺序：SELECT 的 ?::vector 在前
            test(c, "C selectvec-first",
                "SELECT content, embedding::vector <=> ?::vector AS d FROM ai_td_rag_document "
                + "WHERE kb_id IN (?) ORDER BY embedding::vector <=> ?::vector LIMIT ?",
                new Object[]{qv, 1L, qv, 4});

            // 场景 F：完整真实 SQL + 新参数顺序 [qv, kbId, qv, topK]（应成功）
            test(c, "F full-real NEW order",
                "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "WHERE kb_id IN (?) ORDER BY embedding::vector <=> ?::vector LIMIT ?",
                new Object[]{qv, 1L, qv, 4});

            // 场景 G：完整真实 SQL + 旧参数顺序 [kbId, qv, qv, topK]（应失败,复现线上 bad SQL grammar）
            test(c, "G full-real OLD order",
                "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "WHERE kb_id IN (?) ORDER BY embedding::vector <=> ?::vector LIMIT ?",
                new Object[]{1L, qv, qv, 4});

            // 场景 D：IN 用两个占位符
            test(c, "D two-in",
                "SELECT content FROM ai_td_rag_document "
                + "WHERE kb_id IN (?, ?) ORDER BY embedding <=> ? LIMIT ?",
                new Object[]{1L, 1L, qv, 4});

            // 场景 E：cast 参数为 ::vector 但值是明确 vector 文本（用实际的 1536 维）
            test(c, "E cast-value",
                "SELECT content FROM ai_td_rag_document "
                + "WHERE kb_id IN (?) ORDER BY embedding <=> CAST(? AS vector) LIMIT ?",
                new Object[]{1L, qv, 4});
        }
    }

    static void test(Connection c, String name, String sql, Object[] params) {
        System.out.println("\n== " + name + " ==");
        System.out.println("SQL: " + sql);
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
            try (ResultSet rs = ps.executeQuery()) {
                int n = 0;
                while (rs.next()) n++;
                System.out.println("  OK rows=" + n);
            }
        } catch (SQLException e) {
            System.out.println("  FAIL: " + e.getMessage());
        }
    }

    static String vec(int dim) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < dim; i++) { if (i > 0) sb.append(","); sb.append("0.0"); }
        sb.append("]");
        return sb.toString();
    }
}