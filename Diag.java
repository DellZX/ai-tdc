import java.sql.*;
import java.util.*;

public class Diag {
    static Connection c;

    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdK?stringtype=unspecified"; // placeholder
        url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        Properties p = new Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        c = DriverManager.getConnection(url, p);
        System.out.println("== connected\n");

        q("-- 文档按 kb 分布 --",
          "SELECT COALESCE(kb_id::text,'NULL') kb, COUNT(*) FROM ai_td_rag_document GROUP BY kb_id ORDER BY 1");
        q("-- kb_id=1 含考勤 的块 --",
          "SELECT COUNT(*) FROM ai_td_rag_document WHERE kb_id=1 AND content ILIKE '%考勤%'");
        q("-- kb_id=1 文件名列表 --",
          "SELECT file_name, COUNT(*) n FROM ai_td_rag_document WHERE kb_id=1 GROUP BY file_name");
        q("-- 最近 turn_started 事件 (kb_ids) --",
          "SELECT id, created_at, turn_id, event_payload->>'message' msg, event_payload->'kbIds' kbids "
          + "FROM ai_td_agent_session_event WHERE event_type='turn_started' ORDER BY id DESC LIMIT 6");
        q("-- 最近 rag_retrieval 事件 (是否有上下文/错误) --",
          "SELECT id, created_at, turn_id, left(event_payload::text, 300) payload "
          + "FROM ai_td_agent_session_event WHERE event_type='rag_retrieval' ORDER BY id DESC LIMIT 6");
        System.out.println("\n-- id=601 完整错误信息 --");
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                "SELECT event_payload->>'error_message' err FROM ai_td_agent_session_event WHERE id=601")) {
            while (rs.next()) { String e = rs.getString("err"); System.out.println("  "+ (e==null?"null":e)); }
        } catch (Exception ex) { System.out.println("  ERR "+ex.getMessage()); }
        System.out.println("\n-- 当前 embedding 配置维度检查: 从 status 接口无法直接拿, 改为查询最近的 schunk embedding dim --");
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT vector_dims(latest.embedding) dims FROM ai_td_rag_document latest ORDER BY id DESC LIMIT 1")) {
            while (rs.next()) System.out.println("  stored_embedding_dim=" + rs.getString("dims"));
        } catch (Exception ex) { System.out.println("  ERR: " + ex.getMessage()); }
        c.close();
    }

    static void q(String title, String sql) throws Exception {
        System.out.println("\n" + title);
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            int ncol = md.getColumnCount();
            while (rs.next()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= ncol; i++) {
                    if (i > 1) sb.append(" | ");
                    sb.append(md.getColumnLabel(i)).append("=").append(rs.getString(i));
                }
                System.out.println("  " + sb);
            }
        } catch (Exception e) {
            System.out.println("  ERR: " + e.getMessage());
        }
    }
}