package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class PgVectorStore {

    private static final Logger log = LoggerFactory.getLogger(PgVectorStore.class);

    /** 多值 INSERT 前缀：入库列顺序与 appendRow 的占位符一一对应。 */
    private static final String INSERT_PREFIX =
        "INSERT INTO ai_td_rag_document "
            + "(content, source, chunk_index, embedding, kb_id, owner_id, file_name, heading, start_offset, end_offset) "
            + "VALUES ";

    private final JdbcTemplate jdbcTemplate;

    public PgVectorStore(@Qualifier("aiTdcDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    /**
     * 启动时执行 RAG 分块升级 SQL：补 heading / start_offset / end_offset 字段。
     *
     * <p>用 IF NOT EXISTS 保证幂等，老数据这些字段为默认值（空串/0），不影响检索。</p>
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE ai_td_rag_document "
                    + "ADD COLUMN IF NOT EXISTS heading VARCHAR(500) DEFAULT '', "
                    + "ADD COLUMN IF NOT EXISTS start_offset INTEGER DEFAULT 0, "
                    + "ADD COLUMN IF NOT EXISTS end_offset INTEGER DEFAULT 0"
            );
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_rag_kb_file_chunk "
                    + "ON ai_td_rag_document(kb_id, file_name, chunk_index)"
            );
            log.info("[PgVectorStore] RAG 分块字段升级完成（heading/start_offset/end_offset）");
        } catch (Exception e) {
            log.warn("[PgVectorStore] RAG 分块字段升级失败(可忽略,字段可能已存在): {}", e.getMessage());
        }
    }

    public void add(TextDocument document, Long kbId, Integer ownerId, String fileName) {
        if (document == null || document.embedding() == null) {
            return;
        }
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>(10);
        appendRow(sql, params, document, kbId, ownerId, fileName, 0);
        jdbcTemplate.update(sql.toString(), params.toArray());
    }

    /**
     * 批量入库：单条多值 INSERT 按批提交，替代逐条往返，降低上传大文档的写放大。
     */
    public void addAll(List<TextDocument> documents, Long kbId, Integer ownerId, String fileName) {
        if (documents == null || documents.isEmpty()) {
            return;
        }
        int batchSize = 500;
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>(batchSize * 10);
        // 行计数必须是"批内计数"：appendRow 用 row > 0 判断是否补 INSERT_PREFIX，
        // 若跨批累加，第二批首行 row=500 > 0 不会补 INSERT 头，SQL 以 ", (" 开头直接语法错误
        int rowInBatch = 0;
        for (TextDocument d : documents) {
            appendRow(sql, params, d, kbId, ownerId, fileName, rowInBatch++);
            if (rowInBatch == batchSize) {
                jdbcTemplate.update(sql.toString(), params.toArray());
                sql.setLength(0);
                params.clear();
                rowInBatch = 0;
            }
        }
        if (!params.isEmpty()) {
            jdbcTemplate.update(sql.toString(), params.toArray());
        }
    }

    /** 把一条文档追加为多值 INSERT 的一行，参数按占位符顺序依次入列。row>0 时追加,否则补 INSERT 头。 */
    private void appendRow(StringBuilder sql, List<Object> params, TextDocument d,
                           Long kbId, Integer ownerId, String fileName, int row) {
        if (row > 0) {
            sql.append(", ");
        } else {
            sql.append(INSERT_PREFIX);
        }
        sql.append("(?, ?, ?, ?::vector, ?, ?, ?, ?, ?, ?)");
        Map<String, String> meta = d.metadata() == null ? Map.of() : d.metadata();
        params.add(d.content());
        params.add(meta.getOrDefault("source", "unknown"));
        // chunk_index/start_offset/end_offset 为 INTEGER 列:必须传数值类型,
        // 传 String 会被 PG 拒绝(varchar→integer 无隐式转换,报 bad SQL grammar)
        params.add(safeInt(meta.getOrDefault("chunk_index", "0")));
        params.add(toPgVector(d.embedding()));
        params.add(kbId);
        params.add(ownerId);
        params.add(fileName);
        params.add(meta.getOrDefault("heading", ""));
        params.add(safeInt(meta.getOrDefault("start_offset", "0")));
        params.add(safeInt(meta.getOrDefault("end_offset", "0")));
    }

    public void addAll(List<TextDocument> documents) {
        if (documents == null) return;
        for (TextDocument d : documents) addLegacy(d);
    }

    private void addLegacy(TextDocument document) {
        if (document == null || document.embedding() == null) return;
        String source = document.metadata() != null
            ? document.metadata().getOrDefault("source", "unknown") : "unknown";
        String chunkIndexStr = document.metadata() != null
            ? document.metadata().getOrDefault("chunk_index", "0") : "0";
        int chunkIndex = safeInt(chunkIndexStr);
        jdbcTemplate.update(
            "INSERT INTO ai_td_rag_document (content, source, chunk_index, embedding) "
                + "VALUES (?, ?, ?, ?::vector)",
            document.content(), source, chunkIndex, toPgVector(document.embedding())
        );
    }

    public List<TextDocument> search(float[] queryEmbedding, int topK, List<Long> kbIds) {
        if (queryEmbedding == null) return List.of();
        if (kbIds == null || kbIds.isEmpty()) {
            return search(queryEmbedding, topK);
        }
        // 检索入口日志：确认新构建生效 + kbIds/参数个数正确（排障用）
        log.info("[PgVectorStore] 向量检索(带知识库过滤): kbIds={}, topK={}, 参数个数={}",
            kbIds, topK, kbIds.size() + 3);
        String placeholders = String.join(",", kbIds.stream().map(id -> "?").toArray(String[]::new));
        String qv = toPgVector(queryEmbedding);
        // 占位符实际顺序：SELECT 的 query vector → WHERE 的 kbIds → ORDER BY 的 query vector → LIMIT 的 topK
        // 直接按该顺序传参，避免 Long 类型的 kbId 被当作向量占位符导致 "cannot cast bigint to vector"
        List<Object> params = new ArrayList<>(kbIds.size() + 3);
        params.add(qv);
        params.addAll(kbIds);
        params.add(qv);
        params.add(topK);
        // embedding 列可能是 text 类型(建表时 pgvector 未安装),需显式 cast 为 vector
        // 同时 select 距离 distance 写入 metadata,供上层用作 score/轨迹
        // heading/start_offset/end_offset 也带出来,便于在事件流里完整记录命中 chunk 的位置
        return jdbcTemplate.query(
            "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "WHERE kb_id IN (" + placeholders + ") "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT ?",
            (rs, rowNum) -> TextDocument.of(
                rs.getString("content"),
                java.util.Map.of(
                    "source", nz(rs.getString("source")),
                    "chunk_index", String.valueOf(rs.getInt("chunk_index")),
                    "file_name", nz(rs.getString("file_name")),
                    "heading", nz(rs.getString("heading")),
                    "start_offset", String.valueOf(rs.getInt("start_offset")),
                    "end_offset", String.valueOf(rs.getInt("end_offset")),
                    "distance", String.valueOf(rs.getDouble("distance"))
                )
            ),
            params.toArray()
        );
    }

    public List<TextDocument> search(float[] queryEmbedding, int topK) {
        if (queryEmbedding == null) return List.of();
        // embedding 列可能是 text 类型(建表时 pgvector 未安装),需显式 cast 为 vector
        return jdbcTemplate.query(
            "SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset, "
                + "embedding::vector <=> ?::vector AS distance FROM ai_td_rag_document "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT ?",
            (rs, rowNum) -> TextDocument.of(
                rs.getString("content"),
                java.util.Map.of(
                    "source", nz(rs.getString("source")),
                    "chunk_index", String.valueOf(rs.getInt("chunk_index")),
                    "file_name", nz(rs.getString("file_name")),
                    "heading", nz(rs.getString("heading")),
                    "start_offset", String.valueOf(rs.getInt("start_offset")),
                    "end_offset", String.valueOf(rs.getInt("end_offset")),
                    "distance", String.valueOf(rs.getDouble("distance"))
                )
            ),
            toPgVector(queryEmbedding), toPgVector(queryEmbedding), topK
        );
    }

    public long size(List<Long> kbIds) {
        if (kbIds == null || kbIds.isEmpty()) return size();
        String placeholders = String.join(",", kbIds.stream().map(id -> "?").toArray(String[]::new));
        Long c = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM ai_td_rag_document WHERE kb_id IN (" + placeholders + ")",
            Long.class, kbIds.toArray()
        );
        return c == null ? 0 : c;
    }

    public long size() {
        Long c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_td_rag_document", Long.class);
        return c == null ? 0 : c;
    }

    public void clear() {
        jdbcTemplate.update("TRUNCATE TABLE ai_td_rag_document");
    }

    public void clearByKbId(Long kbId) {
        jdbcTemplate.update("DELETE FROM ai_td_rag_document WHERE kb_id = ?", kbId);
    }

    /** 按知识库 + 文件名删除分块（文件名可能落在 file_name 或 source 列，与读取口径一致用 COALESCE） */
    public void deleteByKbAndFileName(Long kbId, String fileName) {
        jdbcTemplate.update(
            "DELETE FROM ai_td_rag_document WHERE kb_id = ? AND COALESCE(file_name, source) = ?",
            kbId, fileName);
    }

    public void deleteById(Long id) {
        jdbcTemplate.update("DELETE FROM ai_td_rag_document WHERE id = ?", id);
    }

    private String toPgVector(float[] embedding) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) sb.append(",");
            sb.append(embedding[i]);
        }
        sb.append("]");
        return sb.toString();
    }

    private int safeInt(String s) {
        try { return Integer.parseInt(s); } catch (Exception e) { return 0; }
    }

    private String nz(String s) { return s == null ? "" : s; }
}

