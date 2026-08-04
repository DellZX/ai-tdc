package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class PgVectorStore {

    private final JdbcTemplate jdbcTemplate;

    public PgVectorStore(@Qualifier("aiTdcDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    public void add(TextDocument document, Long kbId, Integer ownerId, String fileName) {
        if (document == null || document.embedding() == null) {
            return;
        }
        String source = document.metadata() != null
            ? document.metadata().getOrDefault("source", "unknown") : "unknown";
        String chunkIndexStr = document.metadata() != null
            ? document.metadata().getOrDefault("chunk_index", "0") : "0";
        int chunkIndex = safeInt(chunkIndexStr);
        jdbcTemplate.update(
            "INSERT INTO ai_td_rag_document (content, source, chunk_index, embedding, kb_id, owner_id, file_name) "
                + "VALUES (?, ?, ?, ?::vector, ?, ?, ?)",
            document.content(), source, chunkIndex, toPgVector(document.embedding()), kbId, ownerId, fileName
        );
    }

    public void addAll(List<TextDocument> documents, Long kbId, Integer ownerId, String fileName) {
        if (documents == null) return;
        for (TextDocument d : documents) add(d, kbId, ownerId, fileName);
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
        String placeholders = String.join(",", kbIds.stream().map(id -> "?").toArray(String[]::new));
        List<Object> params = new ArrayList<>();
        params.addAll(kbIds);
        params.add(toPgVector(queryEmbedding));
        params.add(topK);
        // embedding 列可能是 text 类型(建表时 pgvector 未安装),需显式 cast 为 vector
        return jdbcTemplate.query(
            "SELECT content, source, chunk_index, file_name FROM ai_td_rag_document "
                + "WHERE kb_id IN (" + placeholders + ") "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT ?::int",
            (rs, rowNum) -> TextDocument.of(
                rs.getString("content"),
                java.util.Map.of(
                    "source", nz(rs.getString("source")),
                    "chunk_index", String.valueOf(rs.getInt("chunk_index")),
                    "file_name", nz(rs.getString("file_name"))
                )
            ),
            params.toArray()
        );
    }

    public List<TextDocument> search(float[] queryEmbedding, int topK) {
        if (queryEmbedding == null) return List.of();
        // embedding 列可能是 text 类型(建表时 pgvector 未安装),需显式 cast 为 vector
        return jdbcTemplate.query(
            "SELECT content, source, chunk_index, file_name FROM ai_td_rag_document "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT ?::int",
            (rs, rowNum) -> TextDocument.of(
                rs.getString("content"),
                java.util.Map.of(
                    "source", nz(rs.getString("source")),
                    "chunk_index", String.valueOf(rs.getInt("chunk_index")),
                    "file_name", nz(rs.getString("file_name"))
                )
            ),
            toPgVector(queryEmbedding), topK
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
