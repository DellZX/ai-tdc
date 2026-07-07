import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

/**
 * PostgreSQL 初始化脚本：连接 ai_tdc 数据库，执行 ai-tdc-postgres.sql 建表。
 * 使用方法：javac InitPg.java && java -cp ".;postgresql-42.7.7.jar" InitPg
 */
public class InitPg {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://42.192.210.146:5432/ai_tdc";
        String user = "postgres";
        String password = "REDACTED_PG_PASSWORD";

        // 读取 SQL 脚本（尝试多个相对路径）
        Path sqlFile = Path.of("ai-tdc-backend/src/main/resources/sql/ai-tdc-postgres.sql");
        if (!Files.exists(sqlFile)) {
            sqlFile = Path.of("ai-tdc/ai-tdc-backend/src/main/resources/sql/ai-tdc-postgres.sql");
        }
        if (!Files.exists(sqlFile)) {
            sqlFile = Path.of("src/main/resources/sql/ai-tdc-postgres.sql");
        }
        String sql = Files.readString(sqlFile);

        System.out.println("[InitPg] 连接: " + url);
        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement stmt = conn.createStatement()) {

            System.out.println("[InitPg] 连接成功，开始执行 SQL...");

            // 按分号分割并逐条执行
            StringBuilder current = new StringBuilder();
            boolean inComment = false;
            for (String line : sql.split("\n")) {
                String trimmed = line.trim();
                // 跳过空行和注释行
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                current.append(line).append("\n");
                // 简单按分号分割
                if (trimmed.endsWith(";")) {
                    String statement = current.toString().trim();
                    if (!statement.isEmpty()) {
                        System.out.println("[InitPg] 执行: " + statement.substring(0, Math.min(80, statement.length())) + "...");
                        stmt.execute(statement);
                    }
                    current = new StringBuilder();
                }
            }

            System.out.println("[InitPg] 全部 SQL 执行完成！");

            // 验证表
            var rs = stmt.executeQuery(
                "SELECT tablename FROM pg_tables WHERE schemaname='public' ORDER BY tablename");
            System.out.println("[InitPg] 已创建的表:");
            while (rs.next()) {
                System.out.println("  - " + rs.getString("tablename"));
            }

            // 验证扩展
            rs = stmt.executeQuery("SELECT extname FROM pg_extension WHERE extname='vector'");
            if (rs.next()) {
                System.out.println("[InitPg] pgvector 扩展已安装: " + rs.getString("extname"));
            }

            // 验证索引
            rs = stmt.executeQuery(
                "SELECT indexname FROM pg_indexes WHERE schemaname='public' ORDER BY indexname");
            System.out.println("[InitPg] 已创建的索引:");
            while (rs.next()) {
                System.out.println("  - " + rs.getString("indexname"));
            }
        }
    }
}
