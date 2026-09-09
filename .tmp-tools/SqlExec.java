import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

/**
 * 一次性 SQL 执行工具：用 Maven 仓库中的 PostgreSQL JDBC 驱动执行 SQL 文件。
 * 用法: java -cp postgresql-42.7.7.jar SqlExec.java <sql文件1> <sql文件2> ...
 */
public class SqlExec {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc";
        try (Connection conn = DriverManager.getConnection(url, "admin", "REDACTED_PG_PASSWORD");
             Statement stmt = conn.createStatement()) {
            for (String file : args) {
                String sql = Files.readString(Path.of(file), StandardCharsets.UTF_8);
                // PgJDBC 支持单次 execute 多条分号分隔语句（simple query 协议）
                stmt.execute(sql);
                System.out.println("OK: " + file);
            }
            // 验证结果
            try (var rs = stmt.executeQuery(
                    "SELECT (SELECT count(*) FROM information_schema.tables WHERE table_name='ai_td_chat_attachment') AS attach_tbl, "
                  + "(SELECT count(*) FROM ai_td_skill WHERE name='research-report') AS skill_row")) {
                if (rs.next()) {
                    System.out.println("VERIFY: ai_td_chat_attachment exists=" + rs.getInt(1)
                            + ", research-report skill rows=" + rs.getInt(2));
                }
            }
        }
    }
}
