# 06 - RAG 知识库与向量检索

> **板块定位**：把"文档上传 → 解析 → 分块 → 向量化 → 入库 → 检索 → 注入提示词"整条企业知识库链路讲清楚；同时覆盖同一套 pgvector 底座上长出来的第二条线——"表元数据语义检索 + ClickHouse 只读问数"（Vanna 模式）。
> **关键源码目录**：`com/aitdc/rag`、`com/aitdc/controller/rag`、`com/aitdc/mcp/tool`（`TableExploreTools` / `DbQueryTools`）
> **阅读难度**：★★☆

---

## 一、整体设计

### 1.1 文档 RAG 七段链路

```
用户上传文件
   │  RagController.uploadToKb
   ▼
① 解析  PdfTextExtractor（PDF）/ 直读 UTF-8（TXT/MD）
   ▼
② 分块  MarkdownChunker.split → List<Chunk>(content/heading/startOffset/endOffset)
   ▼
③ 向量化 BailianEmbeddingModel（百炼 text-embedding-v4，1536 维）
   ▼
④ 入库  PgVectorStore.addAll → ai_td_rag_document(embedding vector(1536))
   ▼
⑤ 检索  RagService.retrieve → 放大召回 → 同源去重限流 → 拼 context
   ▼
⑥ 拼接  ChatUserMessageService.prepare → "【参考资料】…【问题】…"
   ▼
⑦ 注入  ChatSystemPromptService「企业知识库优先规则」+ SessionEventService.logRagRetrieval 落轨迹
```

### 1.2 三个关键设计取舍

| 取舍 | 做法 | 原因（源码依据） |
|------|------|------------------|
| 自己实现 EmbeddingModel | [`BailianEmbeddingModel`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/BailianEmbeddingModel.java#L35-L37) 标 `@Component` + `@Primary` | 覆盖 Spring AI 自动装配的 `OpenAiEmbeddingModel`，直接走百炼 OpenAI 兼容协议，并自行处理 10 条/请求的上限与限流退避 |
| 不继承 Spring AI `VectorStore` | [`PgVectorStore`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L17-L32) 自建 `@Component` + `JdbcTemplate` | 需要 `kb_id IN (...)` 过滤、`COALESCE(file_name, source)` 兼容老数据、`embedding::vector` 显式 cast、多值 INSERT 批量写等 Spring AI `VectorStore` 抽象给不了的细节 |
| 分块策略外置 | [`RagChunkProperties`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagChunkProperties.java#L17-L31)（`ai.tdc.rag.chunk`） | 分块参数（size/overlap/headingAware/maxSize）可配置可对比，不写死在 Service 里 |

### 1.3 两条并行的"检索"能力

| 能力 | 存储 | 入口工具 | 用途 |
|------|------|----------|------|
| 企业文档 RAG | `ai_td_rag_document` | `RagService.retrieve` | 员工手册 / 部门 FAQ 等内部知识问答 |
| 表元数据检索 | `ai_td_table_meta` | `TableExploreTools.searchTables` | 让模型先"语义找表"，再 `describeTable` → `queryDb` 问数 |

两条线共用：同一个 `aiTdcDataSource`、同一个 `EmbeddingModel`、同一套 pgvector HNSW + 余弦距离写法。

---

## 二、核心流程

### 2.1 上传入库（幂等）

[`RagService.uploadDocumentToKb`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L201-L217) → [`uploadTextToKb`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L220-L247)：

1. 按扩展名分流：`.pdf` 走 `PdfTextExtractor.extract`，提取为空直接返回友好提示（扫描件/加密 PDF）；
2. 校验知识库存在，取 `effOwner`（知识库 owner 优先于上传者）；
3. `chunker.split(content)` 分块，空内容直接返回"未入库"；
4. **幂等**：`docMapper.deleteByKbIdAndFileName(kbId, filename)` 先清同名旧分块，与后续入库同事务；
5. `buildDocsFromChunks` 组装 → `embedInBatches` 批量向量化 → `applyEmbeddings` 回填 → `vectorStore.addAll` 多值 INSERT。

### 2.2 检索（三段式 + 放大召回）

[`RagService.retrieve`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L329-L378)：

```
① embeddingModel.embed(query)               失败 → RagRetrievalResult.error("embedding_failed: ...")
② vectorStore.search(q, topK * 3, kbIds)    失败 → error("retrieval_failed: ...")
   └ deduplicateBySource(hits, topK)        按「文件名 + heading」限流
③ 拼 context：每条前加 "【来源:文件名】"，块间用 "\n\n---\n\n" 分隔
```

关键常量：

| 常量 | 值 | 说明 |
|------|-----|------|
| `DEFAULT_TOP_K` | 6 | 源码注释记录了从 4 提到 6 的实测原因：双主题查询（"考勤和休假"）在 topK=4 时另一主题被 0.01 的距离差挤出 |
| `RECALL_MULTIPLIER` | 3 | 先召回 `topK * 3`，再去重截断，避免 topK 被同一文档近邻分块占满 |
| `MAX_CHUNKS_PER_SOURCE` | 4 | 同一「文件名 + heading」最多保留 4 块；**命中只来自单一来源时放开为 topK**（PDF 分块 heading 常为空，否则 topK 永远取不满） |

### 2.3 可见性隔离

[`RagService.retrieveForUser`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L390-L414)：
逐 kbId 判断 `scope=public || ownerId==userId`，剔除不可见并打 warn；**全部不可见时返回空结果，而不是回退到全库检索**（防越权泄漏）。
`ChatUserMessageService` 携带 userId 调用本方法，是唯一的线上入口（见 §2.5）。

### 2.4 表元数据同步（Vanna 的 DDL 训练阶段）

[`TableMetaSyncService.startSync`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaSyncService.java#L76-L82) 异步执行 [`syncAll`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaSyncService.java#L93-L135)：

```
① AtomicBoolean.compareAndSet 防并发（重复触发直接返回 false）
② missingOnly=true 时先 fillMissingEmbeddings：为"有描述但缺向量"的表仅补 embedding
   （只写向量、不覆盖描述、不调 LLM、不查 ClickHouse）
③ loadAllTables：ClickHouse system.tables（view_data / center_data，过滤 .inner%）
④ 表级白名单生效（元数据非空）时只同步 whitelisted=true 的表——管理员删除/关闭的表不会被重新灌回
⑤ missingOnly=true 时用 existingKeys() 跳过已有元数据的表（增量、不覆盖人工校对）
⑥ 每 8 张一批 processBatch：
   loadColumns（system.columns IN 批量） → LLM 生成中文 JSON 数组 → 逐表 embedding → upsert
⑦ 单批失败 log.warn 后继续；finally running.set(false)
```

- **增量补向量** [`fillMissingEmbeddings`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaSyncService.java#L141-L163)：服务于"手工灌入已审查描述的白名单表"场景——这类表只有描述没有向量。补向量走独立方法，**严禁并入全量 LLM 流程**（会覆盖人工校对结果）：只调 embedding 模型、只 UPDATE embedding 列，不触碰描述/关键词字段；
- **表级白名单**（2026-09-20 上线）：`ai_td_table_meta.whitelisted` 列控制表对 AI 的可见性，同步 / 检索 / 表探索 / 直查全链路共用同一开关（详见 §4.3 与 09 篇 §7.4）；
- 大表阈值 `BIG_TABLE_ROWS = 50_000_000`（[L43](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaSyncService.java#L43)）：超过即 `is_big_table=true`，并强制补"必须先按时间列过滤"的提示（[`mergeBigHint`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaSyncService.java#L349-L352)）；
- [`parseJsonArray`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaSyncService.java#L278-L303) 先剥 `<think>…</think>` 推理文本，再取 ```json 代码块，最后取第一个 `[` 到最后一个 `]`。

### 2.5 RAG 注入对话

```
POST /ai-tdc/chat/send  (ChatRequest.kbIds)
   ChatApplicationService.send：logTurnStarted(含 kb_ids)
      └ prepareUserMessage            [ChatApplicationService.java:215-235]
          | preset.enableRag() && kbIds 非空 才检索
          └ ChatUserMessageService.prepare(message, kbIds, userId)
               RagService.retrieveForUser(…, DEFAULT_TOP_K=4 …)
              └ 命中 → "请基于以下参考资料…\n\n【参考资料】\n{context}\n\n【问题】{message}"
      └ sessionEventService.logUserMessage / logRagRetrieval（事件类型 rag_retrieval）
  
ChatSystemPromptService：「企业知识库优先规则」要求模型在命中【参考资料】时优先依据资料作答，禁止以"不在能力范围"拒答
```

---

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|-------------------|------|
| `BailianEmbeddingModel.embed(List)` | [BailianEmbeddingModel.java#L80-L91](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/BailianEmbeddingModel.java#L80-L91) | 按 `API_MAX_BATCH_SIZE=10` 拆子批、按序拼回 |
| `BailianEmbeddingModel.embedBatch` | [L116-L151](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/BailianEmbeddingModel.java#L116-L151) | 429/5xx/网络异常重试，其余 4xx 直接抛 |
| `BailianEmbeddingModel.waitBeforeRetry` | [L186-L195](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/BailianEmbeddingModel.java#L186-L195) | `2000 * 2^attempt` 指数退避并打 warn |
| `PgVectorStore.onApplicationReady` | [L39-L56](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L39-L56) | 启动幂等补 `heading/start_offset/end_offset` + 联合索引 |
| `PgVectorStore.addAll` | [L71-L90](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L71-L90) | 多值 INSERT，500 行一批 |
| `PgVectorStore.appendRow` | [L93-L112](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L93-L112) | 10 列占位符与参数顺序一一对应 |
| `PgVectorStore.search(…, topK, kbIds)` | [L133-L172](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L133-L172) | 带库过滤的余弦检索（占位符顺序陷阱所在） |
| `PgVectorStore.search(…, topK)` | [L174-L195](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L174-L195) | 全库余弦检索 |
| `PgVectorStore.deleteByKbAndFileName` | [L220-L225](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L220-L225) | `COALESCE(file_name, source)` 口径删除 |
| `MarkdownChunker` 构造 | [L35-L40](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/MarkdownChunker.java#L35-L40) | 参数钳制：size≥50、overlap≤size/2、maxSize≥size |
| `MarkdownChunker.splitByHeadings` | [L66-L95](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/MarkdownChunker.java#L66-L95) | 标题感知切段 + headingPath 维护 |
| `MarkdownChunker.splitSection` | [L130-L188](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/MarkdownChunker.java#L130-L188) | 句子级累积切块 + overlap 尾部保留 |
| `PdfTextExtractor.extract` | [L33-L54](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PdfTextExtractor.java#L33-L54) | PDFBox 3.0 抽取 + 失败返回空串 |
| `PdfTextExtractor.normalizeChapters` | [L73-L86](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PdfTextExtractor.java#L73-L86) | 6 步清洗 + 章标题转 `##` |
| `RagService.retrieve` | [L329-L378](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L329-L378) | 三段式检索 + context 拼装 |
| `RagService.deduplicateBySource` | [L433-L452](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L433-L452) | 同源限流，单一来源时放开 |
| `RagService.retrieveForUser` | [L390-L414](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L390-L414) | 可见性隔离 |
| `RagService.embedInBatches` | [L516-L530](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L516-L530) | 128 条/批，任一批失败即抛 |
| `RagService.applyEmbeddings` | [L535-L539](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L535-L539) | `withEmbedding` 返回新实例 → `docs.set(i, …)` 回填 |
| `RagService.buildDocsFromChunks` | [L544-L562](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L544-L562) | heading 前置进正文（`【标题】\n正文`） |
| `RagService.reindexAll` / `reindexFile` | [L597-L668](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L597-L668) | 换 embedding 模型后全量重灌 |
| `RagService.initSeedKnowledgeBases` | [L106-L116](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L106-L116) | 种子库 + 种子文档幂等初始化 |
| `TableMetaStore.searchAsText` | [L121-L154](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L121-L154) | 输出给模型的紧凑候选表文本（SQL 已限定 `whitelisted`） |
| `TableMetaSyncService.processBatch` | [L178-L221](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaSyncService.java#L178-L221) | 8 张/批 LLM 生成 + 逐表 upsert |
| `TableExploreTools.searchTables` | [L48-L50](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L48-L50) | 语义找表（topK=5） |
| `TableExploreTools.listDbTables` | [L57-L99](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L57-L99) | 列库表清单（仅白名单表） |
| `TableExploreTools.describeTable` | [L105-L141](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L105-L141) | 列结构（system.columns，白名单外拒绝） |
| `DbQueryTools.queryDb` | [L122-L150](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L122-L150) | 守卫 → 执行 → 紧凑文本输出 |
| `DbQueryTools.guardSql` | [L218-L275](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L218-L275) | SQL 只读守卫全部规则（含表级白名单校验） |
| `DbQueryTools.jdbcTemplate` | [L190-L210](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L190-L210) | 独立懒加载 `ClickHouseDataSource`（驱动自带，非 Hikari） |
| `ChatUserMessageService.prepare` | [L60-L77](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatUserMessageService.java#L60-L77) | 拼 `【参考资料】…【问题】…` |
| `ChatApplicationService.prepareUserMessage` | [L222-L235](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L222-L235) | 决定是否检索 + 数据类问题注入可视化要求 |
| `SessionEventService.logRagRetrieval` | [L98-L120](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L98-L120) | 命中/未命中/失败都落 `rag_retrieval` 事件 |

---

## 四、数据模型与表结构

### 4.1 `ai_td_kb`（知识库元数据）

建表脚本 [`rag_kb_upgrade.sql`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/rag_kb_upgrade.sql#L9-L33)：`id / name / description / scope(public|personal) / owner_id / icon / is_seed / is_deleted / created_at / updated_at`。

可见性排序在 [`KbMapper.xml#selectAvailableForUser`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/KbMapper.xml#L48-L56)：

```sql
WHERE is_deleted = 0 AND (scope = 'public' OR owner_id = #{ownerId})
ORDER BY is_seed DESC,                              -- 系统预置库置顶
         CASE WHEN owner_id = #{ownerId} THEN 0 ELSE 1 END,  -- 自己的库优先
         created_at ASC
```

### 4.2 `ai_td_rag_document`（RAG 分块 + 向量）

- 基础表 [`ai-tdc-postgres.sql`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/ai-tdc-postgres.sql#L15-L26)：`content / source / chunk_index / embedding vector(1536)` + HNSW 索引 `idx_rag_embedding USING hnsw (embedding vector_cosine_ops)`；
- [`rag_kb_upgrade.sql`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/rag_kb_upgrade.sql#L36-L43) 追加：`kb_id BIGINT DEFAULT 1`、`owner_id`、`file_name`；
- [`rag_chunk_upgrade.sql`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/rag_chunk_upgrade.sql#L8-L19) 追加：`heading VARCHAR(500)`、`start_offset`、`end_offset` + `idx_rag_kb_file_chunk(kb_id, file_name, chunk_index)`；
- 同一批 ALTER 在 [`PgVectorStore.onApplicationReady`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L39-L56) 里用 `IF NOT EXISTS` 再跑一次，保证新环境自动升级（失败只 warn，不阻断启动）。

### 4.3 `ai_td_table_meta`（表元数据仓库）

[`TableMetaStore.onApplicationReady`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L43-L76) 里直接建表：

| 列 | 说明 |
|----|------|
| `database_name` / `table_name` | 唯一键 `UNIQUE (database_name, table_name)`，UPSERT 依据 |
| `table_comment` / `business_domain` / `keywords` | LLM 生成的中文描述 / 业务域 / 同义词 |
| `is_big_table` / `big_table_hint` / `total_rows` | 大表标识、查询建议、行数 |
| `columns_json` | 精简列结构 `[{"name":..,"type":..}]` |
| `embedding vector(1536)` | HNSW + `vector_cosine_ops` 索引 `idx_table_meta_embedding` |
| `whitelisted BOOLEAN NOT NULL DEFAULT TRUE` | **表级白名单标志（2026-09-20 新增）**：TRUE=对 AI 开放。启动时 `ADD COLUMN IF NOT EXISTS` 自动补列（[L68-L71](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L68-L71)），存量表默认 TRUE 平滑上线；`upsert` 刻意不写该列（[L88-L93](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L88-L93)）——新表走默认值开放，存量表冲突更新时不覆盖管理员手工关闭的标志 |

### 4.4 老数据兼容口径

统一用 `COALESCE(file_name, source)` 作为"文件名"口径（Mapper、PgVectorStore 的删/查、reindex 分组 SQL 三处一致），因为 `file_name` 列是后加的，历史数据的文件名在 `source` 列。

---

## 五、接口清单

### 5.1 [`RagController`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/rag/RagController.java#L33-L36)（`/ai-tdc/rag`）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/kb/list` | 当前用户可见知识库（含 `doc_count`） |
| POST | `/kb/create` | 创建知识库（未登录 401） |
| POST | `/kb/{id}/update` | 重命名/改描述 |
| DELETE | `/kb/{id}` | 删库（种子库不可删，返回 400） |
| GET | `/kb/{id}/docs` | 文件级元信息（chunk 数/字符数/更新时间） |
| GET | `/kb/{id}/doc/content` | 分块拼回的全文（预览） |
| GET | `/kb/{id}/doc/download` | 全文以附件下载（RFC 5987 文件名） |
| DELETE | `/kb/{id}/doc?filename=` | 删除某文件全部分块 |
| POST | `/kb/{id}/upload` | 上传文件入指定库 |
| GET | `/kb/example/preview` | 示例文档预览（classpath seed） |
| POST | `/upload`、`/upload-text`、`/chat` | 兼容旧接口 |
| GET | `/status` | 有登录用户时按可见库统计 doc 数 |
| DELETE | `/clear` | 清空全部分块 |
| POST | `/reindex` | **换 embedding 模型后全量重灌向量** |

### 5.2 [`TableMetaController`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/rag/TableMetaController.java#L27-L29)（`/ai-tdc/table-meta`）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/sync?missingOnly=` | 触发异步同步（`missingOnly=true` 时先补缺向量再增量跳过已有），返回 `started/status/hint` |
| GET | `/status` | `status` + `metaCount` |
| GET | `/big-tables?limit=` | 大表 Top N 清单（limit 夹在 1~100），供人工校对 LLM 描述 |

### 5.3 对话侧入口

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/ai-tdc/chat/send` | `ChatRequest.kbIds` 非空即启用 RAG |
| POST | `/ai-tdc/rag/chat` | 旧 RAG 流式问答（`DEFAULT_TOP_K=6`） |

---

## 六、值得学习的技术点

### ★ 6.1 子批拆分 + 顺序保证（BailianEmbeddingModel）

百炼 `text-embedding-v4` 单请求 `input` 上限 10 条（超限报 `InvalidParameter`）。[`embed(List)`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/BailianEmbeddingModel.java#L80-L91) 用 `subList(start, min(start+10, size))` 逐个调用并 `all.addAll(...)`，**顺序天然与输入一致**；`call(EmbeddingRequest)` 也统一走 `embed()`，避免内部调用方绕过子批拆分。

### ★ 6.2 只重试"值得重试"的错误

```java
// 仅限流(429)与服务端错误(5xx)重试;参数/鉴权等 4xx 错误重试无意义
if (status != 429 && status < 500) { ... throw e; }
```
同时把 `ResourceAccessException`（网络抖动）纳入重试，退避 `2000 * 2^attempt`。

### ★ 6.3 带 kbIds 过滤检索的 SQL 占位符顺序陷阱

```sql
SELECT content, source, chunk_index, file_name, heading, start_offset, end_offset,
       embedding::vector <=> ?::vector AS distance
FROM ai_td_rag_document
WHERE kb_id IN (?, ?)
ORDER BY embedding::vector <=> ?::vector
LIMIT ?
```
源码注释把"为什么会炸"写得很直白：

> `占位符实际顺序：SELECT 的 query vector → WHERE 的 kbIds → ORDER BY 的 query vector → LIMIT 的 topK`
> `直接按该顺序传参，避免 Long 类型的 kbId 被当作向量占位符导致 "cannot cast bigint to vector"`

并在入口打了一条排障日志（`参数个数 = kbIds.size() + 3`），出问题时能一眼看出参数数量对不对。

### ★ 6.4 `embedding::vector` 显式 cast 的两面性

历史环境建表时 pgvector 可能未安装，`embedding` 列落地成 `text`。因此读写两侧统一显式 cast：

- 写：`?::vector`（[`appendRow`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java#L100-L105)）
- 读：`embedding::vector <=> ?::vector`

代价见 §7.3。

### ★ 6.5 分块器的参数钳制与 headingPath

[`MarkdownChunker`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/MarkdownChunker.java#L35-L40)：
```java
this.chunkSize = Math.max(50, chunkSize);
this.overlap   = Math.max(0, Math.min(overlap, chunkSize / 2)); // overlap 不得超半块，防死循环式重叠
this.maxSize   = Math.max(chunkSize, maxSize);
```
`headingLevel` 严格按 Markdown 规范要求 `#` 后必须有空格/Tab，避免把 `#标签` 误判成标题；`updateHeadingPath` 用 `" > "` 拼接（如 `公司介绍 > 组织架构`），并通过 `kept[level-1] = title` 弹出同级及更深的旧标题。句子切分正则为 `(?<=[。.!?！？\n])\s*`（零宽断言，保留句末标点）。

### ★ 6.6 PDF 噪音清洗按"行频次"而非规则枚举

[`removeHeaderFooterLines`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PdfTextExtractor.java#L95-L114)：短行（≤30 字符）出现次数 ≥3 即判定为页眉页脚，删除。原理是页脚在 N 页文档出现 N 次，而封面大标题/章节标题最多 1~2 次，不会误伤——比逐条正则枚举更稳。

### ★ 6.7 表元数据 `searchAsText`：返回"给模型看的文本"而不是 JSON

[`TableMetaStore.searchAsText`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L121-L154) 输出形如：

```
与问题最相关的 5 张表：
- view_data.dmh_track_play_log_day【亿级大表：…】
  用途：按天统计歌曲播放量
  业务域：播放日志；行数约：1230000000；关键词：播放量,播放日志
下一步：对候选表用 describeTable 查看列结构，确认关联字段后再写 SQL。
```

末尾直接给出"下一步"，把工具编排意图写进工具输出，降低模型乱试的概率。空元数据时也有降级提示（引导用 `listDbTables`）。

### ★ 6.8 `guardSql` 七道防线

| 防线 | 实现 |
|------|------|
| 去尾分号后仍含 `;` | 拒绝（防多语句） |
| 必须以 `SELECT` / `WITH` 开头 | `^(SELECT\|WITH)\b` |
| 写操作/运维关键词黑名单 | `INSERT\|UPDATE\|DELETE\|DROP\|ALTER\|CREATE\|TRUNCATE\|GRANT\|REVOKE\|RENAME\|OPTIMIZE\|EXCHANGE\|DETACH\|ATTACH\|KILL\|SET\|SYSTEM\|USE\|INTO\|COPY` |
| FROM/JOIN 库前缀白名单 | `ai.tdc.dbquery.allowed-databases`（代码默认 `view_data,center_data`，application.yml 已扩为 center-data 在用的 8 库） |
| **表级白名单（2026-09-20 新增）** | FROM/JOIN 引用的全部物理表必须在 `ai_td_table_meta.whitelisted=true` 清单内（[`L251-L268`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L251-L268)）：先抹掉字符串字面量再提取表引用、排除 CTE 别名，逐表校验；可用 `ai.tdc.dbquery.table-whitelist-enabled` 关闭 |
| 长度上限 | >4000 字符拒绝 |
| 无 LIMIT 强制包一层 | `SELECT * FROM (…) AS _guarded LIMIT maxRows` |

执行侧只保留 `guardSql` 的无 LIMIT 强制包一层（`LIMIT maxRows=200`）：**不下发任何驱动 setting**（`setMaxRows` / `setQueryTimeout` 会被 clickhouse-jdbc 转成 `max_result_rows` / `max_execution_time` 查询级 setting，被只读账号 `readonly=1` 以 Code 164 拒绝，2026-09-20 已移除，执行超时改由账号 profile 端承担）；调用审计由 `ToolCallbackEventWrapper` 统一落 `ai_td_mcp_tool_log`（2026-09-22 由工具类自埋点改为出口唯一埋点）。

### ★ 6.9 独立懒加载 ClickHouseDataSource（2026-09-20 由 HikariCP 改造）

[`DbQueryTools.jdbcTemplate()`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L190-L210) 用 `volatile` + 双检锁懒建驱动自带的 `com.clickhouse.jdbc.ClickHouseDataSource`：ClickHouse 直查是可选能力，配置缺失只影响该工具，不牵连主数据源。

**为什么弃用 HikariCP**：Hikari 建连时无条件调 `connection.setReadOnly()`，clickhouse-jdbc 0.6.0 驱动实现会把该调用转成会话设置修改，被只读账号（`centerdata_r` 的 readonly profile）拒绝（`Cannot change the setting on a read-only connection`），连接池初始化直接失败。驱动自带 `ClickHouseDataSource` 走 HTTP 连接、轻量、无池初始化动作，天然绕开该冲突。

附带噪音：clickhouse-jdbc 0.6.0 缺 `org.apache.hc.core5` 依赖时每次建连打 WARN 并 fallback 到 `HTTP_URL_CONNECTION`，功能正常，属可接受噪音。

### ★ 6.10 种子知识库异步初始化

[`RagService.onApplicationReady`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L95-L104) 用 `Schedulers.boundedElastic().schedule(...)` 把"建库 + 灌种子文档（需要调 embedding）"挪出启动主线程，失败只 warn，不阻塞应用就绪。种子文件：
- [`resources/seed/enterprise-handbook.md`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/seed/enterprise-handbook.md)（太合音乐集团企业知识手册）
- [`resources/seed/knowledge-example.md`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/seed/knowledge-example.md)（上传格式最佳实践模板）

### ★ 6.11 检索轨迹全量落事件流

[`logRagRetrieval`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L98-L120) 无论 `hit/empty/error` 都写 `rag_retrieval` 事件：`status`、`error_message`、`chunk_count`，以及每条 chunk 的 `file_name/chunk_index/distance/preview(前 200 字符)`。既支撑排障（"为什么这次没用上知识库"），也支撑 Recall@K 评测与整轮回放。

---

## 七、已知问题 / 技术债 / 注意事项

### 7.1 两处 `DEFAULT_TOP_K` 口径不一致 ⚠

| 位置 | 值 | 场景 |
|------|-----|------|
| [`RagService.DEFAULT_TOP_K`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L49) | 6 | 旧接口 `POST /ai-tdc/rag/chat` |
| [`ChatUserMessageService.DEFAULT_TOP_K`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatUserMessageService.java#L30-L31) | 4 | 主链路 `/ai-tdc/chat/send` |

主对话链路走的是 4，而 RagService 注释里那段"4 条会被双主题挤出、提到 6 才够"的结论只对旧接口生效。建议收口为一个常量（或配置项），避免"改了一处没生效"。

### 7.2 `RagChunkProperties` 的配置项在 yml 里根本没配

全仓检索 `ai.tdc.rag.chunk` 只命中 [RagChunkProperties.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagChunkProperties.java#L18) 自身；当前唯一配置文件 `application.yml` 中没有该段（项目已于 2026-09-16 脱离 Nacos，不存在其它配置来源）。也就是说 **size=500 / overlap=50 / headingAware=true / maxSize=2000 全部是代码默认值**，想调参只能改代码或补配置。

### 7.3 `embedding::vector` 显式 cast 可能让 HNSW 索引退化

`ORDER BY embedding::vector <=> ?::vector` 中的表达式 cast 会让优化器难以直接使用 `hnsw (embedding vector_cosine_ops)` 索引（等价于"对索引列做运算"），大概率退化为顺序扫描 + 排序。这是为兼容历史 `text` 列付出的代价；若确认列的 `atttypmod` 已是 `vector(1536)`，去掉 cast 可以恢复索引加速。当前数据量下可接受。

### 7.4 最终失败前仍会多睡一次退避

[`embedBatch`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/BailianEmbeddingModel.java#L127-L151) 的循环是 `attempt <= MAX_RETRIES`（共 4 次尝试），HTTP 异常分支在 `attempt == MAX_RETRIES` 时仍会调用 `waitBeforeRetry` 再抛出，即最后一次失败会白等 `2000 * 2^3 = 16s`（网络异常分支已在等待前提前 `throw`，不受影响）。不是正确性问题，但会拖慢失败返回。

### 7.5 `PostgreSQL` 折叠别名 → Map key 必须按下划线取

[`RagDocumentMapper.xml#listDocMetaByKbId`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/RagDocumentMapper.xml#L86-L99) 明确注释："PostgreSQL 会把未加引号的别名折叠为小写，所以统一用下划线命名"。对应 [`RagService.listKbDocuments`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L249-L270) 用 `row.get("chunk_count")` / `row.get("total_chars")` / `row.get("updated_at")` 取值并做 `toInt/toLong` 兜底。改这段 SQL 时必须同步改 Java 取值，否则会静默拿到 null。

### 7.6 `reindexAll` 无并发保护、且是全同步阻塞调用

[`POST /ai-tdc/rag/reindex`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/rag/RagController.java#L196-L206) 直接同步执行 `reindexAll()`（逐文件、逐批调 embedding）。对比 `TableMetaSyncService` 用了 `AtomicBoolean` + `CompletableFuture` 防重入，这里没有任何防护：重复点击会并发重灌同一批文件。生产使用前建议加锁或改异步 + 进度查询。

### 7.7 其他注意点

- **embedding 模型与查询必须同源**：`reindexAll` 的 javadoc 已写明"入库与查询必须使用同一 embedding 模型，否则新旧向量空间不一致、检索失真"，换模型后**必须**执行一次 `/reindex`；
- **分块正文被改写过**：入库时 `content` 已被拼上 `【heading】` 前缀（[`buildDocsFromChunks`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L549-L552)），重灌时"原样 embed，不再二次拼接"；因此从库里读出来的 `content` 与原文不完全一致；
- **检索失败不抛异常**：`retrieve` 返回 `RagRetrievalResult.error(...)`，由调用方决定降级（当前都降级为"无上下文"），错误信息通过事件流可追溯；
- **删除知识库是软删 + 硬删分块**：`deleteKb` 里 `docMapper.deleteByKbId`（物理删分块）+ `kbMapper.softDelete`（逻辑删库），种库 `is_seed=1` 直接拒绝；
- **ClickHouse 权限已用只读账号，但非 AI 专用**：连接账号为 center-data 现有只读账号（`centerdata_r`，readonly profile），SQL 守卫之上有了数据库层兜底；`DbQueryTools` javadoc 仍标注 TODO——后续替换为 AI 专用只读账号，实现按 AI 独立控权与审计。

### 7.8 表级白名单与增量补向量的语义边界（2026-09-20 新增）

- **fail-open 兜底是有意设计**：[`whitelistedTables()`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L215-L239) 读取 PG 失败时返回 null 放行（不因元数据库抖动把全部问数打断）；元数据未同步（空表）时 `whitelistActive()=false` 同样放行，避免整库对 AI 不可见不可查。代价是元数据库故障窗口内白名单防线暂时失效，依赖 SQL 守卫 + 只读账号兜底；
- **白名单 60 秒缓存**：管理员 `UPDATE ai_td_table_meta SET whitelisted=...` 后最多 60 秒生效，无需重启（`WHITELIST_TTL_MS = 60_000`，[L197](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L197)）；
- **缺向量严禁走全量 LLM 流程**：`missingOnly=true` 增量同步先执行 `fillMissingEmbeddings` 只补向量；若误触发全量流程会用 LLM 新描述**覆盖人工校对结果**，这是该功能的最高红线（见 §2.4）。