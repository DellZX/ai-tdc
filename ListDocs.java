import java.sql.*;

/** 列出 kb 1 中所有文档的分块统计 */
public class ListDocs {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        java.util.Properties p = new java.util.Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        try (Connection c = DriverManager.getConnection(url, p);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT file_name, COUNT(*) AS chunks, ROUND(AVG(LENGTH(content))) AS avg_len, "
                 + "MIN(created_at) AS first_at FROM ai_td_rag_document WHERE kb_id=1 "
                 + "GROUP BY file_name ORDER BY first_at")) {
            while (rs.next()) {
                System.out.printf("%-40s chunks=%-5d avg_len=%-6s first=%s%n",
                    rs.getString(1), rs.getInt(2), rs.getString(3), rs.getString(4));
            }
        }
    }
}
