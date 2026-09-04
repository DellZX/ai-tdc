# RAG 知识库模块 — 代码走查与优化分析

> 分析日期：2026-09-03
> 相关文件：`RagService` / `PgVectorStore` / `MarkdownChunker` / `MiniMaxEmbeddingModel` / `RagChunkProperties`
> 链路：文档上传 → 分块 → Embedding → 向量入库 → 检索召回 → 回答生成

---

## 一、不足 · 发现的问题

按严重程度排序，每条给出【位置】和【原因】。

### P0（建议优先修）

**P0-1 向量列用 `text` 存储，绕过了 pgvector 索引能力**
- 位置：[PgVectorStore.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java) `add` / `search`。
- 证据：入库 `VALUES (... ?::vector)`、检索 `embedding::vector <=> ?::vector`，且 `search` 注释明确写了「embedding 列可能是 text 类型（建表时 pgvector 未安装）」。
- 问题：列类型不固定为 `vector`，每次查询都做 `::vector` cast，**无法建 HNSW/IVFFlat 索引**，检索等价于全表扫描距离计算。文档量大时响应劣化。启动只建了普通索引 `idx_rag_kb_file_chunk(kb_id, file_name, chunk_index)`，没有向量索引。
- 修复：把列改成真实 `vector(1536)` 类型（新建库/迁移时 `USING vector`），数据量大后建 HNSW 索引 `CREATE INDEX ... USING hnsw (embedding vector_cosine_ops)`。

**P0-2 向量入库逐条 INSERT（N+1 写放大）**
- 位置：[PgVectorStore.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java) `addAll` 内 `for` 循环调 `add()`。
- 问题：一个文档切成 100 块就 100 次 SQL round trip 和 100 次 `toPgVector` 序列化，上传大文档明显慢。
- 修复：`addAll` 改为单条多值 `INSERT INTO ... VALUES (...),(...),...` 批量提交（分段控制，如每 1000 行一批）。

### P1（显著影响效果）

**P1-1 检索无相似度阈值，无相关片段也会灌进上下文**
- 位置：[RagService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java) `retrieve`。
- 问题：直接取 `topK`，即使全部是低相关片段（如完全无关的领域词），也会拼进【参考文档】丢给 LLM，污染回答。
- 修复：按 `distance` 阈值过滤（如 cosine 距离 > 0.8 >= 丢弃），阈值内无命中就返回空上下文（`empty()`），LLM 纯知识回答并明示"知识库无相关内容"。

**P1-2 召回无去重/重排，topK 可能全部来自同一段反复**
- 位置：[PgVectorStore.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java) `search`。
- 问题：同一文件相邻 chunk 向量高度相似，topK 常被同一段落切成的小块占满，召回声低级。
- 修复：检索后做 MMR（最大边际相关）或按 `file_name+heading` 去重截断，再补足 topK；或改用 `topLevelK > topK` 预召回 + 重排裁剪。

**P1-3 分块以「字符数」而非「token 数」切分**
- 位置：[MarkdownChunker.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/MarkdownChunker.java)（`chunkSize` 为 int 字符数）。
- 问题：embedding 与 LLM 上下文都按 token 计费/限长，字符数切分不精确：中文一个字符 ≈ 1+ token，块可能超 embedding 输入上限，或上下文塞满 token。
- 修复：切分句集改按估算 token 累积（如 `text.length() 估算`），并给 `maxSize` 与 embedding 上限联动；`RagChat` 拼装【参考文档】时加总 token 截断保护。

### P2（健壮性/体验）

**P2-1 同文件重复上传会重复入库，无幂等**
- 位置：[RagService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java) `uploadTextToKb`。
- 问题：同一文件传两次产生两份 chunk，检索重复、文档列表多行同名。
- 修复：入库前按 `kb_id + file_name` 先删旧 chunk 再插入（或 upsert），保证幂等。

**P2-2 Embedding 单次全量批量，超大文档可能超单请求限额/超时**
- 位置：[RagService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java) `uploadTextToKb`（`embeddingModel.embed(List)`）。
- 问题：chunk 数量极大时单次批量调用有超时/限额风险。
- 修复：分批（如每 128 条），并对失败 chunk 可降级继续（当前整批失败会整体失败）。

**P2-3 上传链路非事务**
- 位置：[RagService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java) `uploadTextToKb`。
- 问题：embedding 已生成、`addAll` 写一半失败会留下不完整文档。`@Transactional` 目前只加在 `deleteKb`。
- 修复：`uploadTextToKb` 加 `@Transactional`，半写回滚。

---

## 二、已做对的地方（保留）

- **Embedding 区分 db/query 类型**：入库 `type=db`、查询 `type=query`，符合 MiniMax embedding 最佳实践。
- **heading 注入块首**：`【标题路径】+content` 前置上下文，提升 embedding 与检索语义质量。
- **公共降级**：`retrieve` 的 embedding / 检索异常返回 `error()` 而非抛异常，主链路稳定，且把失败原因写入事件流便于排障。
- **标题感知 + overlap + 长段二次切分**的分块策略清晰，`updateHeadingPath` 维护嵌套层级正确。

---

## 三、优化建议执行清单（按收益排序）

| 优先级 | 动作 | 涉及文件 | 状态 |
|--------|------|----------|------|
| P0 | 向量列改为 `vector(1536)`，规模上来后建 HNSW 索引 | 建表 SQL / `PgVectorStore` | 待办（受“禁止改列类型”规约约束，需走新列/迁移评估） |
| P0 | `addAll` 批量 INSERT 替代逐条 | `PgVectorStore` | ✅ 已落地（500/批多值 INSERT，编译通过、服务运行） |
| P1 | 检索加 `distance` 阈值过滤 | `RagService.retrieve` | 暂缓（L2 距离语义不直观，未臆造阈值） |
| P1 | MMR / 按来源去重的召回重排 | `RagService` / `PgVectorStore` | ✅ 已落地（预召回 ×3 + 按“文件+标题”每源限 2 块，实测来源多样化） |
| P1 | 分块与上下文按 token 估算、设上限 | `MarkdownChunker` / `RagService.ragChat` | 待办 |
| P2 | 上传幂等（先删后插 / upsert） | `RagService.uploadTextToKb` | ✅ 已落地（入库前按 `kb_id+file_name` 删旧分块，与入库同事务） |
| P2 | embedding 分批 + 失败降级 | `RagService` | ✅ 已落地（`EMBEDDING_BATCH_SIZE=128` 分批，失败抛异常由事务回滚） |
| P2 | 上传链路 `@Transactional` | `RagService` | ✅ 已落地（`uploadTextToKb` 加 `@Transactional`） |