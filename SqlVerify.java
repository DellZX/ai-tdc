import java.sql.*;
import java.util.*;

public class SqlVerify {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        Properties p = new Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        try (Connection c = DriverManager.getConnection(url, p)) {
            System.out.println("== connected");

            // 1) 列类型
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                     "SELECT column_name, data_type, udt_name FROM information_schema.columns "
                     + "WHERE table_name='ai_td_rag_document' AND column_name='embedding'")) {
                while (rs.next()) {
                    System.out.println("embedding col: data_type=" + rs.getString("data_type")
                        + ", udt_name=" + rs.getString("udt_name"));
                }
            }

            // 2) 有一条文档吗
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM ai_td_rag_document")) {
                rs.next();
                System.out.println("docs count=" + rs.getLong(1));
            }

            // 3) 构造一个 1536 维零向量文本，测试精确的搜索 SQL（PreparedStatement 方式，stringtype=unspecified）
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < 1536; i++) {
                if (i > 0) sb.append(",");
                sb.append("0.0");
            }
            sb.append("]");
            String vec = sb.toString();

            String sqlCurrent =
                "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "WHERE kb_id IN (?,?) "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT ?";

            try (PreparedStatement ps = c.prepareStatement(sqlCurrent)) {
                ps.setString(1, vec);
                ps.setLong(2, 1L);
                ps.setLong(3, 2L);
                ps.setString(4, vec);
                ps.setInt(5, 6);
                try (ResultSet rs = ps.executeQuery()) {
                    int n = 0;
                    while (rs.next()) n++;
                    System.out.println("[?::vector 版本] 成功, 命中 " + n + " 条");
                }
            } catch (SQLException e) {
                System.out.println("[?::vector 版本] 失败: " + e.getMessage());
            }

            // 4) 去掉 ::vector 的版本：embedding 本就是 vector 列
            String sqlNoCast =
                "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding <=> ? AS distance FROM ai_td_rag_document "
                + "WHERE kb_id IN (?,?) "
                + "ORDER BY embedding <=> ? LIMIT ?";
            try (PreparedStatement ps = c.prepareStatement(sqlNoCast)) {
                ps.setString(1, vec);
                ps.setLong(2, 1L);
                ps.setLong(3, 2L);
                ps.setString(4, vec);
                ps.setInt(5, 6);
                try (ResultSet rs = ps.executeQuery()) {
                    int n = 0;
                    while (rs.next()) n++;
                    System.out.println("[无::vector 版本] 成功, 命中 " + n + " 条");
                }
            } catch (SQLException e) {
                System.out.println("[无::vector 版本] 失败: " + e.getMessage());
            }
        }
    }
}