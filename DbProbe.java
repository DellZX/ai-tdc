import java.sql.*;
import java.util.Properties;

/** 验证章节感知分块：考勤章节块内容 */
public class DbProbe {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        Properties p = new Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        try (Connection c = DriverManager.getConnection(url, p)) {
            query(c, "SELECT COUNT(*) AS total, ROUND(AVG(LENGTH(content))) AS avg_len "
                + "FROM ai_td_rag_document WHERE kb_id=1 AND file_name='《员工手册（2023年版）》.pdf'");
            // 找正文里含 1.1.2 具体时间的块（非目录）
            query(c, "SELECT chunk_index, heading, LEFT(content, 300) AS preview FROM ai_td_rag_document "
                + "WHERE kb_id=1 AND file_name='《员工手册（2023年版）》.pdf' AND content LIKE '%10：00-19：00%' "
                + "AND content NOT LIKE '%......%'");
        }
    }
    static void query(Connection c, String sql) {
        System.out.println("\n== " + sql);
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            int cols = md.getColumnCount();
            int rows = 0;
            while (rs.next()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= cols; i++) { if (i > 1) sb.append(" | "); sb.append(md.getColumnLabel(i)).append("=").append(rs.getString(i)); }
                System.out.println("  " + sb); rows++;
            }
            System.out.println("  [" + rows + " rows]");
        } catch (Exception e) { System.out.println("  ERROR: " + e.getMessage()); }
    }
}
