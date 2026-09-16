# 数据沙箱与 SQL 安全守卫

> **板块定位**：AI 在对话中抓取的网页数据如何落地成"数据集 + JSON 行"，以及深度思考模式下让 AI 直连 ClickHouse 查数时，应用层如何用 SQL 守卫 + 执行约束 + 审计日志三层防线保证只读安全。
> **关键源码目录**：`com/aitdc/service/sandbox`、`com/aitdc/mcp/tool`（`SandboxTools` / `CrawlerTools` / `DbQueryTools` / `TableExploreTools` / `LocalToolSupport`）、`com/aitdc/rag/TableMetaStore`、`com/aitdc/service/scheduler`、`com/aitdc/service/crawler`
> **阅读难度**：★★☆

---

## 一、整体设计

该板块实际包含**两条互不耦合的能力**，却常被合并描述，需要先拆开看：

1. **数据沙箱（Sandbox）**：面向"任意 URL 抓取 → 结构化落库 → 后续查询/删除"的轻量数据暂存区。真实形态是 **数据集（dataset）+ 数据行（record）两层结构**，两张表都存在 `ai_tdc` 这一个 PostgreSQL 库里（见 [AiTdcDataSourceConfig.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/datasource/AiTdcDataSourceConfig.java#L53-L75) 与测试环境配置 [ai-tdc-test.yaml](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/nacos/ai-tdc-test.yaml#L45-L49) 的 `jdbc:postgresql://.../ai_tdc`）。**没有 Schema 隔离、没有 `SET search_path`、没有 `user_` 前缀限制**。
2. **SQL 安全守卫（guardSql）**：属于 `DbQueryTools`，"深度思考"预设下给 AI 的只读数据库直查通道。守卫只做**应用层正则白名单/黑名单**，真正的兜底依赖数据库只读账号。

两条链路的公共基座是 [LocalToolSupport.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/LocalToolSupport.java#L32-L51)：所有本地工具（沙箱、爬虫、直查、表探索、定时任务）都通过 `run(toolName, input, action)` 包裹执行体，统一记录"耗时 / 成功失败 / 错误信息"到 tool 日志表，日志写入失败只 `warn`，不污染工具结果。

设计取舍上，沙箱刻意"做薄"：**不建模字段、不做类型校验、不建索引以外的约束**，整条记录就是一个 `content_json`（TEXT）。代价是无法做字段级 SQL 查询，收益是任意网站、任意结构都能立刻落库，且不需要为每种数据源建表。

---

## 二、核心流程

### 2.1 抓取入库（对话触发）

```
用户："把这个 URL 的数据抓下来存起来"
  → 模型调用 fetchAndSave(url, dataset_name, remark)
      → SandboxService.ensureDataset(datasetName, url, remark, null)   // 同名复用，否则新建
      → HtmlCrawlerService.fetchText(url)                              // HtmlUnit 无头浏览器正文
      → 手工 JSON 转义（escape）
      → SandboxService.appendRecords(datasetId, List.of(json))         // 逐条 insert
```

`ensureDataset` 的 creator 允许为空，为空时缺省写成 `"ai-tdc"`（见 [SandboxService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/sandbox/SandboxService.java#L37-L49)）。转义用的是 `CrawlerTools` 内部私有方法 `escape`，只对 `"` 与 `\` 加反斜杠（[CrawlerTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/CrawlerTools.java#L66-L79)）——**这是手工拼 JSON，不是 Jackson 序列化**，风格上偏原始（见第七节）。

### 2.2 沙箱读取与删除

- `list_datasets`：`SandboxService.listDatasets()` → `selectAll`（`is_deleted = 0`，按 `created_at DESC, id DESC`）。
- `query_dataset`：先 `findDataset(name)` 拿 id，再 `listRecords(id)` 取全部行，**没有分页、没有 limit**，全量拼成文本返回给模型。
- `delete_dataset`：`deleteDataset(id)` **先物理删行（`DELETE FROM ai_td_sandbox_record`），再逻辑删数据集（`UPDATE ... is_deleted = 1`）**。这是一个刻意的非对称设计：数据行是纯附属物，逻辑删除没有业务价值；数据集主表保留逻辑删除，便于追溯"曾经建过哪些数据集"。

### 2.3 定时抓取入沙箱

`TaskSchedulerManager` 用 `ThreadPoolTaskScheduler`（poolSize=4，线程前缀 `ai-tdc-task-`）+ `CronTrigger` 维护任务，`@PostConstruct` 时扫描 `status = enabled` 的任务注册（[TaskSchedulerManager.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/scheduler/TaskSchedulerManager.java#L56-L62)）。

`buildRunnable` 里对 `task_type = crawl_save` 且 `target_dataset_id != null` 的任务，抓取正文后拼一条 JSON（含 `crawled_at`、`page_text`）追加进目标数据集，随后回写 `last_run_at`（[TaskSchedulerManager.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/scheduler/TaskSchedulerManager.java#L103-L130)）。

一个易忽略的兼容细节：`normalizeCron` 会把用户传入的 **5 段 cron 自动补秒位为 `0 `**，因为 Spring `CronTrigger` 要求 6 段（[TaskSchedulerManager.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/scheduler/TaskSchedulerManager.java#L132-L139)）。

### 2.4 AI 自然语言问数三步法

深度思考模式下，AI 查 ClickHouse 的推荐路径是"**搜表 → 学结构 → 查数据**"：

```
① searchTables(query)   → TableMetaStore.searchAsText   → 向量检索 ai_td_table_meta（hnsw 索引）
② describeTable(table)  → dbQueryTools.jdbcTemplate()   → 查 ClickHouse system.columns
③ queryDb(sql)          → guardSql(sql) → JdbcTemplate  → 执行并紧凑输出
```

`TableExploreTools.searchTables` 直接委托 `tableMetaStore.searchAsText(query, 5)`（[TableExploreTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L43-L50)），元数据表由 `TableMetaSyncService` 离线用 LLM 生成。`describeTable`/`listDbTables` 通过 `DbQueryTools.jdbcTemplate()` **复用同一个连接池**，不重复建连（[TableExploreTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L83-L112)）。

`queryDb` 的结果输出刻意做成"**首行列名 + 逐行紧凑文本**"（` | ` 分隔），并统计耗时；数组/集合类型（ClickHouse Array 经 JDBC 映射成 `String[]`）用 `formatValue` 转成 `[a, b]`，避免返回 `[Ljava.lang.String;@xxx`（[DbQueryTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L104-L140)）。

### 2.5 SQL 守卫决策流

`guardSql` 是**逐条 return/throw 的卫语句链**（[DbQueryTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L195-L233)），顺序为：

```
1. 空校验
2. 去掉尾分号 → 若仍含 ";"          → 拒绝（防多语句，ClickHouse 允许 ; 批量执行）
3. 必须匹配 ^(SELECT|WITH)\b        → 否则拒绝
4. 黑名单关键词命中                  → 拒绝
5. 长度 > 4000                      → 拒绝
6. FROM/JOIN 后的 库名. 前缀不在白名单 → 拒绝
7. 已带 LIMIT n 则原样；否则包一层
   SELECT * FROM (<sql>) AS _guarded LIMIT <maxRows>
```

执行层再加两道约束：`template.setMaxRows(maxRows)` 截断、`template.setQueryTimeout(timeoutSeconds)` 超时（[DbQueryTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L93-L101)）。默认 `max-rows=200`、`timeout-seconds=30`、`allowed-databases=view_data,center_data`，均由 Nacos 配置注入。

---

## 三、核心类与关键方法

### 3.1 沙箱服务与模型

| 类.方法 | 位置（文件:行号） | 职责 |
| --- | --- | --- |
| `SandboxService.ensureDataset` | [SandboxService.java#L37-L49](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/sandbox/SandboxService.java#L37-L49) | 按 name 复用/新建数据集，creator 缺省 `ai-tdc` |
| `SandboxService.appendRecords` | [SandboxService.java#L54-L64](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/sandbox/SandboxService.java#L54-L64) | 逐条 insert JSON 行（流式，跳过空串） |
| `SandboxService.listDatasets` | [SandboxService.java#L69-L71](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/sandbox/SandboxService.java#L69-L71) | 列全部未删除数据集 |
| `SandboxService.findDataset` | [SandboxService.java#L76-L78](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/sandbox/SandboxService.java#L76-L78) | 按名称查数据集 |
| `SandboxService.listRecords` | [SandboxService.java#L83-L88](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/sandbox/SandboxService.java#L83-L88) | 按 datasetId 取全部行（无分页） |
| `SandboxService.deleteDataset` | [SandboxService.java#L93-L99](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/sandbox/SandboxService.java#L93-L99) | 先物理删行，再逻辑删数据集 |
| `SandboxDataset` | [SandboxDataset.java#L11-L20](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/model/SandboxDataset.java#L11-L20) | 数据集实体（id/name/sourceUrl/remark/creator/isDeleted/时间） |
| `SandboxRecord` | [SandboxRecord.java#L11-L16](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/model/SandboxRecord.java#L11-L16) | 数据行实体（id/datasetId/contentJson/createdAt） |

### 3.2 沙箱 / 爬虫 / 表探索工具

| 类.方法 | 位置（文件:行号） | 职责 |
| --- | --- | --- |
| `SandboxTools.listDatasets` | [SandboxTools.java#L33-L50](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SandboxTools.java#L33-L50) | `@Tool`：列出数据集（ID/名称/来源URL） |
| `SandboxTools.queryDataset` | [SandboxTools.java#L52-L72](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SandboxTools.java#L52-L72) | `@Tool`：按名称查数据集全部行 |
| `SandboxTools.deleteDataset` | [SandboxTools.java#L74-L87](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SandboxTools.java#L74-L87) | `@Tool`：按名称删数据集及全部行 |
| `CrawlerTools.fetchUrl` | [CrawlerTools.java#L39-L45](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/CrawlerTools.java#L39-L45) | `@Tool`：抓取 URL 返回正文（不入库） |
| `CrawlerTools.fetchAndSave` | [CrawlerTools.java#L51-L64](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/CrawlerTools.java#L51-L64) | `@Tool`：抓取 → 转义 → 追加进数据集 |
| `CrawlerTools.escape` | [CrawlerTools.java#L66-L79](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/CrawlerTools.java#L66-L79) | 手工 JSON 字符串转义（仅 `"` 与 `\`） |
| `TableExploreTools.searchTables` | [TableExploreTools.java#L43-L50](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L43-L50) | `@Tool`：向量检索元数据表定位候选表 |
| `TableExploreTools.listDbTables` | [TableExploreTools.java#L52-L81](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L52-L81) | `@Tool`：列库表清单（过滤 `.inner%`） |
| `TableExploreTools.describeTable` | [TableExploreTools.java#L83-L112](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L83-L112) | `@Tool`：查 `system.columns` 看列结构 |
| `LocalToolSupport.run` | [LocalToolSupport.java#L32-L42](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/LocalToolSupport.java#L32-L42) | 统一埋点：计时 + 成功/失败落日志 |

### 3.3 SQL 守卫与直查

| 类.方法 | 位置（文件:行号） | 职责 |
| --- | --- | --- |
| `DbQueryTools.queryDb` | [DbQueryTools.java#L86-L121](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L86-L121) | `@Tool`：守卫 → 设 maxRows/timeout → 执行 → 紧凑输出 |
| `DbQueryTools.guardSql` | [DbQueryTools.java#L195-L233](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L195-L233) | SQL 守卫：单语句 + SELECT/WITH + 黑名单 + 库白名单 + 强制 LIMIT |
| `DbQueryTools.FORBIDDEN_KEYWORDS` | [DbQueryTools.java#L43-L46](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L43-L46) | 写/DDL/运维关键词黑名单（词边界，忽略大小写） |
| `DbQueryTools.SELECT_START` | [DbQueryTools.java#L49](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L49) | `^(SELECT|WITH)\b` 开头校验 |
| `DbQueryTools.HAS_LIMIT` | [DbQueryTools.java#L52](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L52) | 判断是否已带 `LIMIT n` |
| `DbQueryTools.DB_QUALIFIED_TABLE` | [DbQueryTools.java#L55-L57](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L55-L57) | 捕获 `FROM/JOIN db.` 的库前缀 |
| `DbQueryTools.resolveDatabase` | [DbQueryTools.java#L146-L158](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L146-L158) | 库名解析 + 白名单校验（供表探索工具复用） |
| `DbQueryTools.jdbcTemplate` | [DbQueryTools.java#L161-L187](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L161-L187) | 独立懒加载 Hikari 池（双重检查 + `volatile`） |
| `DbQueryTools.formatValue` | [DbQueryTools.java#L127-L140](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L127-L140) | 数组/集合/NULL 的可读化（防 `[Ljava...@xxx`） |
| `TableMetaStore.searchAsText` | [TableMetaStore.java#L105-L112](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L105-L112) | 向量检索 `ai_td_table_meta` 返回文本 |

### 3.4 定时抓取

| 类.方法 | 位置（文件:行号） | 职责 |
| --- | --- | --- |
| `TaskSchedulerManager.init` | [TaskSchedulerManager.java#L56-L62](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/scheduler/TaskSchedulerManager.java#L56-L62) | 初始化池（poolSize=4，`ai-tdc-task-`）并加载 enabled 任务 |
| `TaskSchedulerManager.buildRunnable` | [TaskSchedulerManager.java#L103-L130](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/scheduler/TaskSchedulerManager.java#L103-L130) | 抓取 + `crawl_save` 入库 + 回写 `last_run_at` |
| `TaskSchedulerManager.normalizeCron` | [TaskSchedulerManager.java#L132-L139](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/scheduler/TaskSchedulerManager.java#L132-L139) | 5 段 cron 自动补秒位 |
| `HtmlCrawlerService.fetchText` | [HtmlCrawlerService.java#L37-L60](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/crawler/HtmlCrawlerService.java#L37-L60) | HtmlUnit 无头抓正文，上限 60000 字符 |

### 3.5 黑名单关键词全文（`FORBIDDEN_KEYWORDS`）

```
INSERT | UPDATE | DELETE | DROP | ALTER | CREATE | TRUNCATE | GRANT | REVOKE | RENAME |
OPTIMIZE | EXCHANGE | DETACH | ATTACH | KILL | SET | SYSTEM | USE | INTO | COPY
```

> 注：`INTO` 被列入黑名单，因此 `SELECT ... INTO OUTFILE` 这类导出语句也会被拦；但同时也意味着合法的 `WITH ... AS (SELECT ... )` 不受影响（`INTO` 需整体词边界命中）。

---

## 四、数据模型与表结构

### 4.1 `ai_td_sandbox_dataset`（数据集主表）

建表脚本：[ai-tdc-postgres.sql#L143-L167](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/ai-tdc-postgres.sql#L143-L167)

| 列 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGSERIAL PK | 主键 |
| `name` | VARCHAR(100) NOT NULL | 数据集名称（同名复用） |
| `source_url` | VARCHAR(500) | 数据来源 URL |
| `remark` | VARCHAR(255) | 备注 |
| `creator` | VARCHAR(100) | 创建者，缺省 `ai-tdc` |
| `is_deleted` | SMALLINT NOT NULL DEFAULT 0 | 逻辑删除 |
| `created_at` / `updated_at` | TIMESTAMP NOT NULL | 时间戳 |

索引：`idx_sandbox_dataset_name (name)`。

### 4.2 `ai_td_sandbox_record`（数据行表）

建表脚本：[ai-tdc-postgres.sql#L169-L185](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/ai-tdc-postgres.sql#L169-L185)

| 列 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGSERIAL PK | 主键 |
| `dataset_id` | BIGINT NOT NULL | 所属数据集（应用层维护，**无外键**） |
| `content_json` | TEXT NOT NULL | 结构化内容，JSON 字符串 |
| `created_at` | TIMESTAMP NOT NULL | 创建时间（**无 updated_at**，行不可变） |

索引：`idx_sandbox_record_dataset_id (dataset_id)`。

Mapper 与 XML 严格单表一对一：
- [SandboxDatasetMapper.xml](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SandboxDatasetMapper.xml#L21-L53)：`insert` / `selectById` / `selectByName` / `selectAll` / `softDelete`
- [SandboxRecordMapper.xml](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SandboxRecordMapper.xml#L17-L35)：`insert` / `selectByDatasetId` / `deleteByDatasetId`

### 4.3 ClickHouse 元数据表（问数链路，非沙箱）

`ai_td_table_meta` 由 [TableMetaStore](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L43-L66) 启动时 `CREATE TABLE IF NOT EXISTS` 自建，含向量列 + `hnsw (embedding vector_cosine_ops)` 索引；`searchAsText` 用它做语义检索。该表位于 `ai_tdc` 库，与 ClickHouse 业务库 `view_data` / `center_data` 分离。

---

## 五、接口清单

### 5.1 MCP `@Tool`（非 HTTP，模型可见）

| 工具名 | 参数 | 说明 |
| --- | --- | --- |
| `listDatasets` | 无 | 列出沙箱数据集 |
| `queryDataset` | `dataset_name` | 查某数据集全部行 |
| `deleteDataset` | `dataset_name` | 删数据集及其全部行 |
| `fetchUrl` | `url` | 抓 URL 正文（不入库） |
| `fetchAndSave` | `url`, `dataset_name`, `remark?` | 抓取并入库沙箱 |
| `searchTables` | `query` | 向量检索候选表 |
| `listDbTables` | `database?` | 列库表清单 |
| `describeTable` | `tableName`, `database?` | 看列结构 |
| `queryDb` | `sql` | 执行只读 SELECT |

### 5.2 定时抓取 HTTP 接口（`SchedulerController`，`/ai-tdc/scheduler`）

| 方法 | 路径 | 位置 |
| --- | --- | --- |
| GET | `/ai-tdc/scheduler/tasks` | [SchedulerController.java#L48-L54](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/scheduler/SchedulerController.java#L48-L54) |
| POST | `/ai-tdc/scheduler/tasks`（固定 `crawl_save` 类型） | [SchedulerController.java#L59-L69](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/scheduler/SchedulerController.java#L59-L69) |
| POST | `/ai-tdc/scheduler/tasks/{id}/disable` | [SchedulerController.java#L74-L79](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/scheduler/SchedulerController.java#L74-L79) |
| POST | `/ai-tdc/scheduler/tasks/{id}/enable` | [SchedulerController.java#L84-L89](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/scheduler/SchedulerController.java#L84-L89) |
| DELETE | `/ai-tdc/scheduler/tasks/{id}` | [SchedulerController.java#L94-L99](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/scheduler/SchedulerController.java#L94-L99) |

> **沙箱自身没有独立的 HTTP CRUD 接口**：数据集的增删查全部通过 MCP 工具完成，前端不直接访问沙箱表。

### 5.3 关键配置项

配置落在 Nacos（[ai-tdc-test.yaml#L116-L128](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/nacos/ai-tdc-test.yaml#L116-L128)）：

| 配置项 | 默认值 | 作用 |
| --- | --- | --- |
| `ai.tdc.dbquery.url` | 空（未配置则直查不可用） | ClickHouse JDBC URL |
| `ai.tdc.dbquery.username` / `password` | — | 数据库账号（当前沿用只读账号 `wangyi_wr`） |
| `ai.tdc.dbquery.max-rows` | 200 | 截断行数 + 无 LIMIT 时的强制 LIMIT |
| `ai.tdc.dbquery.timeout-seconds` | 30 | 单条 SQL 超时 |
| `ai.tdc.dbquery.allowed-databases` | `view_data,center_data` | 库前缀白名单 |

---

## 六、值得学习的技术点

★ **1. 守卫失败态用"卫语句链"而非嵌套 if**——`guardSql` 每步独立校验、独立抛错，新增规则只需追加一段，不会破坏既有判断（`DbQueryTools.java#L195-L233`）。

★ **2. 无 LIMIT 时用"包子查询"而不是追加 LIMIT**——`SELECT * FROM (<sql>) AS _guarded LIMIT n`，对 `UNION` / `ORDER BY` / 多层嵌套场景都稳定；直接在尾部拼 `LIMIT` 会在 SQL 已有 `OFFSET` 或注释时出错（`DbQueryTools.java#L228-L232`）。

★ **3. 子查询别名用 `_guarded` 带下划线前缀**——规避与业务表名撞名，同时一眼能看出是守卫注入的。

★ **4. 独立懒加载连接池 + 双重检查 + `volatile`**——直查用的是独立 Hikari 池（poolName `ai-tdc-dbquery`，`maximumPoolSize=4`、`minimumIdle=0`），**配置错误只影响直查工具，不影响主数据源**；`volatile` + `synchronized` 双重检查是标准的 DCL 写法，且 `minimumIdle=0` 保证不查时几乎不占连接（`DbQueryTools.java#L161-L187`）。

★ **5. 上下文预算意识**——`queryDb` 输出"首行列名 + 逐行 ` | ` 拼接"，比 Jackson 转 JSON 省大量 token；`searchTables`、`describeTable` 也都输出紧凑文本而非结构化 JSON。同理 `HtmlCrawlerService` 抓正文上限 60000 字符、元信息截断。

★ **6. 元数据当"索引层"用**——不靠浏览全表清单定位，而是把表的中文描述/业务域/关键词离线向量化进 `ai_td_table_meta`，在线只做向量检索，把"选表"从 O(表数量) 降到 O(1) 次检索。

★ **7. 工具统一基类埋点**——`LocalToolSupport.run` 用 `Supplier<String>` 包住执行体，把"计时 + 状态 + 错误"收敛到一处，日志失败 `try/catch` 后 `warn`，**审计能力不会反过来拖垮主链路**（`LocalToolSupport.java#L32-L51`）。

★ **8. 删除粒度按语义设计**——沙箱"行物理删、主表逻辑删"是不对称但合理的：附属明细无追溯价值，主表保留"曾建过"的痕迹。

★ **9. 沙箱 `creator` 缺省值兜底**——`StringUtils.hasText(creator) ? creator : "ai-tdc"`，让对话触发（无用户上下文）与定时任务（有 targetDatasetId 无 creator）两条链路共用同一入口。

---

## 七、已知问题 / 技术债 / 注意事项

### 7.1 与项目根目录文档的**重大表述差异（务必以此源码为准）**

`ai-tdc/功能文档.md` 与 `ai-tdc/DELIVERY.md` 声称：

- 数据沙箱为 **"PostgreSQL Schema 多租户隔离"**：每个用户独立 Schema（如 `ws_fanzongxuan` / `ws_1`）、通过 `SET search_path TO ws_{userId}` 切换上下文、用户自建表必须 `user_` 前缀、列类型白名单；
- 存在**数据权限申请**能力：`POST/GET/DELETE /ai-tdc/data-permissions`、审批管理员配置项 `ai-tdc.permission.admin-user-id`。

**经核实，以上内容在 `ai-tdc-backend` 当前代码中均不存在：**

| 文档声称 | 代码实情 |
| --- | --- |
| `ws_<userId>` Schema 多租户隔离 | **不存在**；`com.aitdc.workspace` 包不存在，无任何 `SET search_path` 调用 |
| `WorkspaceQueryService` 等工作区服务 | **不存在**；`service/` 下只有 `sandbox`、`crawler` 等包 |
| `/ai-tdc/data-permissions` 系列接口 | **不存在**；全仓无 `data-permissions` 字符串（除旧文档本身） |
| `ai-tdc.permission.admin-user-id` 审批管理员配置 | **不存在**于代码与 Nacos 配置；`service/permission` 包是 Backend API 能力权限，与"数据权限申请"无关 |
| 用户自建表 `user_` 前缀 + 列类型白名单 | **不存在**；沙箱只有 `dataset` + `record` 两张系统表，无用户建表能力 |

唯一残留痕迹：`AiTdcDataSourceConfig` 的 Mapper 扫描仍保留 `classpath:mapper/Workspace*.xml` 模式（[AiTdcDataSourceConfig.java#L66](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/datasource/AiTdcDataSourceConfig.java#L66)），但 `resources/mapper/` 下**没有任何 Workspace 开头的 XML**，属于历史遗留的死模式匹配，建议清理。

**真实形态**：单库 `ai_tdc`，`ai_td_sandbox_dataset` + `ai_td_sandbox_record` 两表，**无任何租户隔离**——`is_deleted` 之外没有 `user_id` / `creator` 维度的访问控制，任何登录用户都能通过 `list_datasets` / `query_dataset` 看到并读取他人数据集（`creator` 仅作记录、不参与过滤）。**这是当前最大的安全缺口**。

### 7.2 SQL 守卫的已知绕过风险

★ 风险但如实记录：`guardSql` **只做正则匹配，未剥离 SQL 注释与字符串字面量**，因此存在绕过面：

1. **注释绕过**：`FORBIDDEN_KEYWORDS` 用 `\b(...)\b` 全文匹配，若攻击者在关键词中间插入注释或采用 ClickHouse 特有的等价写法，黑名单可能失效；同时注明——守卫对"黑名单"采取的是**宁可误杀不可放过**策略，而非语义解析。
2. **黑名单是穷举式**：新增的 ClickHouse 写/运维语法（如 `SYSTEM` 之外的变体、新的表引擎操作）不在列表内即可能漏过。
3. **只有"库级白名单"，没有"表级授权白名单"**：`DB_QUALIFIED_TABLE` 只校验 `FROM/JOIN db.` 前缀，`view_data` / `center_data` 内**所有表**对 AI 全开放，无法按表授权、无法屏蔽敏感表；未加库前缀的单表查询（走连接默认库 `view_data`）连库校验都不触发。
4. **正则本身的可绕过面**：`HAS_LIMIT` 匹配 `LIMIT \d+`，`LIMIT 10 BY x`（ClickHouse 语法）会被识别为已带 LIMIT 而不追加限行——虽执行层 `maxRows` 仍会截断，但语义上与预期不同。
5. **执行层 `setMaxRows` 是 JDBC 层截断**，不是 SQL 层限制，对部分驱动/聚合场景的"先全量计算再截断"无效，超大结果集仍可能造成内存压力，真正的兜底只有 `queryTimeout`。
6. **账号复用**：文档已自认"沿用 center-data 现有账号，后续替换为 AI 专用只读账号"（`DbQueryTools` 类注释），当前 `view_data` 账号 `wangyi_wr` 的**实际权限边界未经代码校验**，只读保证来自数据库侧，而非应用层。

### 7.3 沙箱链路的其他技术债

- **手工拼 JSON**：`CrawlerTools.escape` 只处理 `"` 与 `\`，**未处理控制字符（`\n`、`\t`、`\u0000`）与已有 `\uXXXX` 序列**，正文含换行会产出非法 JSON 行；`TaskSchedulerManager.buildRunnable` 里又**重复实现了一份相同的转义逻辑**（[TaskSchedulerManager.java#L111-L118](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/scheduler/TaskSchedulerManager.java#L111-L118)），属明显重复代码，应统一抽成工具方法（或用 Jackson 序列化）。
- **`content_json` 是 TEXT 而非 JSONB**：无法用 PostgreSQL JSON 操作符按字段过滤/索引，只能整行读出由模型解析；也没有格式校验，非法 JSON 可入库。
- **`queryDataset` 无分页无上限**：数据集行数增长后会把全部 `content_json` 塞进模型上下文，存在上下文爆炸风险（与 `queryDb` 的 `maxRows` 形成反差）。
- **`deleteDataset` 无属主校验**：任何用户可删任意数据集。
- **`ai_td_sandbox_record` 无 `updated_at`**，与项目其它表规范不一致（行不可变可解释，但建表规范要求必备 `created_at` + `updated_at`）。
- **`dataset_id` 无外键**（符合项目"禁外键"规范），但也没有级联清理逻辑保证——目前仅靠 `deleteDataset` 手工先删行维持一致性，若直接删主表会产生孤儿行。
- **`ensureDataset` 按 `name` 复用**：不同用户用同名数据集会**互相追加到同一数据集**，且 `source_url` 以首次创建为准，后续不同 URL 抓取不会更新。
- **`searchTables` 强依赖离线同步**：`ai_td_table_meta` 未同步时只能返回引导文案，降级到 `listDbTables` 全表清单，此时上下文开销显著上升。
- **`DbQueryTools.queryDb` 每次调用 `new JdbcTemplate(dataSource)`**：虽然 `JdbcTemplate` 轻量，但每次新建仍属可避免的对象分配（可缓存单例）。