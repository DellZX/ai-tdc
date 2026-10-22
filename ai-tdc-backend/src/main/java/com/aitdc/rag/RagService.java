package com.aitdc.rag;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.aitdc.dto.EmbeddedImage;
import com.aitdc.mapper.KbMapper;
import com.aitdc.mapper.RagDocumentMapper;
import com.aitdc.model.Kb;
import com.aitdc.model.RagDocument;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.service.permission.DeptGroupService;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

@Service
@ConditionalOnProperty(name = "ai.tdc.eval.offline", havingValue = "false", matchIfMissing = true)
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);
    /**
     * 默认召回条数。
     *
     * <p>4 条对单主题查询够用，但"考勤和休假"这类双主题查询会把 topK 名额
     * 全部让给语义更强的一个主题（休假块距离普遍更近），另一个主题的关键块
     * （考勤时间条款）以 0.01 的距离差被挤出（实测排名第 5）。
     * 提升到 6 后两个主题的核心块都能进入上下文，且总长度可控（约 2800 字符）。</p>
     */
    private static final int DEFAULT_TOP_K = 6;

    /** 预召回放大倍数：先召回更多，再按来源去重后截断回 topK，避免 topK 被同一文档近邻分块占满。 */
    private static final int RECALL_MULTIPLIER = 3;

    /**
     * 同一“来源文件 + 标题”在最终上下文中最多保留的块数，保证召回来源多样。
     *
     * <p>注意：PDF 转文本的分块 heading 常为空，此时同一文档所有分块共享同一个 key，
     * 限流过严会导致单一知识库场景只能召回 2 块（如员工手册考勤各小节被挤掉），
     * 因此放宽为与 topK 一致，保证单一文档也能召回足量小节。</p>
     */
    private static final int MAX_CHUNKS_PER_SOURCE = 4;

    /** 单次批量 embedding 的最大文本条数,防止大文档一次请求超长/超时。 */
    private static final int EMBEDDING_BATCH_SIZE = 128;

    /** 图片占位符正则：{@code 【图N】}，N 为 1 起始全局序号（解析层产出，与 imageSink 序号一一对应）。 */
    private static final Pattern IMAGE_PLACEHOLDER = Pattern.compile("【图(\\d+)】");

    private final EmbeddingModel embeddingModel;
    private final PgVectorStore vectorStore;
    private final ChatClient chatClient;
    private final KbMapper kbMapper;
    private final RagDocumentMapper docMapper;
    private final JdbcTemplate aiTdcJdbc;
    private final RagChunkProperties chunkProperties;
    private final MarkdownChunker chunker;
    private final CurrentUserService currentUserService;
    private final DeptGroupService deptGroupService;

    /** 图片转写服务提供器：enabled=false 时不注册该 Bean，此处用 ObjectProvider 兜底 */
    private final ObjectProvider<ImageUnderstandingService> imageUnderstandingProvider;

    /** 繁体→简体归一化唯一入口（导入/查询/重索引三侧共用，对简体幂等） */
    private final ChineseTextNormalizer chineseTextNormalizer;

    /** PDF 页面 VLM 兜底开关：开启后扫描页/疑似无线表格页整页渲染送 VLM 转写 */
    private final boolean pdfVlmFallbackEnabled;

    /** 单文档 VLM 兜底页数上限，防止 VLM 成本失控 */
    private final int pdfVlmFallbackMaxPages;

    /** ai_td_kb 新列惰性补列是否已确认（避免每次请求重复执行 ALTER） */
    private volatile boolean kbSchemaChecked = false;

    public RagService(EmbeddingModel embeddingModel,
                      PgVectorStore vectorStore,
                      ChatClient chatClient,
                      KbMapper kbMapper,
                      RagDocumentMapper docMapper,
                      @org.springframework.beans.factory.annotation.Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbc,
                      RagChunkProperties chunkProperties,
                      CurrentUserService currentUserService,
                      DeptGroupService deptGroupService,
                      ObjectProvider<ImageUnderstandingService> imageUnderstandingProvider,
                      ChineseTextNormalizer chineseTextNormalizer,
                      @org.springframework.beans.factory.annotation.Value("${ai.tdc.rag.pdf-table.vlm-fallback.enabled:false}") boolean pdfVlmFallbackEnabled,
                      @org.springframework.beans.factory.annotation.Value("${ai.tdc.rag.pdf-table.vlm-fallback.max-pages:10}") int pdfVlmFallbackMaxPages) {
        this.embeddingModel = embeddingModel;
        this.vectorStore = vectorStore;
        this.chatClient = chatClient;
        this.kbMapper = kbMapper;
        this.docMapper = docMapper;
        this.aiTdcJdbc = aiTdcJdbc;
        this.chunkProperties = chunkProperties;
        this.chunker = new MarkdownChunker(chunkProperties);
        this.currentUserService = currentUserService;
        this.deptGroupService = deptGroupService;
        this.imageUnderstandingProvider = imageUnderstandingProvider;
        this.chineseTextNormalizer = chineseTextNormalizer;
        this.pdfVlmFallbackEnabled = pdfVlmFallbackEnabled;
        this.pdfVlmFallbackMaxPages = pdfVlmFallbackMaxPages;
        log.info("[RAG] Chunker 初始化: chunkSize={}, overlap={}, headingAware={}, maxSize={}",
            chunkProperties.getSize(), chunkProperties.getOverlap(),
            chunkProperties.isHeadingAware(), chunkProperties.getMaxSize());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        Schedulers.boundedElastic().schedule(() -> {
            try {
                ensureKbSchemaColumns();
                initSeedKnowledgeBases();
            } catch (Exception e) {
                log.warn("[RAG] 种子知识库初始化调度失败", e);
            }
        });
    }

    /**
     * ai_td_kb 惰性补列：老库不含 dept_group_id / kb_type，用 ADD COLUMN IF NOT EXISTS 幂等补齐。
     * 失败只告警不抛异常，避免阻塞启动/请求（此时旧查询会因列缺失报错，需人工检查 PG）。
     */
    private void ensureKbSchemaColumns() {
        if (kbSchemaChecked) return;
        synchronized (this) {
            if (kbSchemaChecked) return;
            try {
                aiTdcJdbc.execute("ALTER TABLE ai_td_kb ADD COLUMN IF NOT EXISTS dept_group_id BIGINT DEFAULT NULL");
                aiTdcJdbc.execute("ALTER TABLE ai_td_kb ADD COLUMN IF NOT EXISTS kb_type VARCHAR(20) NOT NULL DEFAULT 'normal'");
                kbSchemaChecked = true;
                log.info("[RAG] ai_td_kb 列结构确认/补齐完成");
            } catch (Exception e) {
                log.warn("[RAG] ai_td_kb 补列失败(库权限或连接异常),知识库查询可能报错", e);
            }
        }
    }

    private void initSeedKnowledgeBases() {
        try {
            Long enterpriseKbId = ensureKbExists("企业知识库", "太合音乐集团官方知识手册（公司介绍、组织架构、TDC 使用指南、版权术语、业务 FAQ 等）", "public", 0, "📚", 1, "normal");
            Long exampleKbId = ensureKbExists("知识库示例", "上传知识库文档的最佳实践示例（供业务同学参考格式）", "public", 0, "💡", 1, "example");
            seedKbIfEmpty(enterpriseKbId, "seed/enterprise-handbook.md", "enterprise-handbook.md");
            seedKbIfEmpty(exampleKbId, "seed/knowledge-example.md", "knowledge-example.md");
            log.info("[RAG] 种子知识库检查/初始化完成, enterpriseKbId={}, exampleKbId={}", enterpriseKbId, exampleKbId);
        } catch (Exception e) {
            log.warn("[RAG] 种子知识库初始化失败(可忽略,不影响启动)", e);
        }
    }

    private Long ensureKbExists(String name, String description, String scope, int ownerId, String icon, int isSeed, String kbType) {
        List<Kb> existing = "public".equals(scope) ? kbMapper.selectPublic() : kbMapper.selectByOwner(ownerId);
        for (Kb k : existing) {
            if (name.equals(k.getName())) {
                // 存量示例库自愈：kb_type 仍为 normal 时修正为 example，保证检索剔除口径生效
                if ("example".equals(kbType) && !"example".equals(k.getKbType())) {
                    kbMapper.updateKbType(k.getId(), "example");
                }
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
        kb.setKbType(kbType);
        kbMapper.insert(kb);
        return kb.getId();
    }

    private void seedKbIfEmpty(Long kbId, String classpath, String filename) {
        Long count = docMapper.countByKbId(kbId);
        if (count != null && count > 0) return;
        try {
            String content = loadSeedContent(classpath);
            if (content == null) {
                log.warn("[RAG] 种子文件不存在: {}", classpath);
                return;
            }
            uploadTextToKb(kbId, 0, content, filename);
            log.info("[RAG] 已初始化种子知识库: kbId={}, file={}", kbId, filename);
        } catch (Exception e) {
            log.warn("[RAG] 种子文件灌库失败: {}", classpath, e);
        }
    }

    // ======================== KB CRUD ========================

    public Kb createKb(String name, String description, String scope, Long deptGroupId, int ownerId, String icon) {
        ensureKbSchemaColumns();
        Kb kb = new Kb();
        kb.setName(name);
        kb.setDescription(description);
        kb.setScope(scope);
        kb.setDeptGroupId(deptGroupId);
        kb.setOwnerId(ownerId);
        kb.setIcon(icon);
        kb.setIsSeed(0);
        kb.setIsDeleted(0);
        kbMapper.insert(kb);
        return kb;
    }

    /**
     * 当前用户可见的知识库列表。
     *
     * <p>口径：admin 全量；普通用户 = public + 个人库 + 部门链上的部门库
     * （部门链 = 所属节点 + 祖先链，见 {@link DeptGroupService#getVisibleDeptIds}）。</p>
     */
    public List<Kb> listAvailableKbs(Integer ownerId) {
        ensureKbSchemaColumns();
        if (ownerId == null || ownerId <= 0) {
            return kbMapper.selectPublic();
        }
        if (currentUserService.isAdmin()) {
            return kbMapper.selectAll();
        }
        return kbMapper.selectAvailableForUser(ownerId, deptGroupService.getVisibleDeptIds(ownerId));
    }

    public Kb getKb(Long kbId) {
        ensureKbSchemaColumns();
        return kbMapper.selectById(kbId);
    }

    /**
     * 当前用户是否可管理该知识库（改名/描述、上传/删除文档、删除库）。
     *
     * <p>口径：admin 全部可管；个人库/部门库创建者可管；企业库需 kb-enterprise 权限码；
     * 部门库需 kb-department 权限码。</p>
     */
    public boolean canManageKb(Kb kb) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return false;
        if (currentUserService.isAdmin()) return true;
        if (kb.getOwnerId() != null && kb.getOwnerId() > 0 && kb.getOwnerId().equals(uid)) return true;
        String scope = kb.getScope() == null ? "" : kb.getScope();
        if ("public".equals(scope)) {
            return currentUserService.hasPermission(CurrentUserService.KB_ENTERPRISE_PERMISSION);
        }
        if ("department".equals(scope)) {
            return currentUserService.hasPermission(CurrentUserService.KB_DEPARTMENT_PERMISSION);
        }
        return false;
    }

    public boolean renameKb(Long kbId, String name, String description, int ownerId) {
        Kb kb = getKb(kbId);
        if (kb == null || !canManageKb(kb)) return false;
        return kbMapper.updateName(kbId, name, description) > 0;
    }

    @Transactional
    public boolean deleteKb(Long kbId, int ownerId) {
        Kb kb = getKb(kbId);
        if (kb == null) return false;
        // 种子库仅 admin 可删（普通用户即使可见也不可删）
        if (kb.getIsSeed() != null && kb.getIsSeed() == 1 && !currentUserService.isAdmin()) return false;
        if (!canManageKb(kb)) return false;
        docMapper.deleteByKbId(kbId);
        kbMapper.softDelete(kbId);
        return true;
    }

    /**
     * 刷新种子知识库内容：重读 classpath 种子文件，按同名清旧分块后重新入库。
     * 修复"改了种子手册发版后线上内容不更新"的问题（seedKbIfEmpty 只在库空时灌一次）。
     */
    public Map<String, Object> refreshSeedKnowledgeBases() {
        ensureKbSchemaColumns();
        Long enterpriseKbId = ensureKbExists("企业知识库", "太合音乐集团官方知识手册（公司介绍、组织架构、TDC 使用指南、版权术语、业务 FAQ 等）", "public", 0, "📚", 1, "normal");
        Long exampleKbId = ensureKbExists("知识库示例", "上传知识库文档的最佳实践示例（供业务同学参考格式）", "public", 0, "💡", 1, "example");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enterprise_chunks", seedKbRefresh(enterpriseKbId, "seed/enterprise-handbook.md", "enterprise-handbook.md"));
        result.put("example_chunks", seedKbRefresh(exampleKbId, "seed/knowledge-example.md", "knowledge-example.md"));
        log.info("[RAG] 种子知识库刷新完成: {}", result);
        return result;
    }

    /** 强制重灌单个种子文件（同名清旧 → 重新分块入库），返回新分块数 */
    private int seedKbRefresh(Long kbId, String classpath, String filename) {
        String content = loadSeedContent(classpath);
        if (content == null) {
            throw new IllegalArgumentException("种子文件不存在: " + classpath);
        }
        uploadTextToKb(kbId, 0, content, filename);
        return docMapper.countByKbIdAndFileName(kbId, filename).intValue();
    }

    /** 读取 classpath 种子文件全文，不存在返回 null */
    private String loadSeedContent(String classpath) {
        try {
            ClassPathResource res = new ClassPathResource(classpath);
            if (!res.exists()) return null;
            try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(res.getInputStream(), StandardCharsets.UTF_8))) {
                return reader.lines().collect(Collectors.joining("\n"));
            }
        } catch (Exception e) {
            return null;
        }
    }

    // ======================== Document ========================

    /**
     * 文档上传入口：解析（含内嵌图片提取）→ VLM 转写回填 → 交由 uploadTextToKb 分块入库。
     *
     * <p>本方法不加 {@code @Transactional}：VLM 图片转写是慢调用（单图数秒、按并发排队），
     * 必须移出事务避免长时间占用数据库连接；入库原子性由 uploadTextToKb 的 @Transactional 承担。</p>
     */
    public String uploadDocumentToKb(Long kbId, int ownerId, MultipartFile file) throws Exception {
        String filename = file.getOriginalFilename();
        String lname = filename == null ? "" : filename.toLowerCase();
        ImageUnderstandingService understanding = imageUnderstandingProvider.getIfAvailable();

        String content;
        List<EmbeddedImage> images = new ArrayList<>();
        if (lname.endsWith(".pdf")) {
            // 转写服务未启用时不收集图片（不插占位符，与历史纯文本行为一致）；
            // 页面 VLM 兜底默认关闭，开启后扫描页/无线表格页整页渲染送转写。
            // PDF 解析失败时返回空字符串，由下方兜底提示
            content = PdfTextExtractor.extractWithImages(file.getInputStream(),
                    understanding == null ? null : images,
                    buildPageFallback(understanding), pdfVlmFallbackMaxPages);
            if (content == null || content.isBlank()) {
                return "PDF 文本提取失败（可能是扫描件或加密 PDF），请上传 TXT/Markdown 版本";
            }
        } else if (lname.endsWith(".docx")) {
            // 转写服务未启用时传 null sink，解析层不插占位符（与历史纯文本行为一致）
            content = DocxTextExtractor.extractWithImages(file.getInputStream(), understanding == null ? null : images);
        } else {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
                content = reader.lines().collect(Collectors.joining("\n"));
            }
        }
        return uploadTextToKb(kbId, ownerId, fillImageDescriptions(content, images, understanding), filename);
    }

    /**
     * 构建 PDF 页面 VLM 兜底转写器：配置开关开启且转写服务可用时，对扫描页/疑似无线表格页
     * 整页渲染送 VLM 转写；否则返回 null，走纯文本 + 格线表格提取路径。
     */
    private PdfTextExtractor.PageFallbackTranscriber buildPageFallback(ImageUnderstandingService understanding) {
        if (!pdfVlmFallbackEnabled || understanding == null) {
            return null;
        }
        return understanding::transcribePagePng;
    }

    /**
     * 图片转写回填（管线第 3 段）：把正文中的 {@code 【图N】} 占位符替换为带起止标注的转写块。
     *
     * <p>替换格式：{@code 【第N张图片内容开始】+ 转写文字 + 【第N张图片内容结束】}，
     * 明确标出图片内容从哪开始、是第几张，与正文段落区分；N 为 1 起始全局序号，
     * 与 {@code images} 下标一一对应。转写服务关闭或文档无图时原样返回；
     * 单图转写失败由转写层回填失败占位文本，不阻断上传。</p>
     */
    private String fillImageDescriptions(String content, List<EmbeddedImage> images,
                                         ImageUnderstandingService understanding) {
        if (understanding == null || images.isEmpty()) {
            return content;
        }
        log.info("[RAG] 开始转写文档内嵌图片: count={}", images.size());
        List<String> descriptions = understanding.transcribeAll(images);
        Matcher matcher = IMAGE_PLACEHOLDER.matcher(content);
        StringBuilder sb = new StringBuilder(content.length());
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1)) - 1;
            // 序号越界（理论上不会发生）按失败占位处理；成功则用起止标注包裹转写文字
            String description = index >= 0 && index < descriptions.size()
                    ? descriptions.get(index) : ImageUnderstandingService.FAILED_DESCRIPTION;
            // 前后各补一个换行,保证开始/结束标注独立成行,与正文段落清晰分隔
            String block = "\n【第" + (index + 1) + "张图片内容开始】\n" + description
                    + "\n【第" + (index + 1) + "张图片内容结束】\n";
            matcher.appendReplacement(sb, Matcher.quoteReplacement(block));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    @Transactional
    public String uploadTextToKb(Long kbId, int ownerId, String content, String filename) {
        // 导入侧繁→简归一化（幂等）：统一简体入库，保证与简体查询在向量空间语义对齐
        content = chineseTextNormalizer.toSimple(content);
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
        List<Chunk> chunks = chunker.split(content);
        if (chunks.isEmpty()) {
            return "文件内容为空,未入库";
        }
        // 幂等:重复上传同名文件时先清掉旧分块,避免数据冗余;与后续入库同事务,失败一起回滚
        int deleted = docMapper.deleteByKbIdAndFileName(kbId, filename);
        if (deleted > 0) {
            log.info("[RAG] 已清理同名旧分块: kbId={}, file={}, deleted={}", kbId, filename, deleted);
        }
        List<TextDocument> docs = buildDocsFromChunks(chunks, filename);
        applyEmbeddings(docs, embedInBatches(docs.stream().map(TextDocument::content).toList()));
        vectorStore.addAll(docs, kbId, effOwner, filename);
        log.info("[RAG] 上传成功: kbId={}, file={}, chunks={}, chunkSize={}, overlap={}",
            kbId, filename, chunks.size(), chunkProperties.getSize(), chunkProperties.getOverlap());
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

    /**
     * 执行向量检索并返回带命中轨迹的结果对象。
     *
     * <p>对标方案：检索失败不抛异常，返回 {@link RagRetrievalResult#error(String)} 由调用方决定降级策略。
     * 这样既能保证主链路稳定，也能把检索失败原因写入事件流，方便排障。</p>
     *
     * @param query 用户问题
     * @param topK  召回条数
     * @param kbIds 限定的知识库 id 列表，null/empty 表示不限制
     */
    public RagRetrievalResult retrieve(String query, int topK, List<Long> kbIds) {
        if (query == null || query.isBlank()) {
            return RagRetrievalResult.empty();
        }
        // 查询侧繁→简归一化（幂等）：繁体提问转简体后与简体库向量对齐
        query = chineseTextNormalizer.toSimple(query);
        // 1. embedding
        float[] q;
        try {
            q = embeddingModel.embed(query);
        } catch (Exception e) {
            log.warn("[RAG] Embedding 调用失败,降级为无上下文检索: {}", e.getMessage());
            return RagRetrievalResult.error("embedding_failed: " + e.getMessage());
        }
        // 2. 向量检索（放大召回后按来源去重,保证来源多样）
        List<TextDocument> results;
        try {
            int recallK = topK * RECALL_MULTIPLIER;
            if (kbIds == null || kbIds.isEmpty()) {
                results = vectorStore.search(q, recallK);
            } else {
                results = vectorStore.search(q, recallK, kbIds);
            }
            results = deduplicateBySource(results, topK);
        } catch (Exception e) {
            log.warn("[RAG] 向量检索失败,降级为无上下文", e);
            return RagRetrievalResult.error("retrieval_failed: " + e.getMessage());
        }
        if (results.isEmpty()) {
            log.info("[RAG] 向量检索命中 0 条, query={}", query);
            return RagRetrievalResult.empty();
        }
        // 3. 组装 chunks + 拼接 context（带 [来源] 标识，便于模型引用）
        log.info("[RAG] 向量检索命中 {} 条, query={}", results.size(), query);
        List<RagRetrievalChunk> chunks = new ArrayList<>(results.size());
        StringBuilder contextBuilder = new StringBuilder();
        for (int i = 0; i < results.size(); i++) {
            TextDocument d = results.get(i);
            String fileName = extractFileName(d);
            String preview = d.content() == null ? "" : d.content().substring(0, Math.min(80, d.content().length())).replaceAll("\\s+", " ");
            log.info("[RAG] #{} 来源={} 距离={} 片段={}", i + 1, fileName, d.metadata() == null ? null : d.metadata().get("distance"), preview);

            String chunkContent = d.content() == null ? "" : d.content();
            int chunkIndex = parseChunkIndex(d);
            Double distance = parseDistance(d);
            chunks.add(new RagRetrievalChunk(chunkContent, "kb", fileName, chunkIndex, distance));

            if (contextBuilder.length() > 0) contextBuilder.append("\n\n---\n\n");
            contextBuilder.append("【来源:").append(fileName == null ? "" : fileName).append("】\n").append(chunkContent);
        }
        return new RagRetrievalResult(contextBuilder.toString(), chunks, null);
    }

    public RagRetrievalResult retrieve(String query, int topK) {
        return retrieve(query, topK, null);
    }

    /**
     * 按当前用户可见范围过滤 kb 后再检索，防止越权检索他人私有知识库。
     *
     * <p>过滤口径：
     * 1) 未选库（kbIds 为空）时按"用户可见知识库"检索（admin 全量/普通用户 public+个人+部门链），
     *    并排除示例库（kb_type=example），避免示例内容污染真实问答；
     * 2) 显式选库时逐个校验可见性 + 剔除示例库，双重过滤后检索；
     * 3) 过滤后为空直接返回空结果，不回退全库检索，避免越权泄漏。</p>
     */
    public RagRetrievalResult retrieveForUser(String query, int topK, List<Long> kbIds, Integer userId) {
        if (kbIds == null || kbIds.isEmpty()) {
            List<Long> visible = new ArrayList<>();
            for (Kb k : listAvailableKbs(userId)) {
                if (isExampleKb(k)) continue;
                visible.add(k.getId());
            }
            if (visible.isEmpty()) {
                return RagRetrievalResult.empty();
            }
            return retrieve(query, topK, visible);
        }
        List<Long> allowed = new ArrayList<>(kbIds.size());
        for (Long kbId : kbIds) {
            Kb kb = kbMapper.selectById(kbId);
            if (kb == null || kb.getIsDeleted() != null && kb.getIsDeleted().intValue() == 1) {
                continue;
            }
            // 示例库不参与智能对话检索（仅作上传格式参考）
            if (isExampleKb(kb)) {
                log.info("[RAG] 示例库不参与检索,已剔除: kbId={}", kbId);
                continue;
            }
            if (!isVisibleKb(kb, userId)) {
                log.warn("[RAG] 越权检索被拦截: kbId={}, userId={}, scope={}, ownerId={}",
                    kbId, userId, kb.getScope(), kb.getOwnerId());
                continue;
            }
            allowed.add(kbId);
        }
        // 全部不可见时不走全库检索，直接返回空结果，避免越权泄漏
        if (allowed.isEmpty()) {
            return RagRetrievalResult.empty();
        }
        return retrieve(query, topK, allowed);
    }

    /** 是否示例库（kb_type=example）：示例库只做上传格式参考，不参与检索/对话 */
    private boolean isExampleKb(Kb kb) {
        return kb != null && "example".equals(kb.getKbType());
    }

    /**
     * 当前用户是否可见该知识库（用于显式选库时的越权校验）。
     * 口径与 listAvailableKbs 一致：admin 全量；public 所有人可见；
     * 个人库仅本人；部门库仅部门链（所属节点+祖先链）上的用户。
     */
    private boolean isVisibleKb(Kb kb, Integer userId) {
        if (userId == null || userId <= 0) {
            return "public".equalsIgnoreCase(kb.getScope());
        }
        if (currentUserService.isAdmin()) return true;
        if (userId.equals(kb.getOwnerId())) return true;
        String scope = kb.getScope() == null ? "" : kb.getScope();
        if ("public".equals(scope)) return true;
        if ("department".equals(scope)) {
            if (kb.getDeptGroupId() == null) return false;
            return deptGroupService.getVisibleDeptIds(userId).contains(kb.getDeptGroupId().intValue());
        }
        return false;
    }

    /** 兼容老调用方：只返回拼好的 context 字符串 */
    public String retrieveContext(String query, int topK, List<Long> kbIds) {
        return retrieve(query, topK, kbIds).getContext();
    }

    public String retrieveContext(String query, int topK) {
        return retrieve(query, topK, null).getContext();
    }

    /**
     * 检索质量提升：预召回后按“来源文件+标题”去重限流,避免 topK 被同一文档近邻分块占满。
     * 命中列表已按距离升序,保持该顺序截取,取够 topK 即停；不足则返回去重后全部,不硬凑。
     *
     * <p>单一来源场景（整库只有一个文档、或命中全部来自同一文档）不做同源限流：
     * PDF 转文本的分块 heading 常为空,所有块共享同一个限流 key,若仍按
     * MAX_CHUNKS_PER_SOURCE 截断,topK 永远取不满（如 topK=6 最多只能召回 4 块）。</p>
     */
    private List<TextDocument> deduplicateBySource(List<TextDocument> hits, int topK) {
        List<TextDocument> kept = new ArrayList<>(Math.min(topK, hits.size()));
        Map<String, Integer> perSource = new HashMap<>();
        // 命中结果只来自一个来源时限流无意义（目的是保证多文档场景的来源多样性）
        long distinctSources = hits.stream().map(this::sourceKey).distinct().count();
        int maxPerSource = distinctSources <= 1 ? topK : MAX_CHUNKS_PER_SOURCE;
        for (TextDocument d : hits) {
            if (kept.size() >= topK) {
                break;
            }
            String key = sourceKey(d);
            int seen = perSource.getOrDefault(key, 0);
            if (seen >= maxPerSource) {
                continue;
            }
            perSource.put(key, seen + 1);
            kept.add(d);
        }
        return kept;
    }

    /** 生成来源去重键:来源文件 + 标题 */
    private String sourceKey(TextDocument d) {
        if (d == null || d.metadata() == null) {
            return "";
        }
        return d.metadata().getOrDefault("file_name", "")
            + "\u0001" + d.metadata().getOrDefault("heading", "");
    }

    private String extractFileName(TextDocument d) {
        if (d.metadata() == null) return "";
        return d.metadata().getOrDefault("file_name", d.metadata().getOrDefault("source", ""));
    }

    private int parseChunkIndex(TextDocument d) {
        if (d.metadata() == null) return 0;
        String v = d.metadata().get("chunk_index");
        if (v == null) return 0;
        try { return Integer.parseInt(v); } catch (NumberFormatException e) { return 0; }
    }

    private Double parseDistance(TextDocument d) {
        if (d.metadata() == null) return null;
        String v = d.metadata().get("distance");
        if (v == null) return null;
        try { return Double.parseDouble(v); } catch (NumberFormatException e) { return null; }
    }

    public Flux<String> ragChat(String query, List<Long> kbIds) {
        String context = retrieveContext(query, DEFAULT_TOP_K, kbIds);
        return ragChatStream(query, context);
    }

    public Flux<String> ragChat(String query) {
        return ragChat(query, null);
    }

    /**
     * 带用户上下文的 RAG 问答：走 retrieveForUser 的可见口径（public+个人+部门链，剔除示例库），
     * 防止遗留 /rag/chat 端点全库检索导致越权读取他人个人库或示例内容污染回答。
     */
    public Flux<String> ragChatForUser(String query, Integer userId) {
        String context = retrieveForUser(query, DEFAULT_TOP_K, null, userId).getContext();
        return ragChatStream(query, context);
    }

    /** 用已检索的上下文组装增强 prompt 并流式问答（ragChat/ragChatForUser 共用） */
    private Flux<String> ragChatStream(String query, String context) {
        String augmentedPrompt = context.isEmpty()
            ? query
            : "请基于以下参考文档回答问题,优先引用参考文档中的内容。如果参考文档中没有相关信息,再结合你的知识回答。\n\n"
                + "【参考文档】\n" + context + "\n\n【问题】" + query;
        return chatClient.prompt().user(augmentedPrompt).stream().content();
    }

    // ======================== Legacy (兼容旧接口) ========================

    public String uploadDocument(MultipartFile file) throws Exception {
        return uploadDocumentToKb(null, 0, file);
    }

    public String uploadText(String content, String filename) {
        // 导入侧繁→简归一化（幂等）：旧接口直连路径；被 uploadTextToKb 委托时重复转换无害
        content = chineseTextNormalizer.toSimple(content);
        List<Chunk> chunks = chunker.split(content);
        if (chunks.isEmpty()) {
            return "文件内容为空,未入库";
        }
        List<TextDocument> docs = buildDocsFromChunks(chunks, filename);
        applyEmbeddings(docs, embedInBatches(docs.stream().map(TextDocument::content).toList()));
        vectorStore.addAll(docs);
        return "已上传 " + chunks.size() + " 个文本块(来源:" + filename + "),总计:" + vectorStore.size();
    }

    /**
     * 分批生成 embedding：把大文档文本拆成 EMBEDDING_BATCH_SIZE 条/批,避免一次请求超长/超时。
     * 任一批失败即抛出异常,由外层事务(或调用方)回滚,保证不产生半成品数据。
     */
    private List<float[]> embedInBatches(List<String> texts) {
        List<float[]> all = new ArrayList<>(texts.size());
        int size = texts.size();
        for (int start = 0; start < size; start += EMBEDDING_BATCH_SIZE) {
            List<String> batch = texts.subList(start, Math.min(start + EMBEDDING_BATCH_SIZE, size));
            try {
                all.addAll(embeddingModel.embed(batch));
            } catch (Exception e) {
                log.warn("[RAG] embedding 分批失败: batchStart={}, batchSize={}, error={}",
                    start, batch.size(), e.getMessage());
                throw new IllegalArgumentException("embedding 生成失败,本次上传已回滚", e);
            }
        }
        return all;
    }

    /**
     * 把分块 embedding 按顺序回填到 docs（withEmbedding 返回新实例,必须重新放回集合）。
     */
    private void applyEmbeddings(List<TextDocument> docs, List<float[]> embeddings) {
        for (int i = 0; i < docs.size(); i++) {
            docs.set(i, docs.get(i).withEmbedding(embeddings.get(i)));
        }
    }

    /**
     * 把 chunker 切块结果转成 TextDocument，并带上 heading/startOffset/endOffset/chunk_index 元信息。
     */
    private List<TextDocument> buildDocsFromChunks(List<Chunk> chunks, String filename) {
        List<TextDocument> docs = new ArrayList<>(chunks.size());
        String source = filename != null ? filename : "unknown";
        for (int i = 0; i < chunks.size(); i++) {
            Chunk c = chunks.get(i);
            // 块文本前置标题路径，让 embedding 和检索都能感知上下文
            String content = c.heading().isEmpty()
                ? c.content()
                : "【" + c.heading() + "】\n" + c.content();
            Map<String, String> metadata = new LinkedHashMap<>();
            metadata.put("source", source);
            metadata.put("chunk_index", String.valueOf(i));
            metadata.put("heading", c.heading());
            metadata.put("start_offset", String.valueOf(c.startOffset()));
            metadata.put("end_offset", String.valueOf(c.endOffset()));
            docs.add(TextDocument.of(content, metadata));
        }
        return docs;
    }

    public Map<String, Object> getStatus() {
        return Map.of(
            "document_count", vectorStore.size(),
            "embedding_dimensions", embeddingModel.dimensions()
        );
    }

    public Map<String, Object> getStatusForUser(Integer ownerId) {
        List<Kb> kbs = listAvailableKbs(ownerId);
        // 文档数按"文件数"口径（与详情抽屉的按文件分组对齐），禁止数分块
        long total = 0;
        for (Kb k : kbs) {
            total += docMapper.countByKbId(k.getId());
        }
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

    /**
     * 全量重灌向量：embedding 模型切换后调用，用当前模型对全部已入库分块重建向量。
     *
     * <p>入库与查询必须使用同一 embedding 模型，否则新旧向量空间不一致、检索失真。
     * 逐文件处理：读原分块（content/heading/offset 元信息原样保留）→ 分批 embedding →
     * 删旧 → 写新。单文件失败记录后继续，最后返回汇总。</p>
     */
    public Map<String, Object> reindexAll() {
        // 按 (kb_id, 文件名) 分组收集待重灌文件，owner_id 取组内最大值（同文件同属主）
        List<Map<String, Object>> groups = aiTdcJdbc.queryForList(
            "SELECT kb_id, COALESCE(file_name, source) AS file_name, MAX(owner_id) AS owner_id, COUNT(*) AS chunk_count "
                + "FROM ai_td_rag_document GROUP BY kb_id, COALESCE(file_name, source) ORDER BY kb_id");

        long totalChunks = 0;
        int fileCount = 0;
        List<String> failedFiles = new ArrayList<>();
        for (Map<String, Object> group : groups) {
            Long kbId = group.get("kb_id") == null ? null : toLong(group.get("kb_id"));
            String fileName = String.valueOf(group.get("file_name"));
            Integer ownerId = group.get("owner_id") == null ? null : toInt(group.get("owner_id"));
            try {
                totalChunks += reindexFile(kbId, fileName, ownerId);
                fileCount++;
            } catch (Exception e) {
                log.warn("[RAG] 重灌失败,跳过: kbId={}, file={}, error={}", kbId, fileName, e.getMessage());
                failedFiles.add(kbId + "/" + fileName);
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_files", groups.size());
        summary.put("reindexed_files", fileCount);
        summary.put("reindexed_chunks", totalChunks);
        summary.put("failed_files", failedFiles);
        summary.put("embedding_dimensions", embeddingModel.dimensions());
        log.info("[RAG] 全量重灌完成: files={}/{}, chunks={}, failed={}",
            fileCount, groups.size(), totalChunks, failedFiles.size());
        return summary;
    }

    /**
     * 重灌单个文件：读分块 → 用当前 embedding 模型重建向量 → 删旧写新。
     * 读取与删除都用 COALESCE(file_name, source) 口径，兼容老数据文件名落在 source 列的情况。
     */
    private long reindexFile(Long kbId, String fileName, Integer ownerId) {
        List<Map<String, Object>> rows = aiTdcJdbc.queryForList(
            "SELECT content, source, chunk_index, heading, start_offset, end_offset "
                + "FROM ai_td_rag_document WHERE kb_id = ? AND COALESCE(file_name, source) = ? "
                + "ORDER BY chunk_index",
            kbId, fileName);
        if (rows.isEmpty()) {
            return 0;
        }
        // content 入库时已带【标题】前缀，重灌时做繁→简归一化（content+heading 同步转换）；
        // fileName 不转：它是幂等删除 deleteByKbIdAndFileName 的匹配键，转换会导致同名清理失效、旧数据残留
        List<TextDocument> docs = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, String> metadata = new LinkedHashMap<>();
            metadata.put("source", row.get("source") == null ? "unknown" : String.valueOf(row.get("source")));
            metadata.put("chunk_index", String.valueOf(toInt(row.get("chunk_index"))));
            metadata.put("heading", chineseTextNormalizer.toSimple(
                    row.get("heading") == null ? "" : String.valueOf(row.get("heading"))));
            metadata.put("start_offset", String.valueOf(toInt(row.get("start_offset"))));
            metadata.put("end_offset", String.valueOf(toInt(row.get("end_offset"))));
            docs.add(TextDocument.of(chineseTextNormalizer.toSimple(String.valueOf(row.get("content"))), metadata));
        }
        applyEmbeddings(docs, embedInBatches(docs.stream().map(TextDocument::content).toList()));
        vectorStore.deleteByKbAndFileName(kbId, fileName);
        vectorStore.addAll(docs, kbId, ownerId, fileName);
        return docs.size();
    }

    // ======================== Controller 业务下沉 ========================

    /**
     * 列出用户可见的知识库并组装为前端 DTO(含 doc_count / kb_type / 部门名 / 管理权标记)。
     * <p>从 Controller 下沉的字段映射逻辑,返回 snake_case key 的 Map,
     * 保证 Jackson 序列化后响应字段名与原接口一致。</p>
     *
     * @param ownerId 当前用户 id,null/<=0 视为匿名用户(只看 public)
     * @return 知识库列表 DTO(每个元素为 snake_case key 的 Map)
     */
    public List<Map<String, Object>> listKbItems(Integer ownerId) {
        List<Kb> kbs = listAvailableKbs(ownerId);
        // 一次查出部门名映射,避免逐库回查(N+1)
        Map<Integer, String> groupNameMap = deptGroupService.getGroupNameMap();
        List<Map<String, Object>> data = new ArrayList<>(kbs.size());
        for (Kb k : kbs) {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", k.getId());
            dto.put("name", k.getName());
            dto.put("description", k.getDescription());
            dto.put("scope", k.getScope());
            dto.put("owner_id", k.getOwnerId());
            dto.put("icon", k.getIcon());
            dto.put("is_seed", k.getIsSeed());
            dto.put("doc_count", countKbDocuments(k.getId()));
            dto.put("created_at", k.getCreatedAt());
            // 示例库标记/部门挂载信息/当前用户管理权(前端按此显隐上传删除按钮)
            dto.put("kb_type", k.getKbType());
            dto.put("dept_group_id", k.getDeptGroupId());
            dto.put("dept_name", k.getDeptGroupId() == null ? null : groupNameMap.get(k.getDeptGroupId().intValue()));
            dto.put("can_manage", canManageKb(k));
            data.add(dto);
        }
        return data;
    }

    /**
     * 构建文档下载响应:把分块拼接后的全文以文本附件形式返回。
     * <p>从 Controller 下沉的下载逻辑,包含:
     * 1) 取文档全文;2) 按扩展名决定 Content-Type;
     * 3) RFC 5987 编码文件名并拼 Content-Disposition。</p>
     *
     * @param kbId     知识库 id
     * @param filename 文件名(用于决定 Content-Type 与下载文件名)
     * @return Spring ResponseEntity(含 header 与 body)
     */
    public ResponseEntity<byte[]> buildDocDownloadResponse(Long kbId, String filename) {
        Map<String, Object> data = getDocContent(kbId, filename);
        String content = String.valueOf(data.getOrDefault("content", ""));
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        // 根据扩展名决定 Content-Type
        String contentType = "text/plain; charset=UTF-8";
        String lower = filename == null ? "" : filename.toLowerCase();
        if (lower.endsWith(".md")) {
            contentType = "text/markdown; charset=UTF-8";
        } else if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            contentType = "text/html; charset=UTF-8";
        }

        // RFC 5987: 文件名含非 ASCII 字符时用 filename* 编码
        String encodedName = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        String disposition = String.format("attachment; filename=\"%s\"; filename*=UTF-8''%s",
            encodedName, encodedName);

        return ResponseEntity.ok()
            .header("Content-Type", contentType)
            .header("Content-Disposition", disposition)
            .body(bytes);
    }

    /**
     * 读取 classpath 下的文本文件内容(供示例预览接口使用)。
     * <p>从 Controller 下沉的 IO 逻辑。文件不存在或读取失败返回 null。</p>
     *
     * @param path classpath 路径(如 "seed/knowledge-example.md")
     * @return 文件文本内容;不存在/失败返回 null
     */
    public String loadClasspathText(String path) {
        try {
            ClassPathResource res = new ClassPathResource(path);
            if (!res.exists()) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(res.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line).append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    // ======================== Chunking ========================
    // 老的 splitText/splitLongParagraph 已被 MarkdownChunker 替代，逻辑见 MarkdownChunker.java
}
