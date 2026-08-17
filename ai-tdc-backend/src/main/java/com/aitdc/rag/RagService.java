package com.aitdc.rag;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.aitdc.mapper.KbMapper;
import com.aitdc.mapper.RagDocumentMapper;
import com.aitdc.model.Kb;
import com.aitdc.model.RagDocument;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

@Service
@ConditionalOnProperty(name = "ai.tdc.eval.offline", havingValue = "false", matchIfMissing = true)
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);
    private static final int CHUNK_SIZE = 500;
    private static final int DEFAULT_TOP_K = 4;

    private final EmbeddingModel embeddingModel;
    private final PgVectorStore vectorStore;
    private final ChatClient chatClient;
    private final KbMapper kbMapper;
    private final RagDocumentMapper docMapper;
    private final JdbcTemplate aiTdcJdbc;

    public RagService(EmbeddingModel embeddingModel,
                      PgVectorStore vectorStore,
                      ChatClient chatClient,
                      KbMapper kbMapper,
                      RagDocumentMapper docMapper,
                      @org.springframework.beans.factory.annotation.Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbc) {
        this.embeddingModel = embeddingModel;
        this.vectorStore = vectorStore;
        this.chatClient = chatClient;
        this.kbMapper = kbMapper;
        this.docMapper = docMapper;
        this.aiTdcJdbc = aiTdcJdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        Schedulers.boundedElastic().schedule(() -> {
            try {
                initSeedKnowledgeBases();
            } catch (Exception e) {
                log.warn("[RAG] 种子知识库初始化调度失败", e);
            }
        });
    }

    private void initSeedKnowledgeBases() {
        try {
            Long enterpriseKbId = ensureKbExists("企业知识库", "太合音乐集团官方知识手册（公司介绍、组织架构、TDC 使用指南、版权术语、业务 FAQ 等）", "public", 0, "📚", 1);
            Long exampleKbId = ensureKbExists("知识库示例", "上传知识库文档的最佳实践示例（供业务同学参考格式）", "public", 0, "💡", 1);
            seedKbIfEmpty(enterpriseKbId, "seed/enterprise-handbook.md", "enterprise-handbook.md");
            seedKbIfEmpty(exampleKbId, "seed/knowledge-example.md", "knowledge-example.md");
            log.info("[RAG] 种子知识库检查/初始化完成, enterpriseKbId={}, exampleKbId={}", enterpriseKbId, exampleKbId);
        } catch (Exception e) {
            log.warn("[RAG] 种子知识库初始化失败(可忽略,不影响启动)", e);
        }
    }

    private Long ensureKbExists(String name, String description, String scope, int ownerId, String icon, int isSeed) {
        List<Kb> existing = "public".equals(scope) ? kbMapper.selectPublic() : kbMapper.selectByOwner(ownerId);
        for (Kb k : existing) {
            if (name.equals(k.getName())) {
                return k.getId();
            }
        }
        Kb kb = new Kb();
        kb.setName(name);
        kb.setDescription(description);
        kb.setScope(scope);
        kb.setOwnerId(ownerId);
        kb.setIcon(icon);
        kb.setIsSeed(isSeed);
        kb.setIsDeleted(0);
        kbMapper.insert(kb);
        return kb.getId();
    }

    private void seedKbIfEmpty(Long kbId, String classpath, String filename) {
        Long count = docMapper.countByKbId(kbId);
        if (count != null && count > 0) return;
        try {
            ClassPathResource res = new ClassPathResource(classpath);
            if (!res.exists()) {
                log.warn("[RAG] 种子文件不存在: {}", classpath);
                return;
            }
            String content;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(res.getInputStream(), StandardCharsets.UTF_8))) {
                content = reader.lines().collect(Collectors.joining("\n"));
            }
            uploadTextToKb(kbId, 0, content, filename);
            log.info("[RAG] 已初始化种子知识库: kbId={}, file={}", kbId, filename);
        } catch (Exception e) {
            log.warn("[RAG] 种子文件灌库失败: {}", classpath, e);
        }
    }

    // ======================== KB CRUD ========================

    public Kb createKb(String name, String description, String scope, int ownerId, String icon) {
        Kb kb = new Kb();
        kb.setName(name);
        kb.setDescription(description);
        kb.setScope(scope);
        kb.setOwnerId(ownerId);
        kb.setIcon(icon);
        kb.setIsSeed(0);
        kb.setIsDeleted(0);
        kbMapper.insert(kb);
        return kb;
    }

    public List<Kb> listAvailableKbs(Integer ownerId) {
        if (ownerId == null || ownerId <= 0) {
            return kbMapper.selectPublic();
        }
        return kbMapper.selectAvailableForUser(ownerId);
    }

    public Kb getKb(Long kbId) {
        return kbMapper.selectById(kbId);
    }

    public boolean renameKb(Long kbId, String name, String description, int ownerId) {
        return kbMapper.updateName(kbId, name, description) > 0;
    }

    @Transactional
    public boolean deleteKb(Long kbId, int ownerId) {
        Kb kb = kbMapper.selectById(kbId);
        if (kb == null) return false;
        if (kb.getIsSeed() != null && kb.getIsSeed() == 1) return false;
        if (kb.getOwnerId() != null && kb.getOwnerId() != ownerId && ownerId != 0) return false;
        docMapper.deleteByKbId(kbId);
        kbMapper.softDelete(kbId, ownerId);
        return true;
    }

    // ======================== Document ========================

    public String uploadDocumentToKb(Long kbId, int ownerId, MultipartFile file) throws Exception {
        String filename = file.getOriginalFilename();
        String content;
        String lname = filename == null ? "" : filename.toLowerCase();
        if (lname.endsWith(".pdf")) {
            // PDF 解析失败时返回空字符串，由 splitText 兜底提示
            content = PdfTextExtractor.extract(file.getInputStream());
            if (content == null || content.isBlank()) {
                return "PDF 文本提取失败（可能是扫描件或加密 PDF），请上传 TXT/Markdown 版本";
            }
        } else {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
                content = reader.lines().collect(Collectors.joining("\n"));
            }
        }
        return uploadTextToKb(kbId, ownerId, content, filename);
    }

    public String uploadTextToKb(Long kbId, int ownerId, String content, String filename) {
        if (kbId == null) {
            return uploadText(content, filename);
        }
        Kb kb = kbMapper.selectById(kbId);
        if (kb == null) {
            throw new IllegalArgumentException("知识库不存在");
        }
        int effOwner = ownerId;
        if (kb.getOwnerId() != null && kb.getOwnerId() > 0) {
            effOwner = kb.getOwnerId();
        }
        List<String> chunks = splitText(content);
        if (chunks.isEmpty()) {
            return "文件内容为空,未入库";
        }
        List<TextDocument> docs = new ArrayList<>();
        List<float[]> embeddings = embeddingModel.embed(chunks);
        for (int i = 0; i < chunks.size(); i++) {
            docs.add(TextDocument.of(
                chunks.get(i),
                Map.of("source", filename != null ? filename : "unknown", "chunk_index", String.valueOf(i))
            ).withEmbedding(embeddings.get(i)));
        }
        vectorStore.addAll(docs, kbId, effOwner, filename);
        return "已上传 " + chunks.size() + " 个文本块到知识库「" + kb.getName() + "」";
    }

    public List<Map<String, Object>> listKbDocuments(Long kbId) {
        // 直接使用聚合查询返回元信息:filename/chunkCount/totalChars/updatedAt
        List<Map<String, Object>> rows = docMapper.listDocMetaByKbId(kbId);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            String filename = row.get("filename") == null ? "未命名" : String.valueOf(row.get("filename"));
            // PostgreSQL 把别名折叠为小写,MyBatis 返回的 Map key 为下划线命名
            int chunkCount = toInt(row.get("chunk_count"));
            long totalChars = toLong(row.get("total_chars"));
            String updatedAt = row.get("updated_at") == null ? null : String.valueOf(row.get("updated_at"));
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("filename", filename);
            dto.put("chunk_count", chunkCount);
            dto.put("total_chars", totalChars);
            dto.put("updated_at", updatedAt);
            result.add(dto);
        }
        return result;
    }

    public long countKbDocuments(Long kbId) {
        return docMapper.countByKbId(kbId);
    }

    /**
     * 按文件名拼接文档全文:把该文件所有分块按 chunk_index 顺序用空行连接
     * 用于前端查看文档内容 / 下载
     */
    public Map<String, Object> getDocContent(Long kbId, String fileName) {
        List<RagDocument> chunks = docMapper.selectByKbIdAndFileName(kbId, fileName);
        if (chunks == null || chunks.isEmpty()) {
            return Map.of("filename", fileName, "content", "", "chunk_count", 0);
        }
        // 按 chunk_index 已经在 SQL 中排好序,直接拼接
        StringBuilder sb = new StringBuilder();
        for (RagDocument d : chunks) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(d.getContent() == null ? "" : d.getContent());
        }
        return Map.of(
            "filename", fileName,
            "content", sb.toString(),
            "chunk_count", chunks.size()
        );
    }

    /**
     * 删除指定文件名的所有分块
     */
    public int deleteDocByFileName(Long kbId, String fileName) {
        return docMapper.deleteByKbIdAndFileName(kbId, fileName);
    }

    private static int toInt(Object v) {
        if (v == null) return 0;
        if (v instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(v)); } catch (Exception e) { return 0; }
    }

    private static long toLong(Object v) {
        if (v == null) return 0L;
        if (v instanceof Number n) return n.longValue();
        try { return Long.parseLong(String.valueOf(v)); } catch (Exception e) { return 0L; }
    }

    // ======================== Retrieve & Chat ========================

    public String retrieveContext(String query, int topK, List<Long> kbIds) {
        // 对标大厂容错原则:embedding/向量检索失败时降级为空上下文,不影响主对话流程
        // (OpenAI Assistants file_search / Anthropic retrieval 失败时同样降级为普通对话)
        float[] q;
        try {
            q = embeddingModel.embed(query);
        } catch (Exception e) {
            log.warn("Embedding 调用失败,降级为无上下文检索: {}", e.getMessage());
            return "";
        }
        List<TextDocument> results;
        try {
            if (kbIds == null || kbIds.isEmpty()) {
                results = vectorStore.search(q, topK);
            } else {
                results = vectorStore.search(q, topK, kbIds);
            }
        } catch (Exception e) {
            // 打印完整堆栈,便于定位 SQL 语法/索引缺失等问题
            log.warn("向量检索失败,降级为无上下文", e);
            return "";
        }
        if (results.isEmpty()) {
            log.info("[RAG] 向量检索命中 0 条, query={}", query);
            return "";
        }
        // 打印命中条数与每条片段前 80 字,便于验证检索质量
        log.info("[RAG] 向量检索命中 {} 条, query={}", results.size(), query);
        for (int i = 0; i < results.size(); i++) {
            TextDocument d = results.get(i);
            String src = d.metadata() == null ? "" : d.metadata().getOrDefault("file_name", d.metadata().getOrDefault("source", ""));
            String preview = d.content() == null ? "" : d.content().substring(0, Math.min(80, d.content().length())).replaceAll("\\s+", " ");
            log.info("[RAG] #{} 来源={} 片段={}", i + 1, src, preview);
        }
        return results.stream()
            .map(d -> {
                String src = d.metadata() == null ? "" : d.metadata().getOrDefault("file_name", d.metadata().getOrDefault("source", ""));
                return "【来源:" + (src == null ? "" : src) + "】\n" + d.content();
            })
            .collect(Collectors.joining("\n\n---\n\n"));
    }

    public String retrieveContext(String query, int topK) {
        return retrieveContext(query, topK, null);
    }

    public Flux<String> ragChat(String query, List<Long> kbIds) {
        String context = retrieveContext(query, DEFAULT_TOP_K, kbIds);
        String augmentedPrompt = context.isEmpty()
            ? query
            : "请基于以下参考文档回答问题,优先引用参考文档中的内容。如果参考文档中没有相关信息,再结合你的知识回答。\n\n"
                + "【参考文档】\n" + context + "\n\n【问题】" + query;
        return chatClient.prompt().user(augmentedPrompt).stream().content();
    }

    public Flux<String> ragChat(String query) {
        return ragChat(query, null);
    }

    // ======================== Legacy (兼容旧接口) ========================

    public String uploadDocument(MultipartFile file) throws Exception {
        return uploadDocumentToKb(null, 0, file);
    }

    public String uploadText(String content, String filename) {
        List<String> chunks = splitText(content);
        List<float[]> embeddings = embeddingModel.embed(chunks);
        List<TextDocument> documents = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            documents.add(TextDocument.of(
                chunks.get(i),
                Map.of("source", filename != null ? filename : "unknown", "chunk_index", String.valueOf(i))
            ).withEmbedding(embeddings.get(i)));
        }
        vectorStore.addAll(documents);
        return "已上传 " + chunks.size() + " 个文本块(来源:" + filename + "),总计:" + vectorStore.size();
    }

    public Map<String, Object> getStatus() {
        return Map.of(
            "document_count", vectorStore.size(),
            "embedding_dimensions", embeddingModel.dimensions()
        );
    }

    public Map<String, Object> getStatusForUser(Integer ownerId) {
        List<Kb> kbs = listAvailableKbs(ownerId);
        long total = 0;
        List<Long> ids = new ArrayList<>();
        for (Kb k : kbs) { ids.add(k.getId()); }
        if (!ids.isEmpty()) total = vectorStore.size(ids);
        return Map.of(
            "kb_count", kbs.size(),
            "document_count", total,
            "embedding_dimensions", embeddingModel.dimensions()
        );
    }

    public String clear() {
        long count = vectorStore.size();
        vectorStore.clear();
        return "已清空 " + count + " 条文档记录";
    }

    // ======================== Chunking ========================

    private List<String> splitText(String text) {
        if (text == null || text.isBlank()) return List.of();
        String[] paragraphs = text.split("\n\n");
        List<String> chunks = new ArrayList<>();
        for (String para : paragraphs) {
            String trimmed = para.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.length() <= CHUNK_SIZE) {
                chunks.add(trimmed);
            } else {
                chunks.addAll(splitLongParagraph(trimmed));
            }
        }
        return chunks;
    }

    private List<String> splitLongParagraph(String paragraph) {
        String[] sentences = paragraph.split("(?<=[。.!?！？\\n])\\s*");
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String sentence : sentences) {
            if (current.length() + sentence.length() > CHUNK_SIZE && current.length() > 0) {
                chunks.add(current.toString().trim());
                current = new StringBuilder(sentence);
            } else {
                current.append(sentence);
            }
        }
        if (current.length() > 0) chunks.add(current.toString().trim());
        return chunks;
    }
}
