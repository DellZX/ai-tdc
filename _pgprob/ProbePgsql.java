import java.sql.*;
import java.util.*;

public class ProbePgsql {
    public static void main(String[] args) {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc";
        try (Connection c = DriverManager.getConnection(url, "admin", "REDACTED_PG_PASSWORD")) {
            System.out.println("connected ok");
            q(c, "SELECT extname, extversion FROM pg_extension WHERE extname='vector'");
            q(c, "SELECT column_name, data_type FROM information_schema.columns WHERE table_name='ai_td_rag_document' AND column_name='embedding'");
            try { c.createStatement().execute("CREATE EXTENSION IF NOT EXISTS vector"); System.out.println("CREATE EXTENSION vector: SUCCESS"); }
            catch (Exception e) { System.out.println("CREATE EXTENSION vector: FAIL -> " + e.getMessage().split("\n")[0]); }
            // cast 是否为 bad SQL grammar 元凶
            stest(c, "A) embedding::vector (col cast)", "SELECT embedding::vector FROM ai_td_rag_document WHERE kb_id=1 LIMIT 1");
            stest(c, "B) embedding::vector <=> ?::vector", "SELECT embedding::vector <=> '[0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0]'::vector AS d FROM ai_td_rag_document WHERE kb_id=1 LIMIT 1");
            stest(c, "C) embedding <=> ?::vector (no col cast)", "SELECT embedding <=> '[0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0]'::vector AS d FROM ai_td_rag_document WHERE kb_id=1 LIMIT 1");
            stest(c, "D) LIMIT ?::int form", "SELECT embedding FROM ai_td_rag_document WHERE kb_id=1 LIMIT ?::int");
            q(c, "SELECT file_name, COUNT(*) AS cnt FROM ai_td_rag_document WHERE kb_id=1 GROUP BY file_name ORDER BY cnt DESC");
            q(c, "SELECT file_name, COUNT(*) cnt FROM ai_td_rag_document WHERE kb_id=1 AND (content LIKE '%考勤%' OR content LIKE '%请假%' OR content LIKE '%加班%' OR content LIKE '%上班%') GROUP BY file_name");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    static void stest(Connection c, String label, String sql) {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql);) {
            System.out.println(label + " => SUCCESS");
        } catch (Exception e) { System.out.println(label + " => FAIL: " + e.getMessage().split("\n")[0]); }
    }
    static void q(Connection c, String sql) {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            System.out.println("== " + sql + " ==");
            while (rs.next()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= md.getColumnCount(); i++) sb.append(md.getColumnLabel(i)).append("=").append(rs.getString(i)).append(" | ");
                System.out.println(sb);
            }
        } catch (Exception e) { System.out.println("FAIL: " + e.getMessage().split("\n")[0]); }
    }
}