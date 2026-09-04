import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.*;
import java.util.Properties;

/**
 * 量化验证：query「考勤和休假是什么样的」在 45 块中的向量距离排名，
 * 确认考勤时间块（chunk 14）到底排第几、为何进不了 top4。
 */
public class RankProbe {
    public static void main(String[] args) throws Exception {
        String query = "考勤和休假是什么样的";
        String apiKey = "sk-api-ZZOBH9_kP3w5L9t8JrSeJ9KUYxH59WtHRm9Lq7TNuIOzZckGgLJaCMdingb21lHYY808jISANrxjVMDW8RZ0BeIFpeEBHN437ZPxixZVrv_T-nT5hJLHDmw";

        // 1. 调用 MiniMax embedding API（与后端 MiniMaxEmbeddingModel 相同：texts + type=query）
        String body = "{\"model\":\"embo-01\",\"texts\":[\"" + query + "\"],\"type\":\"query\"}";
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.minimaxi.com/v1/embeddings"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + apiKey)
            .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> resp = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
        String json = resp.body();
        System.out.println("API status=" + resp.statusCode() + ", body head: "
            + json.substring(0, Math.min(300, json.length())));
        // 提取 vectors[0]：定位 "vectors" 后的 "[["，内层才是第一个向量
        int vs = json.indexOf("[[", json.indexOf("\"vectors\""));
        if (vs < 0) {
            System.out.println("响应中无 vectors 字段，退出");
            return;
        }
        int s = vs + 2; // 跳过 "[["，内层数组内容从这里开始
        int e = json.indexOf("]", s);
        String[] parts = json.substring(s, e).split(",");
        System.out.println("embedding dims=" + parts.length);
        StringBuilder qv = new StringBuilder("[");
        for (String p : parts) qv.append(p.trim()).append(',');
        qv.setLength(qv.length() - 1); qv.append(']');

        // 2. pgvector 距离排名：列出与 query 距离最近的前 12 块
        String url = "jdbc:postgresql://192.168.11.128:5432/ai_tdc?stringtype=unspecified";
        Properties p = new Properties();
        p.setProperty("user", "admin");
        p.setProperty("password", "REDACTED_PG_PASSWORD");
        try (Connection c = DriverManager.getConnection(url, p)) {
            String sql = "SELECT chunk_index, heading, "
                + "ROUND((embedding::vector <=> ?::vector)::numeric, 4) AS dist, "
                + "LEFT(regexp_replace(content, '\\s+', ' ', 'g'), 60) AS preview "
                + "FROM ai_td_rag_document "
                + "WHERE kb_id=1 AND file_name='handbook-rechunk.txt' "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT 12";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, qv.toString());
                ps.setString(2, qv.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    int rank = 0;
                    while (rs.next()) {
                        rank++;
                        String mark = rs.getInt("chunk_index") == 14 ? " <== 考勤时间块" : "";
                        System.out.printf("#%d chunk=%d dist=%s preview=%s%s%n",
                            rank, rs.getInt("chunk_index"), rs.getString("dist"), rs.getString("preview"), mark);
                    }
                }
            }
        }
    }
}
