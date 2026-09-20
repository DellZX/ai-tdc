# MCP 工具生态

> **板块定位**：AI 能"动手"的全部能力来源——静态 `@Tool` bean、按权限动态生成的接口工具、以及把二者收进一个目录的两段式元工具（`search_tools` / `call_tool`），外加超时、限流、截断、日志四道运行时治理。
> **关键源码目录**：`com/aitdc/mcp/tool`、`com/aitdc/service/mcp`、`com/aitdc/controller/mcp`、`com/aitdc/runtime/chat`、`com/aitdc/config`
> **阅读难度**：★★★

---

## 一、整体设计

工具生态按"来源"分三类，按"是否直挂给模型"分四层，最终都被塞进同一个 `ToolCatalog`：

| 来源 | 载体 | 数量级 | 是否进目录 |
|------|------|--------|-----------|
| 静态工具 | `mcp/tool` 包下 `@Component` + `@Tool` 注解方法 | 26 个类 / 408 个 `@Tool` 方法 | ✅（其中 3 个新类尚未注册，见 §7.11） |
| 动态工具 | `backend_api` 表元数据 → `DynamicApiToolCallback` | 按用户权限浮动 | ✅（仅当前用户有权限的） |
| 元工具 | `ToolSearchMetaTool` / `ToolCallMetaTool` | 固定 2 个 | （自身就是目录入口） |

最终每次对话下发给模型的工具列表 = **直挂白名单 ∩ 静态工具** + `search_tools` + `call_tool`（[ChatToolRegistry.resolveTools L145-L180](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L145-L180)）。

三条设计主线：

1. **schema 不白送**：408 个工具的完整 schema 若全量下发必然撑爆上下文，因此只直挂约 28 个高频工具，其余靠"关键词检索 → 按名调用"两段式按需获取。
2. **工具是能力，也是资源**：超时 30s、结果截断 8000 字符、两层 Redis 信号量限流，全部走 application.yml 配置（`ai.tdc.tool.*`，[ToolExecutionProperties.java L21-L77](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ToolExecutionProperties.java#L21-L77)），不硬编码。
3. **失败必须可归因**：工具异常统一归一化成 `{"error_code","error_message","tool_name"}`，限流/超时/中断/执行错误四类错误码互不混淆（[ToolCallbackEventWrapper.java L195-L215](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L195-L215)）。

### 1.1 `@Tool` 方法数统计（实测）

| 类名 | @Tool 数 | 业务领域 |
|------|---------:|---------|
| [MiscTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/MiscTools.java) | 116 | 杂项兜底：权限/用户体系、DMH 系列、外部数据审计、市场新闻、任务中心、子 CP |
| [TrackMktKpiTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TrackMktKpiTools.java) | 32 | 歌曲营销 KPI |
| [TmeRadarTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TmeRadarTools.java) | 32 | TME 雷达（歌曲/艺人画像、热度、推广） |
| [ArtistManagerTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ArtistManagerTools.java) | 30 | 歌手管理（**尚未注册进 ChatToolRegistry，见 §7.11**） |
| [NeteaseCrawlerTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/NeteaseCrawlerTools.java) | 26 | 网易云爬虫、推歌艺人、版权比对、平台搜索 |
| [DouyinMonitorTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DouyinMonitorTools.java) | 19 | 抖音监控、分发、排除规则、映射 |
| [DmhTrackDataTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DmhTrackDataTools.java) | 18 | 歌曲数据工作台 |
| [ShowstartTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ShowstartTools.java) | 18 | 秀动演出市场 |
| [CopyrightKpiTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/CopyrightKpiTools.java) | 18 | 版权中心 KPI |
| [ShowCenterTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ShowCenterTools.java) | 16 | 演出中心（**尚未注册进 ChatToolRegistry，见 §7.11**） |
| [DashiTrackTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DashiTrackTools.java) | 14 | 大石版权：监控页 + 侵权页 |
| [ChartTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ChartTools.java) | 13 | 平台榜单 / 太合榜单 Dashboard |
| [QrTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/QrTools.java) | 10 | 二维码生成/解析（**尚未注册进 ChatToolRegistry，见 §7.11**） |
| [TdcTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TdcTools.java) | 8 | TDC 通用：歌曲/艺人/平台统计/趋势 |
| [TrendHotspotTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TrendHotspotTools.java) | 8 | 趋势热搜 |
| [DmhWhitelistTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DmhWhitelistTools.java) | 5 | 平台曲目白名单 |
| [AccessStatisticsTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/AccessStatisticsTools.java) | 4 | API/用户访问统计 |
| [QishuiTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/QishuiTools.java) | 3 | 汽水音乐数据 |
| [DocumentTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DocumentTools.java) | 3 | Word/Excel/PDF 附件生成 |
| [SandboxTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SandboxTools.java) | 3 | 数据沙箱（本地） |
| [TableExploreTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/TableExploreTools.java) | 3 | 表探索三件套（本地，deep-research 专用） |
| [UserProfileMemoryTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/UserProfileMemoryTools.java) | 3 | 用户实时记忆（记住/忘记/查看） |
| [SkillTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SkillTools.java) | 2 | 技能市场搜索 / 安装 |
| [CrawlerTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/CrawlerTools.java) | 2 | HtmlUnit 通用爬虫（本地） |
| [WebSearchTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/WebSearchTools.java) | 1 | 联网搜索博查/Tavily（本地，deep-research 专用） |
| [DbQueryTools.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DbQueryTools.java) | 1 | ClickHouse 只读直查（本地，deep-research 专用） |
| **合计** | **408** | 26 个类（其中 `ArtistManagerTools` / `QrTools` / `ShowCenterTools` 三个新类尚未注册进装配中心，实际可装配 352 个） |

---

## 二、核心流程

### 2.1 一次工具调用全链路

```
模型决定调用工具
  └─ ToolCallbackEventWrapper.call(toolInput)                  ← 治理层包了一层
       ├─ sessionEventService.logToolCall + emitEvent("running")   → SSE: tool_call:{status:running}
       ├─ Thread.interrupted()  清理池化线程遗留的中断位
       ├─ ToolConcurrencyLimiter.tryAcquire(toolName, 2000ms)
       │    ├─ 全局信号量 RPermitExpirableSemaphore (ai_tdc:tool:semaphore:global, 32 个)
       │    ├─ 单工具信号量 (ai_tdc:tool:semaphore:{toolName}, 16 个)
       │    └─ 三态：ACQUIRED / RATE_LIMITED / INTERRUPTED
       ├─ invokeWithTimeout → CompletableFuture.supplyAsync
       │    ├─ 执行线程内 populateAuthContext()（ThreadLocal 不能跨线程继承）
       │    ├─ delegate.call(input)          ← 真实工具（静态 bean / 动态 API / 元工具）
       │    └─ finally: AuthContextHolder.clear() / ChatContextHolder.clear()
       ├─ truncateResult(maxResultChars=8000)
       └─ finally: concurrencyLimiter.release(toolName, permit)
```

超时（`CompletableFuture.get(30s)`）**不强制中断后台任务**——工具可能已下发到 center-data，只是本次结果按 timeout 返回（[invokeWithTimeout L233-L249](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L233-L249)）。

在治理层之前还有一道**工具名容错**：模型发出的工具调用名先经 `ToolNameTolerantToolCallingManager` 归一化改写（camelCase 幻觉成 snake_case 时自动纠正），再进入 `ToolCallbackEventWrapper` 执行，详见 §2.7。

### 2.2 工具发现：目录 + 元工具两段式

```
① 模型 → search_tools({query:"监控歌曲 前十", limit:10})
     └─ ToolCatalog.search → tokenize → scoreEntry → 按分排序取 TopN
     └─ 静态工具附 params_schema（供模型拼 call_tool 入参）
② 模型 → call_tool({name:"listMonitorSongs", params:{...}, pathParams:{...}})
     └─ ToolCatalog.find(name) → 未命中返回 {error, hint:"请先调用 search_tools"}
     └─ ToolCatalog.call → static 走 callback.call(params) / dynamic 走 {params, pathParams}
```

**打分公式**（[scoreEntry L125-L149](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L125-L149)）：

```
得分 = Σ_token [ 4 × 命中工具名次数 + 2 × 命中路径次数 + 1 × 命中描述次数 ]
      + (整句 query 完整命中工具名或路径 ? 10 : 0)
单 token 在单字段的命中次数封顶 MAX_TOKEN_HITS = 3   ← 防超长描述刷分
```

**切词**（[tokenize L168-L192](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L168-L192)）：拉丁/数字整词切（`[a-z0-9]+`），中文连续段切**二元组**——"监控歌曲"→`监控/控歌/歌曲`，因此能命中"监控歌曲列表"这类描述；单字段直接保留单字。全程无向量服务，纯内存计算。

### 2.3 Hybrid 分层挂载

| 层 | 来源 | 生效条件 | 位置 |
|----|------|---------|------|
| 静态层 | 20 个业务 bean 经 `ToolCallbacks.from` 反射出全部 `@Tool` | `preset.enableStaticTools()` | [collectStaticCallbacks L206-L217](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L206-L217) |
| 研究层 | WebSearch + DbQuery + TableExplore 三类 | 仅 `preset.enableResearchTools()`（deep-research） | [collectResearchCallbacks L220-L226](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L220-L226) |
| 动态层 | 当前用户有权限的 `backend_api` | `preset.enableDynamicTools()` 且已认证 | [DynamicToolService L81-L108](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/DynamicToolService.java#L81-L108) |
| 直挂层 | `ai.tdc.tool.direct-mount-tools` 白名单（生产 28 个） | 白名单命中静态工具 | [pickDirectMountCallbacks L191-L204](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L191-L204) |
| 元工具层 | `search_tools` + `call_tool` | 只要目录非空 | [L177-L178](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L177-L178) |

**双通道幂等**：直挂工具**同时**留在 `ToolCatalog` 里（目录是用 `staticCallbacks` 全量构建的），所以模型既能原生调用，也能走 `call_tool` 调同一个工具，两条路径结果一致。

白名单实测 28 项（[application.yml L109](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/application.yml#L109)，项目已脱离 Nacos）：20 个业务高频工具 + `webSearch/searchTables/listDbTables/describeTable/queryDb`（研究类，仅深度思考生效）+ 3 个文档生成工具。

### 2.4 动态工具：把 `backend_api` 表变成工具

```
DynamicToolService.getToolCallbacksForUser(auth)
  ├─ extractUserId(auth) → 拿不到 userId 走无缓存兜底路径
  ├─ userPermittedApiIdsCache.get(userId) 未命中 → resolvePermittedApiIds
  │    ├─ 一次性 backendApiService.queryAll()
  │    ├─ 批量 queryByApiIds(全部 apiId)（替代循环单查）
  │    ├─ 批量 queryByIds(全部 operationId)（替代循环单查）
  │    └─ 内存 Map join 判定 hasPermission（authorities 命中任一关联 operation 即通过）
  └─ callbackCache.computeIfAbsent(apiId, ...) → new DynamicApiToolCallback(...)
```

工具名规则：`tdc_` + 方法小写 + 路径下划线化（[generateToolName L244-L248](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DynamicApiToolCallback.java#L244-L248)），例如 `GET /backend/chart/query` → `tdc_get_backend_chart_query`。

**路径参数解析**（[extractPathParams L215-L238](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DynamicApiToolCallback.java#L215-L238)）：`{id}` 形式取花括号内名为参数名；`*` 通配段没有名字，按出现顺序命名为 `__wildcard_0`、`__wildcard_1`；其余段原样保留。因此 `GET /backend/track/{trackId}/detail` 会生成一个必需路径参数 `trackId`。

### 2.5 两个元工具的 schema 设计

元工具是"目录 + 元工具"方案的落点，它们的 **description 本身就是提示词工程**：

| 工具 | 入参 schema | 关键约束 |
|------|-------------|---------|
| `search_tools`（[L42-L93](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolSearchMetaTool.java#L42-L93)） | `query`（string，必填）+ `limit`（integer，默认 10） | description 里明确写"返回结果 ONLY 是候选名单""不要用 tdc、center-data 等泛词搜索（会命中大量无关工具）"，并给出推荐关键词示例 |
| `call_tool`（[ToolCallMetaTool L32-L83](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCallMetaTool.java#L32-L83)） | `name`（string，必填）+ `params`（object，开放）+ `pathParams`（object，开放） | description 要求"name 必须是 search_tools 返回的工具名，禁止凭空猜测""调用失败时根据错误信息调整参数重试" |

检索结果的格式（[formatResults L117-L151](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolSearchMetaTool.java#L117-L151)）做了三层裁剪：

1. `description` 截断到 300 字符（`DESCRIPTION_MAX_LENGTH`），防止某条超长 DB 描述单独撑大结果；
2. `path` / `http_method` 只在动态工具上输出（静态工具这两个字段为 null 直接跳过）；
3. 静态工具附 `params_schema`（把 `inputSchema()` 解析后原样塞进结果，解析失败则静默跳过，只留描述，[L137-L145](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolSearchMetaTool.java#L137-L145)）——这是模型能把参数名拼对的唯一依据。

此外动态工具结果会附 `note` 字段（[L131-L135](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolSearchMetaTool.java#L131-L135)），标注"接口直连兜底工具，无 params_schema"，并引导模型在存在等价 static 工具时优先使用 static。

### 2.6 SSE 三态事件与结构化错误码

工具治理层同时向两处留痕：**SSE（给前端看）** 与 **日志表（给统计看）**。

`emitEvent` 只发三种状态（[L370-L390](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L370-L390)），payload 形如 `tool_call:{"tool_name":...,"status":"running","args":...}`：

| 状态 | 触发点 | 携带 |
|------|--------|------|
| `running` | `call` 一开始 | `args`（入参原文） |
| `success` | 执行 + 截断完成 | `result`（**截断到 200 字符**的摘要，不是完整结果） |
| `error` | 各类失败 | `result` = 错误文案 |

失败四类错误码（[handleToolFailure L287-L302](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L287-L302) → [buildErrorJson L304-L322](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L304-L322)）：

| `error_code` | 触发条件 | 模型侧建议动作 |
|--------------|---------|---------------|
| `rate_limited` | 2000ms 内未拿到两层许可之一 | 稍后重试 |
| `timeout` | `CompletableFuture.get` 超 30s | 缩小查询范围重试 |
| `execution_error` | `ExecutionException` 或工具内 `RuntimeException` | 按 error_message 改参数 |
| `interrupted` | 申请许可时或执行时被中断（本轮请求已取消） | 不重试 |

**下游错误如何归类**：`TdcApiClient` 走 `RestClient.retrieve().body(String.class)`（[TdcApiClient L46-L52](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/client/TdcApiClient.java#L46-L52)），未自定义 `onStatus`，因此 center-data 返回 4xx/5xx 时抛 `RestClientResponseException`，最终被包装成 `execution_error`；只有 HTTP 200 的响应体（即使体内带业务 `code` 非 0）才作为正常结果原样回给模型。这是"HTTP 层失败"与"业务层失败"事实上的分界线。

### 2.7 工具名容错：`ToolNameTolerantToolCallingManager`

模型偶尔会把 camelCase 工具名幻觉成 snake_case（把 `searchTables` 写成 `search_tables`），`DefaultToolCallingManager` 按名精确匹配找不到回调时直接抛 `IllegalStateException: No ToolCallback found`，整轮流失败并触发备用模型降级。Spring AI 升级 2.0.1 时新增的 [ToolNameTolerantToolCallingManager L36-L125](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java#L36-L125) 以装饰器方式包住默认管理器：

```
模型响应（含 toolCalls）
  └─ ToolNameTolerantToolCallingManager.executeToolCalls（L52-L54）
       └─ rewriteToolCallNames（L60-L118）
            ├─ 用本轮 options.getToolCallbacks() 建索引：归一化 key → 注册名（putIfAbsent，首个注册的同名变体优先）
            ├─ 逐个 toolCall：normalizeKey(请求名) 命中索引且 ≠ 请求名 → 改写为注册名并重建 Generation
            ├─ 无可改写项时原样返回响应（零对象重建开销）
            └─ 未命中（真幻觉出的不存在的工具）保持原样，走原有报错路径
       └─ delegate.executeToolCalls(prompt, 改写后的 response)
```

归一化规则（[normalizeKey L123-L125](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java#L123-L125)）：小写 + 去掉 `_`/`-` 分隔符，`search_tables` / `searchTables` / `SEARCH-TABLES` 三者等价。

装配点在 [ChatClientConfig L45-L56](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L45-L56)：声明 `ToolCallingManager` bean 后，自动装配的默认管理器（`@ConditionalOnMissingBean`）退避，主模型自动使用；备用模型在 `FallbackChatClientConfig` 显式注入同一 bean，**主/备模型共用**同一份容错逻辑。

---

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|------------------|------|
| `BaseTdcTools.executeWithLog` | [BaseTdcTools.java:133-143](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L133-L143) | HTTP 型工具统一计时 + 成功/失败落日志的模板方法 |
| `BaseTdcTools.safeLog` | [BaseTdcTools.java:216-223](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L216-L223) | 日志写失败只 warn，绝不污染工具返回值 |
| `BaseTdcTools.parseIntSet` / `parseStringList` | [L166-185](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L166-L185) / [L191-211](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L191-L211) | 兼容 LLM 输出的 `1,2,3` 与 `[1,2,3]` / `["a","b"]` 两种数组形态 |
| `LocalToolSupport.run` | [LocalToolSupport.java:32-42](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/LocalToolSupport.java#L32-L42) | 本地型工具（沙箱/爬虫/定时/搜索/直查）的日志模板，caller 固定 `LocalTool` |
| `ToolCatalog.search` | [ToolCatalog.java:96-123](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L96-L123) | 词法检索；分数降序、同分按名称稳定排序 |
| `ToolCatalog.scoreEntry` | [ToolCatalog.java:125-149](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L125-L149) | 4/2/1 加权 + 整句命中 +10 |
| `ToolCatalog.call` | [ToolCatalog.java:209-224](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L209-L224) | 静态工具直接转发 params；动态工具组装 `{params,pathParams}` |
| `ToolSearchMetaTool.call` | [ToolSearchMetaTool.java:95-115](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolSearchMetaTool.java#L95-L115) | limit 上限保护 max=30；空结果返回换词建议 |
| `ToolCallMetaTool.call` | [ToolCallMetaTool.java:84-103](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCallMetaTool.java#L84-L103) | 未命中返回 `{error, hint}` 引导回检索流程 |
| `DynamicApiToolCallback.call` | [DynamicApiToolCallback.java:90-157](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DynamicApiToolCallback.java#L90-L157) | 双格式兼容（`params/pathParams` 与扁平）；GET/POST/PUT/DELETE 分派 |
| `DynamicApiToolCallback.extractPathParams` | [L215-242](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DynamicApiToolCallback.java#L215-L242) | `{id}` 取名，单段 `*` 命名 `__wildcard_0/1...` |
| `DynamicToolService.resolvePermittedApiIds` | [L146-167](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/DynamicToolService.java#L146-L167) | 权限快照计算（批量预查 + 内存 join） |
| `DynamicToolService.isApiEligible` | [L200-206](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/DynamicToolService.java#L200-L206) | 排除 `/ai-tdc/` 前缀，防工具递归调用自身 |
| `ToolConcurrencyLimiter.tryAcquire` | [L80-127](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L80-L127) | 两层信号量；per-tool 失败必须归还已到手的 global |
| `ToolConcurrencyLimiter.obtainSemaphore` | [L166-183](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L166-L183) | 每个 key 每实例只 `trySetPermits` 一次；失败会移除标记以便重试 |
| `ToolCallbackEventWrapper.call` | [L123-220](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L123-L220) | 治理总入口：单轮硬上限 → 中断位清理 → 限流 → 超时执行 → 截断 → 事件 |
| `McpToolLogService.log` | [L54-73](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/McpToolLogService.java#L54-L73) | 写 `ai_td_mcp_tool_log`，自带 session/turn 依据绑定 |
| `McpToolLogService.ensureTurnColumns` | [L99-114](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/McpToolLogService.java#L99-L114) | 惰性自愈补 `session_id/turn_id` 列与索引（老库兼容） |
| `McpToolLogService.toolStats` | [L158-162](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/McpToolLogService.java#L158-L162) | 半开区间 `[start,end)` 兜底（null → 1970 / now+1y） |
| `ToolCoverageWeeklyJob.check` | [L105-163](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/reflection/ToolCoverageWeeklyJob.java#L105-L163) | 反射扫 `com.aitdc.mcp.tool` 全部 `@Tool` 名，与注册名做差集 |
| `ToolNameTolerantToolCallingManager.rewriteToolCallNames` | [ToolNameTolerantToolCallingManager.java:60-118](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java#L60-L118) | 工具名归一化改写：snake_case 幻觉命中已注册工具时改写为注册名 |
| `ToolNameTolerantToolCallingManager.normalizeKey` | [L123-125](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java#L123-L125) | 小写 + 去 `_`/`-` 分隔符，使 camelCase 与 snake_case 等价 |

### 3.1 两套基类为什么分流

| | `BaseTdcTools` | `LocalToolSupport` |
|---|---|---|
| 适用 | 走 center-data HTTP 的工具 | 纯本地能力（沙箱/爬虫/定时/联网搜索/CH 直查） |
| 注入 | `TdcApiClient` + `McpToolLogService` | 仅 `McpToolLogService` |
| 模板方法 | `executeGet/Post/PostQuery/Put/Delete` + `executeWithLog` | 仅 `run` |
| 附加值 | 4 个提示词常量、`params()/putIfNotNull`、数组解析 | 无（本地工具参数本来就规整） |

**4 个提示词常量**（编译期常量，可被 `@ToolParam(description=...)` 直接引用）：

| 常量 | 作用 | 位置 |
|------|------|------|
| `PLAT_ID_ENUM` | 全局渠道枚举（86=TME / 112=网易云 / 508=汽水 …），防多套编号体系 | [L33-L35](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L33-L35) |
| `PLAT_INTERNAL_ENUM` | `Plat` 枚举内部编号（1=QQ / 2=DMH / 3=NETEASE …43 个成员），与渠道 ID 明确区分 | [L42-L52](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L42-L52) |
| `DATE_RANGE_HALF_OPEN_NOTE` | "半开区间，不含当日；查单日数据请传次日日期" | [L58-L59](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L58-L59) |
| `PAGE_ZERO_BASED_NOTE` | "页码从 0 开始（非 1），首页传 0" | [L65-L66](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L65-L66) |

分流的意义：本地工具没有 HTTP 语义，硬套 `executeGet` 会逼着子类造假的 path/params；日志是两类工具唯一的共性诉求，因此只有它被抽进 `run`。

### 3.2 `ToolCatalogEntry`：一个终态条目承载检索与分发

[ToolCatalogEntry L19-L26](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalogEntry.java#L19-L26) 是 record，6 个字段：`name / type / httpMethod / path / description / callback`。

两类工具的填充差异（[ToolCatalog 构造器 L53-L70](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L53-L70)）：

| 字段 | 静态工具 | 动态工具 |
|------|---------|---------|
| `type` | `"static"` | `"dynamic"` |
| `description` | `definition.description()` | `dynamic.getToolDescription()`（来自 DB） |
| `httpMethod` / `path` | `null` / `null` | `GET` 等 / `backend_api.pattern` |
| `callback` | 原 `ToolCallback` bean | `DynamicApiToolCallback` |

注意动态工具是 `instanceof DynamicApiToolCallback` 才入目录（[L63](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L62-L69)），普通 `ToolCallback` 即使传进来也会被静默丢弃——这是防止非 API 工具混进"动态"通道的守门。

### 3.3 HTTP 模板方法族

`BaseTdcTools` 按请求形态给了 6 个入口，子类只需选对方法：

| 方法 | 调用链 | 适用 |
|------|--------|------|
| `executeGet(toolName, path, params)` | `tdcApiClient.get(path[, params])` | 查询类接口 |
| `executePost(toolName, path, body)` | `tdcApiClient.post` | JSON body 写入 |
| `executePostQuery(toolName, path, params)` | `tdcApiClient.postWithQueryParams` | 后端用 `@RequestParam` 接收的 POST |
| `executePut(toolName, path, body)` | `tdcApiClient.put` | 编辑 |
| `executeDelete(toolName, path)` | `tdcApiClient.delete(path)` | 无 body 删除 |
| `executeDelete(toolName, path, body)` | `tdcApiClient.delete(path, body)` | 带 body 删除（批量 id） |

全部汇聚到 [executeWithLog L133-L143](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/BaseTdcTools.java#L133-L143)：`success` 与 `failed` 两种状态都落日志后原样 `throw`，异常语义不吞不改。

---

## 四、数据模型与表结构

### 4.1 工具调用日志 `ai_td_mcp_tool_log`（PostgreSQL）

| 列 | 说明 |
|----|------|
| `tool_name` / `input_params` / `output_result` / `status` / `duration_ms` | 基本调用事实 |
| `caller` / `error_msg` | 调用者（邮箱或 userId）、失败原因 |
| `session_id` / `turn_id` | 依据绑定：把工具日志关联到某轮对话（老库由 `ensureTurnColumns` 补齐） |
| `is_deleted` / `created_at` / `updated_at` | 逻辑删除 + 审计时间 |

索引：`idx_mcp_turn (turn_id)`，配合 `ORDER BY created_at DESC, id DESC` 的分页稳定排序（[McpToolLogMapper.xml L36-L57](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/McpToolLogMapper.xml#L36-L57)）。

**统计 SQL 用 `<constructor>` 映射 record**（[L82-L93](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/McpToolLogMapper.xml#L82-L93)）——`ToolTraceStat` 是 record 没有 setter，必须按构造器参数顺序注入：

- `p95_duration_ms`：`PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY duration_ms)`，需 PostgreSQL 9.4+（[L104](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/McpToolLogMapper.xml#L95-L116)）
- `failure_rate`：`status = 'error'` 占比
- `param_missing_rate`：`input_params` 为 **NULL / '' / '{}' / 'null'** 四种形态均判为参数缺失（[L105-L109](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/McpToolLogMapper.xml#L105-L109)）
- 全部聚合外包 `COALESCE(..., 0)`，避免无数据时 SUM/AVG 返回 NULL

### 4.2 动态工具元数据（center-data MySQL）

| 表 | 作用 |
|----|------|
| `backend_api` | 接口清单：`pattern` / `http_method_id` / `description`，是动态工具的"定义源" |
| `backend_api_operation` | api ↔ operation 关联表（多对多） |
| `backend_operation` | 权限点：`name` 与用户 `authorities` 比对 |

`description` 是**唯一**的参数引导来源——`generateDescription` 不再硬编码业务 if-else（[L254-L275](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DynamicApiToolCallback.java#L254-L275)）。

### 4.3 治理参数（application.yml `ai.tdc.tool.*`）

| 配置 | 生产值 | 代码默认值 |
|------|-------:|-----------:|
| `call-timeout-ms` | 30000 | 30000 |
| `max-result-chars` | 8000 | 8000 |
| `max-concurrent-per-tool` | 16 | 16 |
| `max-concurrent-total` | 32 | 32 |
| `acquire-timeout-ms` | 2000 | 2000 |
| `permit-lease-ms` | 60000 | 60000 |

---

## 五、接口清单

[McpController.java:33-100](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/mcp/McpController.java#L33-L100)，基础路径 `/ai-tdc/mcp`：

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/tools` | 已注册工具列表（注：只反映 `McpToolConfig` 注册的 3 个类的回调，见第七节） |
| GET | `/tool-logs` | 日志分页（`page_num` ≥1，`page_size` 1~100） |
| GET | `/tool-logs/{toolName}` | 按工具名查日志（`toolName` 长度 ≤100） |
| GET | `/stats` | `{total_calls, registered_tools}` |

另有两个由 [ReflectionController](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/reflection/ReflectionController.java#L202-L209) 暴露的工具治理接口：`POST /ai-tdc/reflection/coverage-check`（手动跑覆盖率校验）。

---

## 六、值得学习的技术点

**★ 1. 用"词法打分 + 中文二元组"替代向量检索**
检索只在单次请求的内存目录上跑，无外部依赖、无延迟抖动。中文二元组切词让"监控歌曲"能命中"监控歌曲列表"类描述，成本几乎为零。词元命中封顶 3 次，避免一段啰嗦描述把无关工具顶到前排。

**★ 2. 直挂 + 目录的"双通道幂等"**
直挂工具同时保留在目录中，模型既不缺原生调用便利，也不会因为走 `call_tool` 得到不同结果。这比"直挂就从目录摘掉"的方案少了一类"参数 schema 不一致"的隐蔽 bug。

**★ 3. `RPermitExpirableSemaphore` 而非本地 `Semaphore`**
许可带租期（60s > 调用超时 30s），实例崩溃或释放漏掉时由 Redis 自动回收，不会像本地信号量一样永久泄漏额度。代价是调整并发上限后必须删 key 或全量重启（[obtainSemaphore L166-L183](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L166-L183) 注释已明示）。

**★ 4. 中断与限流的严格三态区分**
`ToolPermitStatus` 把"等待超时没抢到额度"和"线程被中断"分开。若不区分，自省报告会把"用户取消请求"统计成"工具被限流"，沉淀出错误的经验规则（[ToolPermitStatus.java L13-L23](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolPermitStatus.java#L13-L23) 注释直指这一点）。

**★ 5. 池化线程的中断位治理**
工具跑在复用的线程池上，上一轮请求取消留下的中断标志会让下一轮 `acquire` 立刻抛异常，表现为"一调用就失败"的假限流。代码在进入前 `Thread.interrupted()` 主动清除（[L150-L155](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L150-L155)），并在捕获 `InterruptedException` 后**故意不重设中断位**（[L206-L211](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L206-L211)）。

**★ 6. 认证上下文注入必须放在执行线程内**
`AuthContextHolder` 是 ThreadLocal，在 wrapper 线程 populate 不会被 ForkJoinPool 线程看到（曾导致工具裸奔访问 center-data 拿 401）。修复方式是把注入挪进 `supplyAsync` 的 lambda，并在 finally 清理（[invokeWithTimeout L239-L248](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L239-L248)）。

**★ 7. 日志表的惰性自愈**
`ensureTurnColumns` 用 `ADD COLUMN IF NOT EXISTS` / `CREATE INDEX IF NOT EXISTS` 幂等补齐列与索引，只跑一次（AtomicBoolean），既不阻断启动，也兼容新老库。

**★ 8. 覆盖率周校验任务**
`ToolCoverageWeeklyJob` 每周日 05:00 反射扫描 `com.aitdc.mcp.tool` 下全部 `@Tool` 方法名，与 `ChatToolRegistry.listRegisteredToolNames()` 做差集，抓"新增工具类忘记注册 / 方法被改名删除"两类回归；全覆盖时静默，只有缺漏才推飞书（[L150-L152](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/reflection/ToolCoverageWeeklyJob.java#L149-L152)）。

**★ 9. 动态工具元信息全部来自 DB**
参数引导写在 `backend_api.description` 里，加接口只需插一行数据 + 清缓存（`invalidateAllCache()`），不用改 Java。工具名由 `pattern + method` 推导，天然避免 GET/POST 同路径重名。

**★ 10. 工具名容错的装饰器模式**
模型把 `searchTables` 幻觉成 `search_tables` 时，默认管理器按名精确匹配会抛 `No ToolCallback found` 炸掉整轮流。`ToolNameTolerantToolCallingManager` 装饰 `DefaultToolCallingManager`：只在请求名归一化后确实命中已注册工具时才重建响应，无可改写项零开销；真幻觉出的不存在工具保持原样走报错路径——修复幻觉的同时不掩盖真实错误（见 §2.7）。

---

## 七、已知问题 / 技术债 / 注意事项

1. **`MiscTools` 有 116 个 `@Tool` 方法**，是"过大的类"的典型样本。它自述为"兜底收纳未被专属工具类覆盖的接口"，属于有意为之的收纳策略，但单类 116 个工具会让检索时的候选集偏大，也会让该类成为所有杂项需求的唯一改动点（发散式变化的温床）。
2. **`McpController` 与真正装配中心不一致**：`/ai-tdc/mcp/tools` 注入的是 `List<ToolCallback>` bean，而该 bean 由 [McpToolConfig](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/mcp/McpToolConfig.java#L17-L28) 只注册了 `TdcTools` / `DmhTrackDataTools` / `SkillTools` 三个类。实际下发工具由 `ChatToolRegistry` 按 preset/权限动态装配，两者是两套口径。`/stats` 的 `registered_tools` 同样只反映这 3 个类，排查时不要误信。
3. **并发上限改配置不即时生效**：`trySetPermits` 只在 key 首次创建时成功，改 `max-concurrent-*` 后必须删除 `ai_tdc:tool:semaphore:*` 或重启全部实例（application.yml 注释与 `obtainSemaphore` 注释均已标注）。
4. **`ToolCatalogEntry` 对静态工具不记录 path**（`path=null`），所以打分公式里的"路径命中 ×2"只对动态工具生效。静态工具的相关性完全依赖工具名与描述质量。
5. **动态工具 schema 的 `params` 是开放对象**（`additionalProperties: true`），没有字段级类型约束——因为不存在独立参数元信息表。参数正确性只能靠 `description` 文案引导 + 后端报错反馈。
6. **`params_schema` 只给静态工具**（[ToolSearchMetaTool L128-L136](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolSearchMetaTool.java#L128-L136)）：动态工具在搜索结果里只有描述，模型只能靠描述猜参数名。
7. **研究类工具"不可见"**：`webSearch/searchTables/listDbTables/describeTable/queryDb` 在非 deep-research 模式下既不直挂也不进目录，模型完全看不到。这类工具在白名单里但普通对话调不到，属预期行为，但排查"为什么模型不搜索"时容易踩坑。
8. **动态工具权限缓存的失效靠手动调用**：`invalidateUserCache(userId)` / `invalidateAllCache()` 需要在角色变更、`backend_api` 变更时被显式触发，代码里没有 TTL 或事件驱动兜底。
9. **`ToolCallbackEventWrapper` 的 `records` 是 `synchronizedList`**：限流生效后同一 wrapper 的 `call` 会并发进入，读写都要走同步容器，是并发正确性必要但容易被后续改动破坏的细节。
10. **超时不中断后台线程**：超时后返回 `timeout` 错误，但 ForkJoinPool 上的实际调用仍在继续（可能已下发到 center-data）。这会造成"模型看到失败、下游其实执行成功"的观测偏差，日志里 `status=error` 与 center-data 实际调用记录可能不一致。
11. **三个新工具类尚未注册进装配中心**：`ArtistManagerTools`（30 个）/ `ShowCenterTools`（16 个）/ `QrTools`（10 个）均已实现且标注 `@Component`，但未注入 [collectStaticCallbacks 的装配列表 L206-L217](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L206-L217)（静态层仍是 20 个 bean），模型当前完全看不到这 56 个工具。`ToolCoverageWeeklyJob` 的覆盖率校验按"全量 `@Tool` 名 vs `listRegisteredToolNames()`"做差集，会持续把它们报成缺漏并推送飞书——补注册前这属于已知缺口而非告警误报。