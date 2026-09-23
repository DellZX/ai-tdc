# 数据沙箱与 SQL 安全守卫

> **板块定位**：AI 在对话中抓取的网页数据如何落地成"数据集 + JSON 行"，以及深度思考模式下让 AI 直连 ClickHouse 查数时，应用层如何用 SQL 守卫（库级 + 表级白名单）+ 执行约束 + 审计日志多层防线保证只读安全。
> **关键源码目录**：`com/aitdc/service/sandbox`、`com/aitdc/mcp/tool`（`SandboxTools` / `CrawlerTools` / `DbQueryTools` / `TableExploreTools`）、`com/aitdc/rag/TableMetaStore`、`com/aitdc/service/crawler`
> **阅读难度**：★★☆

---

## 一、整体设计

该板块实际包含**两条互不耦合的能力**，却常被合并描述，需要先拆开看：

1. **数据沙箱（Sandbox）**：面向"任意 URL 抓取 → 结构化落库 → 后续查询/删除"的轻量数据暂存区。真实形态是 **数据集（dataset）+ 数据行（record）两层结构**，两张表都存在 `ai_tdc` 这一个 PostgreSQL 库里（见 [AiTdcDataSourceConfig.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/datasource/AiTdcDataSourceConfig.java#L53-L75) 与全量配置 [application.yml#L52-L59](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/application.yml#L52-L59) 的 `jdbc:postgresql://.../ai_tdc`）。**没有 Schema 隔离、没有 `SET search_path`、没有 `user_` 前缀限制**。
2. **SQL 安全守卫（guardSql）**：属于 `DbQueryTools`，"深度思考"预设下给 AI 的只读数据库直查通道。守卫做**应用层正则黑名单 + 库级白名单 + 表级白名单**（表级清单来自 `ai_td_table_meta.whitelisted`），真正的兜底依赖数据库只读账号。

所有本地工具（沙箱、爬虫、直查、表探索）的调用审计不再由各自埋点，而是统一由 [ToolCallbackEventWrapper.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L357-L363) 在工具调用出口落库：记录"工具名 / 入参 / 结果 / 成功失败 / 耗时 / 错误信息 / 调用人"，写入失败只在 [McpToolLogService.log](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/McpToolLogService.java#L68-L72) 内 `warn`，不污染工具结果。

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

### 2.3 AI 自然语言问数三步法

深度思考模式下，AI 查 ClickHouse 的推荐路径是"**搜表 → 学结构 → 查数据**"，三步共享同一套表级白名单（`ai_td_table_meta.whitelisted`，60 秒缓存）：

```
① searchTables(query)   → TableMetaStore.searchAsText   → 向量检索 ai_td_table_meta（hnsw 索引，仅 whitelisted 表）
② describeTable(table)  → dbQueryTools.jdbcTemplate()   → 先校验白名单，再查 ClickHouse system.columns
③ queryDb(sql)          → guardSql(sql) → JdbcTemplate  → 库级 + 表级白名单校验后执行并紧凑输出
```

`TableExploreTools.searchTables` 直接委托 `tableMetaStore.searchAsText(query, 5)`（[TableExploreTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L43-L50)），检索 SQL 固定带 `AND whitelisted` 过滤（[TableMetaStore.java#L127](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L127)），元数据表由 `TableMetaSyncService` 离线用 LLM 生成。`listDbTables` 在元数据已同步时只列白名单内的表（[TableExploreTools.java#L68-L77](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L68-L77)），`describeTable` 对白名单外的表直接拒绝、不暴露其存在与结构（[L113-L118](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L113-L118)）；两者通过 `DbQueryTools.jdbcTemplate()` **复用同一个数据源**，不重复建连（[TableExploreTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L101-L141)）。

`queryDb` 的结果输出刻意做成"**首行列名 + 逐行紧凑文本**"（` | ` 分隔），并统计耗时；数组/集合类型（ClickHouse Array 经 JDBC 映射成 `String[]`）用 `formatValue` 转成 `[a, b]`，避免返回 `[Ljava.lang.String;@xxx`（[DbQueryTools.java#L137-L169](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L137-L169)）。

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
| `TableExploreTools.searchTables` | [TableExploreTools.java#L43-L50](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L43-L50) | `@Tool`：向量检索元数据表定位候选表（仅 whitelisted 表） |
| `TableExploreTools.listDbTables` | [TableExploreTools.java#L52-L99](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L52-L99) | `@Tool`：列库表清单（过滤 `.inner%` + 表级白名单过滤） |
| `TableExploreTools.describeTable` | [TableExploreTools.java#L101-L141](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java#L101-L141) | `@Tool`：查 `system.columns` 看列结构（白名单外直接拒绝） |


### 3.3 SQL 守卫与直查

| 类.方法 | 位置（文件:行号） | 职责 |
| --- | --- | --- |
| `DbQueryTools.queryDb` | [DbQueryTools.java#L111-L150](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L111-L150) | `@Tool`：守卫 → 执行（不下发任何驱动 setting）→ 紧凑输出 |
| `DbQueryTools.guardSql` | [DbQueryTools.java#L218-L275](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L218-L275) | SQL 守卫：单语句 + SELECT/WITH + 黑名单 + 库白名单 + 表级白名单 + 强制 LIMIT |
| `DbQueryTools.FORBIDDEN_KEYWORDS` | [DbQueryTools.java#L45-L48](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L45-L48) | 写/DDL/运维关键词黑名单（词边界，忽略大小写） |
| `DbQueryTools.SELECT_START` | [DbQueryTools.java#L51](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L51) | `^(SELECT|WITH)\b` 开头校验 |
| `DbQueryTools.HAS_LIMIT` | [DbQueryTools.java#L54](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L54) | 判断是否已带 `LIMIT n` |
| `DbQueryTools.DB_QUALIFIED_TABLE` | [DbQueryTools.java#L57-L59](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L57-L59) | 捕获 `FROM/JOIN db.` 的库前缀 |
| `DbQueryTools.TABLE_REF` / `CTE_ALIAS` / `STRING_LITERAL` | [DbQueryTools.java#L62-L71](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L62-L71) | 表级白名单解析用的三个正则：表引用（兼容反引号）、CTE 别名、字符串字面量 |
| `DbQueryTools.resolveDatabase` | [DbQueryTools.java#L175-L187](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L175-L187) | 库名解析 + 白名单校验（供表探索工具复用） |
| `DbQueryTools.jdbcTemplate` | [DbQueryTools.java#L190-L210](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L190-L210) | 独立懒加载数据源（驱动自带 `ClickHouseDataSource`，双重检查 + `volatile`） |
| `DbQueryTools.formatValue` | [DbQueryTools.java#L156-L169](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java#L156-L169) | 数组/集合/NULL 的可读化（防 `[Ljava...@xxx`） |
| `TableMetaStore.searchAsText` | [TableMetaStore.java#L114-L154](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L114-L154) | 向量检索 `ai_td_table_meta`（仅 whitelisted）返回文本 |
| `TableMetaStore.whitelistedTables` | [TableMetaStore.java#L215-L239](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L215-L239) | 60 秒缓存读白名单"库.表"集合；读取失败返回 null 走 fail-open |
| `TableMetaStore.isWhitelisted` | [TableMetaStore.java#L242-L248](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L242-L248) | 判断指定表是否开放（白名单未生效/读取失败时放行） |

### 3.4 黑名单关键词全文（`FORBIDDEN_KEYWORDS`）

```
INSERT | UPDATE | DELETE | DROP | ALTER | CREATE | TRUNCATE | GRANT | REVOKE | RENAME |
OPTIMIZE | EXCHANGE | DETACH | ATTACH | KILL | SET | SYSTEM | USE | INTO | COPY
```

> 注：`INTO` 被列入黑名单，因此 `SELECT ... INTO OUTFILE` 这类导出语句也会被拦；但同时也意味着合法的 `WITH ... AS (SELECT ... )` 不受影响（`INTO` 需整体词边界命中）。

---

## 四、数据模型与表结构

### 4.1 `ai_td_sandbox_dataset`（数据集主表）

建表脚本：[ai-tdc-postgres.sql#L146-L157](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/ai-tdc-postgres.sql#L146-L157)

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

建表脚本：[ai-tdc-postgres.sql#L172-L179](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/ai-tdc-postgres.sql#L172-L179)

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

`ai_td_table_meta` 由 [TableMetaStore](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L44-L77) 启动时 `CREATE TABLE IF NOT EXISTS` 自建（建表后还会 `ADD COLUMN IF NOT EXISTS whitelisted` 补表级白名单列，[L66-L71](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L66-L71)），含向量列 + `hnsw (embedding vector_cosine_ops)` 索引；`searchAsText` 用它做语义检索。

**`whitelisted` 列（表级白名单）**：`BOOLEAN NOT NULL DEFAULT TRUE`，存量表默认全开放保证平滑上线；治理方式为管理员按表 `UPDATE ... SET whitelisted = ...`，`whitelistedTables()` 带 60 秒缓存自动生效、无需重启。元数据 upsert 刻意不写该列，避免同步覆盖管理员手工下线的表。该表位于 `ai_tdc` 库，与 ClickHouse 业务库分离。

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
| `searchTables` | `query` | 向量检索候选表（仅白名单表） |
| `listDbTables` | `database?` | 列库表清单（仅白名单表） |
| `describeTable` | `tableName`, `database?` | 看列结构（白名单外拒绝） |
| `queryDb` | `sql` | 执行只读 SELECT（库级 + 表级白名单校验） |

> **沙箱自身没有独立的 HTTP CRUD 接口**：数据集的增删查全部通过 MCP 工具完成，前端不直接访问沙箱表。（原"定时抓取"链路 `TaskSchedulerManager` / `SchedulerController` / `SchedulerTools` 已整体下线删除。）

### 5.2 关键配置项

配置落在 application.yml（[application.yml#L126-L142](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/application.yml#L126-L142)）——项目已脱离 Nacos，全量配置收敛在本地文件：

| 配置项 | 默认值 | 作用 |
| --- | --- | --- |
| `ai.tdc.dbquery.url` | 空（未配置则直查不可用） | ClickHouse JDBC URL |
| `ai.tdc.dbquery.username` / `password` | — | 数据库账号（AI 专用只读账号 `centerdata_r`） |
| `ai.tdc.dbquery.max-rows` | 200 | 截断行数 + 无 LIMIT 时的强制 LIMIT |
| ~~`ai.tdc.dbquery.timeout-seconds`~~ | — | 已移除：只读账号（readonly=1）禁止查询内修改 setting，驱动 `setQueryTimeout` 会下发 `max_execution_time` 而被 `Code 164` 拒绝；超时改由账号 profile 端配置 |
| `ai.tdc.dbquery.allowed-databases` | `view_data,center_data` | 库前缀白名单（生产配置扩到 8 库：含 showstart_data / activitycenter / usercenter / ordercenter / online / short_url） |
| `ai.tdc.dbquery.table-whitelist-enabled` | `true` | 表级白名单开关：开启后仅允许发现/查看/查询 `ai_td_table_meta` 中 `whitelisted=true` 的表 |

---

## 六、值得学习的技术点

★ **1. 守卫失败态用"卫语句链"而非嵌套 if**——`guardSql` 每步独立校验、独立抛错，新增规则只需追加一段，不会破坏既有判断（`DbQueryTools.java#L218-L275`）。

★ **2. 无 LIMIT 时用"包子查询"而不是追加 LIMIT**——`SELECT * FROM (<sql>) AS _guarded LIMIT n`，对 `UNION` / `ORDER BY` / 多层嵌套场景都稳定；直接在尾部拼 `LIMIT` 会在 SQL 已有 `OFFSET` 或注释时出错（`DbQueryTools.java#L270-L274`）。

★ **3. 子查询别名用 `_guarded` 带下划线前缀**——规避与业务表名撞名，同时一眼能看出是守卫注入的。

★ **4. 独立懒加载数据源 + 双重检查 + `volatile`**——直查用的是独立数据源，且刻意用驱动自带 `com.clickhouse.jdbc.ClickHouseDataSource` 而非 HikariCP：Hikari 建连时无条件调 `connection.setReadOnly()`，clickhouse-jdbc 驱动的实现会改会话设置，被只读账号（readonly profile）拒绝（"Cannot change the setting on a read-only connection"），连接池初始化直接失败；驱动自带 DataSource 走 HTTP 连接、轻量、无池初始化动作，绕开该冲突。**配置错误只影响直查工具，不影响主数据源**；`volatile` + `synchronized` 双重检查是标准的 DCL 写法（`DbQueryTools.java#L190-L210`）。

★ **5. 上下文预算意识**——`queryDb` 输出"首行列名 + 逐行 ` | ` 拼接"，比 Jackson 转 JSON 省大量 token；`searchTables`、`describeTable` 也都输出紧凑文本而非结构化 JSON。同理 `HtmlCrawlerService` 抓正文上限 60000 字符、元信息截断。

★ **6. 元数据当"索引层"用**——不靠浏览全表清单定位，而是把表的中文描述/业务域/关键词离线向量化进 `ai_td_table_meta`，在线只做向量检索，把"选表"从 O(表数量) 降到 O(1) 次检索。同一张表还是**表级白名单的权威数据源**（`whitelisted` 列）：治理"AI 能看哪些表"只需管理员 UPDATE 一行数据，60 秒内全链路（检索/列表/详情/查询）同步生效，无需改代码或重启。

★ **7. 工具埋点收敛到唯一出口**——审计不再散落在各工具类里，而是由 `ToolCallbackEventWrapper` 在调用出口统一落库（工具名 + 入参 + 结果 + 状态 + 耗时 + 调用人），日志失败 `try/catch` 后 `warn`，**审计能力不会反过来拖垮主链路**，也不会再出现"一次调用落两行"的统计失真（2026-09-22 由各工具类自埋点改为出口唯一埋点）。

★ **8. 删除粒度按语义设计**——沙箱"行物理删、主表逻辑删"是不对称但合理的：附属明细无追溯价值，主表保留"曾建过"的痕迹。

★ **9. 沙箱 `creator` 缺省值兜底**——`StringUtils.hasText(creator) ? creator : "ai-tdc"`，让带与不带用户上下文的调用共用同一入口（原定时任务链路已下线，此兜底保留为通用缺省策略）。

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
| `ai-tdc.permission.admin-user-id` 审批管理员配置 | **不存在**于代码与 application.yml 配置；`service/permission` 包是 Backend API 能力权限，与"数据权限申请"无关 |
| 用户自建表 `user_` 前缀 + 列类型白名单 | **不存在**；沙箱只有 `dataset` + `record` 两张系统表，无用户建表能力 |

唯一残留痕迹：`AiTdcDataSourceConfig` 的 Mapper 扫描仍保留 `classpath:mapper/Workspace*.xml` 模式（[AiTdcDataSourceConfig.java#L66](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/datasource/AiTdcDataSourceConfig.java#L66)），但 `resources/mapper/` 下**没有任何 Workspace 开头的 XML**，属于历史遗留的死模式匹配，建议清理。

**真实形态**：单库 `ai_tdc`，`ai_td_sandbox_dataset` + `ai_td_sandbox_record` 两表，**无任何租户隔离**——`is_deleted` 之外没有 `user_id` / `creator` 维度的访问控制，任何登录用户都能通过 `list_datasets` / `query_dataset` 看到并读取他人数据集（`creator` 仅作记录、不参与过滤）。**这是当前最大的安全缺口**。

### 7.2 SQL 守卫的已知绕过风险

★ 风险但如实记录：`guardSql` **只做正则匹配，未剥离 SQL 注释与字符串字面量**，因此存在绕过面：

1. **注释绕过**：`FORBIDDEN_KEYWORDS` 用 `\b(...)\b` 全文匹配，若攻击者在关键词中间插入注释或采用 ClickHouse 特有的等价写法，黑名单可能失效；同时注明——守卫对"黑名单"采取的是**宁可误杀不可放过**策略，而非语义解析。
2. **黑名单是穷举式**：新增的 ClickHouse 写/运维语法（如 `SYSTEM` 之外的变体、新的表引擎操作）不在列表内即可能漏过。
3. **表级白名单存在 fail-open 窗口**：`guardSql` 已新增第 7 步表级白名单校验（`tableWhitelistEnabled` 且 `whitelistActive()` 时逐表校验），但白名单未生效（元数据未同步）、白名单读取失败（PG 抖动）、或 `table-whitelist-enabled` 被关闭时都会**整体放行**——这是"可用性优先"的取舍；另外表引用提取靠正则抹字符串 + CTE 排除而非完整 SQL 解析器，极端写法（复杂别名/嵌套）仍可能漏提取表引用。
4. **正则本身的可绕过面**：`HAS_LIMIT` 匹配 `LIMIT \d+`，`LIMIT 10 BY x`（ClickHouse 语法）会被识别为已带 LIMIT 而不追加限行——虽执行层 `maxRows` 仍会截断，但语义上与预期不同。
5. **执行层 `setMaxRows` 是 JDBC 层截断**，不是 SQL 层限制，对部分驱动/聚合场景的"先全量计算再截断"无效，超大结果集仍可能造成内存压力，真正的兜底只有 `queryTimeout`。
6. **账号权限边界未经代码校验**：当前使用 AI 专用只读账号 `centerdata_r`（readonly profile），只读保证来自数据库侧而非应用层，该账号的实际权限边界（能否读全部库/表）未经代码校验。

### 7.3 沙箱链路的其他技术债

- **手工拼 JSON**：`CrawlerTools.escape` 只处理 `"` 与 `\`，**未处理控制字符（`\n`、`\t`、`\u0000`）与已有 `\uXXXX` 序列**，正文含换行会产出非法 JSON 行，应统一改用 Jackson 序列化（原定时抓取链路 `TaskSchedulerManager` 中重复实现的同款转义逻辑已随该类整体删除）。
- **`content_json` 是 TEXT 而非 JSONB**：无法用 PostgreSQL JSON 操作符按字段过滤/索引，只能整行读出由模型解析；也没有格式校验，非法 JSON 可入库。
- **`queryDataset` 无分页无上限**：数据集行数增长后会把全部 `content_json` 塞进模型上下文，存在上下文爆炸风险（与 `queryDb` 的 `maxRows` 形成反差）。
- **`deleteDataset` 无属主校验**：任何用户可删任意数据集。
- **`ai_td_sandbox_record` 无 `updated_at`**，与项目其它表规范不一致（行不可变可解释，但建表规范要求必备 `created_at` + `updated_at`）。
- **`dataset_id` 无外键**（符合项目"禁外键"规范），但也没有级联清理逻辑保证——目前仅靠 `deleteDataset` 手工先删行维持一致性，若直接删主表会产生孤儿行。
- **`ensureDataset` 按 `name` 复用**：不同用户用同名数据集会**互相追加到同一数据集**，且 `source_url` 以首次创建为准，后续不同 URL 抓取不会更新。
- **`searchTables` 强依赖离线同步**：`ai_td_table_meta` 未同步时只能返回引导文案，降级到 `listDbTables` 全表清单，此时上下文开销显著上升。
- **`DbQueryTools.queryDb` 每次调用 `new JdbcTemplate(dataSource)`**：虽然 `JdbcTemplate` 轻量，但每次新建仍属可避免的对象分配（可缓存单例）。

### 7.4 表级白名单与 ClickHouse 连接改造的注意事项（2026-09-20 新增）

- **表级白名单治理方式**：管理员直接 `UPDATE ai_td_table_meta SET whitelisted = ...` 按表开/关，**60 秒内全链路生效（检索/列表/详情/查询共用同一份缓存），无需重启**；`upsert` 刻意不写 `whitelisted` 列，增量/全量同步都不会覆盖管理员手工修改的开关状态。
- **fail-open 兜底**：白名单读取失败时本轮放行（[TableMetaStore.whitelistedTables](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/TableMetaStore.java#L215-L239) 返回 null），不因元数据库抖动导致查询全拒；元数据尚未同步（空表）时同样放行。属"可用性优先"的安全取舍，敏感场景需依赖数据库侧账号权限兜底。
- **ClickHouse 连接改造**：直查数据源已从 HikariCP 换为驱动自带 `com.clickhouse.jdbc.ClickHouseDataSource`——Hikari 建连时无条件调 `connection.setReadOnly()`，被只读账号 `centerdata_r` 的 readonly profile 拒绝（"Cannot change the setting on a read-only connection"），池初始化直接失败；驱动自带 DataSource 走 HTTP 连接、轻量、无池初始化动作（详见 §六 ★4）。
- **可接受噪音**：clickhouse-jdbc 0.6.0 缺 `org.apache.hc.core5` 依赖时，每次建连会打 WARN 并 fallback 到 `HttpURLConnection`，**功能正常**，属可接受噪音；若要消除，补引入 httpcore5 依赖即可。