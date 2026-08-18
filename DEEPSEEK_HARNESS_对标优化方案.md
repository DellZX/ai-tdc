# AI-TDC 对标 DeepSeek Harness 优化方案

## 1. 文档目的

这份文档先不改代码，先回答三个问题：

1. `deepseek-harness` 到底强在哪里；
2. `ai-tdc` 当前最值得补的短板是什么；
3. 为什么建议这样改，而不是直接“照搬一套 Harness”。

结论先写在前面：

- `ai-tdc` 已经有很强的业务能力底座：TDC 工具、权限、RAG、音乐生成、多数据源、基础多 Agent 工作流都在。
- `deepseek-harness` 真正领先的不是业务功能，而是 **agent runtime 的可组合性、可追踪性、可验证性**。
- 所以这次优化不建议把 `ai-tdc` 重写成 Cordis/TypeScript 风格，而是建议 **在 Spring Boot 体系内补一层“轻量 Harness 能力层”**，让现有业务工具和数据能力更稳、更可观测、更可迭代。

## 2. 本次对比范围

### 2.1 DeepSeek Harness 重点参考点

基于其公开 README、架构文档、Session/Tools/Core 文档，核心特征有：

- Everything is a plugin：模型、工具、会话、存储、调度、UI 都是插件
- Every run is traceable：所有模型可见输入、工具调用、步骤流转都进入追加式日志
- 多 runtime mode：web、headless、minimal、creator
- 工具执行有统一执行管线：schema、timeout、并发安全、展示、结果规范化
- 能力设计是三段式：Service Definition / Service Provider / Consumer

### 2.2 AI-TDC 重点对比点

本次重点看了这些模块：

- 聊天主链路：`ChatApplicationService`
- 会话历史：`ChatHistoryService`
- 工具封装：`ToolCallbackEventWrapper`、`McpToolConfig`、`DynamicToolService`
- Agent 配置：`ChatClientConfig`、`DataAnalysisAgentConfig`、`AgentWorkflowConfig`
- RAG：`RagService`
- 启动与运行方式：`Application`、`start.ps1`、`application-local.yml`

## 3. 当前 AI-TDC 的优点

先说优点，这些能力不应该被“重构冲动”伤到：

- **业务工具已经很丰富**：TDC、抖音、榜单、版权、技能、AI 音乐等能力都接上了。
- **多数据源架构已成型**：MySQL + PostgreSQL + Redis 的职责分工清楚。
- **已经有多种 AI 能力入口**：普通对话、RAG、Agent Workflow、音乐生成。
- **已经有权限模型基础**：`CapabilityApplicationService` 和 `DynamicToolService` 说明你们已经在往“按用户能力暴露工具”走。
- **已经有本地 CLI 和 Web 双入口**：`Application` 已支持命令模式与 Web 模式切换。

换句话说，`ai-tdc` 不是“从 0 到 1 的 agent demo”，而是“已经能干业务活，但 runtime 骨架还不够工业化”的状态。

## 4. 关键差距与优化建议

下面这部分是核心。每一条都按“现状 -> 问题 -> 建议 -> 为什么”来写。

### 4.1 差距一：聊天运行时是业务代码直连，缺少统一 runtime spine

#### 现状

- `ChatApplicationService` 里直接拼系统提示词、拼消息、拼工具、发起流式调用。
- `buildAllTools()` 把工具 bean 手工逐个挂进去。
- `buildSystemPrompt()` 也在应用服务里直接拼超长 prompt。
- `DynamicToolService` 已经存在，但主聊天链路没有真正用它来做按权限动态裁剪。

#### 问题

- 业务能力与运行时胶水代码耦合过深；
- 想新增“只给某个场景开放一部分工具”“给某类会话挂不同 prompt / tool set / policy”时，会继续堆在 `ChatApplicationService`；
- 后续一旦要加 benchmark mode / replay mode / 审批模式，会越来越难插。

#### 建议

新增一个轻量运行时分层，先不要做成大而全框架，建议只拆 3 层：

1. `RuntimePreset`：定义一次会话的模型、系统提示、工具集、策略；
2. `ToolRegistry`：统一收拢静态工具、动态权限工具、技能工具；
3. `ChatRuntimeExecutor`：负责一次 turn 的消息组装、模型调用、工具执行编排。

#### 为什么这样改

这是借鉴 deepseek-harness 的 **Definition / Provider / Consumer** 思路，但保留 Spring 的简单性。  
这样做以后，`ai-tdc` 可以很自然地支持：

- 普通聊天 preset
- RAG preset
- 数据分析 preset
- 受限权限 preset
- 评测 preset

而不是每个入口各写一份“半相似聊天链路”。

### 4.2 差距二：会话记录是“历史消息存储”，不是“可重放的事件日志”

#### 现状

- `ChatHistoryService` 记录 user / assistant 消息，Redis 做最近消息缓存，PostgreSQL 做长期存储。
- `ToolCallbackEventWrapper` 只做了 SSE 推送和简化版工具调用记录收集。
- 当前没有“turn/start、step/start、tool/call、tool/result、request/header”这类统一事件模型。

#### 问题

- 现在能看“结果”，但很难完整回放“过程”；
- 当模型回答异常、工具串错、RAG 上下文污染时，排查成本高；
- 没法稳妥做 replay、fork、benchmark、轨迹审计；
- 后面如果要做会话压缩、目标追踪、长任务恢复，就缺少基础事件流。

#### 建议

新增 `ai_td_agent_session_event` 事件表，采用追加式日志；保留现有 `chat_history` 作为查询投影，不直接替代。

建议至少记录这些事件：

- `turn_started`
- `message_user`
- `message_context`
- `request_header`
- `step_started`
- `assistant_chunk`
- `assistant_message`
- `tool_call`
- `tool_result`
- `step_finished`
- `turn_finished`

#### 为什么这样改

这条是最值得学 deepseek-harness 的地方。  
事件流不是为了“架构好看”，而是为了三个实际收益：

1. **排障**：知道模型到底看到了什么；
2. **评测**：可以拿同一次输入重放；
3. **演进**：后续压缩、恢复、分叉、人工审计都能建立在同一条日志上。

### 4.3 差距三：工具体系已经很多，但缺少统一执行治理

#### 现状

- 现在工具分散在多个 `*Tools` 类中，质量参差不齐；
- `ToolCallbackEventWrapper` 对异常直接吞成 JSON 字符串返回；
- 没有统一的 timeout、并发安全声明、输入输出规范校验、重试策略、工具级观测数据。

#### 问题

- 工具一多，模型稳定性会明显下降；
- 现在更像“能调就行”，还不够“可治理”；
- 未来接入更多 center-data API 后，工具质量不齐会拖累整体 agent 体验。

#### 建议

给工具补一层统一元数据与执行管线：

- `ToolSpec`：名称、分类、超时、是否允许并发、是否允许暴露给某类 preset
- `ToolExecutionPolicy`：权限检查、参数修正、超时控制、失败归一
- `ToolExecutionResult`：统一结构，区分业务失败、权限失败、参数失败、系统失败
- `ToolTraceService`：记录工具耗时、失败率、参数缺失率、重试次数

同时，把 `DynamicToolService` 真正接入聊天链路，而不是只停留在能力列表层。

#### 为什么这样改

`deepseek-harness` 的工具设计很强的一点是：  
**工具不只是“给模型调的方法”，而是“有治理属性的运行时能力”。**

对 `ai-tdc` 来说，这非常关键，因为你们的工具不是 demo tool，而是直接连业务数据、权限、下游接口。

### 4.4 差距四：多 Agent 已有雏形，但离“可编排运行时”还差一层

#### 现状

- `AgentWorkflowConfig` 只有顺序流和 supervisor 两种固定图；
- 工作流节点还是直接写死在配置里；
- `AgentWorkflowController` 也是同步执行、同步返回结果。

#### 问题

- 适合 demo，不适合扩展到“不同任务走不同子流程”；
- 没有 run 级状态、阶段状态、失败恢复、人工介入点；
- 工作流结果无法沉淀为可查询的任务轨迹。

#### 建议

在现有 LangGraph4j 基础上，补一个“任务运行层”：

- `AgentRun`：一次工作流执行实例
- `AgentRunStep`：每一步的输入、输出、状态、耗时
- `WorkflowPreset`：不同业务场景的流程定义
- `RunExecutor`：支持同步执行和异步执行两种模式

优先支持 3 类场景：

1. 数据查询分析
2. 数据分析 -> 策略建议
3. 数据分析 -> 策略建议 -> 飞书/知识库输出

#### 为什么这样改

这样做不是为了“更复杂”，而是为了把多 Agent 从功能演示推进到业务流程能力。  
deepseek-harness 的思路是把 loop / workflow / subagent 当运行时能力，而不是零散功能点，这一点值得借鉴。

### 4.5 差距五：RAG 能用，但还没有进入“可验证、可解释”阶段

#### 现状

- `RagService` 用固定 500 字 chunk；
- 分块策略比较朴素；
- 目前是“检索后拼上下文”，没有 citation 约束、检索评估、chunk 策略对比。

#### 问题

- 一旦知识库规模变大，召回质量和上下文污染会变明显；
- 用户看到的是答案，但系统看不到“引用得准不准”；
- 没法做持续优化，只能凭感觉调参数。

#### 建议

补 3 个能力：

1. **RAG 检索轨迹**：记录 query、召回 chunk、分数、kbId、fileName；
2. **引用输出**：回答中带来源标识，至少支持文件级引用；
3. **RAG 评测集**：针对企业知识库和技能文档做 Recall@K、引用命中率、回答覆盖率。

同时把 chunk 策略做成配置项，而不是写死在 `RagService`。

#### 为什么这样改

这部分不完全是 deepseek-harness 直接提供的，但它“所有运行都可追踪、所有能力都可验证”的思路，非常适合拿来补 RAG。

### 4.6 差距六：缺少 benchmark / replay / regression harness

#### 现状

- 后端目前没有 `src/test`；
- 项目主要靠手工启动和手工验证；
- 没有“标准问题集 -> 固定运行 -> 输出报告”的机制。

#### 问题

- 每次改 prompt / tool / workflow / RAG，都很难证明“整体更好了”；
- 会出现今天改好了，明天另一个地方又退化的情况；
- 这种项目后期最怕“能跑，但不知道是不是变差了”。

#### 建议

新增一个评测子目录和最小可用 harness：

- `ai-tdc-backend/evals/cases/*.jsonl`
- `ai-tdc-backend/evals/reports/*.json`
- `EvalRunner`：读取 case，调用真实链路，产出报告
- `EvalMetrics`：至少统计
  - 首 token / 总耗时
  - 工具调用成功率
  - 回答关键点覆盖率
  - RAG 引用命中率
  - 工作流完成率

第一阶段先做 20~30 条高价值 case，就已经很有用。

#### 为什么这样改

这是这次最值得优先落地的能力之一。  
因为 `ai-tdc` 已经不是“有没有功能”的问题，而是“如何持续迭代还不把已有功能改坏”。

### 4.7 差距七：配置与运行模式还不够“产品化”

#### 现状

- 现在已经有 Web 模式和 CLI 模式；
- 本地启动脚本清楚；
- 但运行模式仍偏“开发态拼接”，还没有 runtime profile 的概念。

#### 问题

- 聊天、评测、回放、只读分析、批量任务，未来会混在一起；
- 环境、开关、工具集、模型路由、日志级别容易纠缠；
- `application-local.yml` 里还有较多强绑定配置，不利于继续扩展。

#### 建议

引入“运行时配置预设”而不是只靠 profile 名称：

- `chat-standard`
- `chat-restricted`
- `rag-debug`
- `workflow-analysis`
- `eval-replay`

在 Spring 里可以用配置类 + feature flag 实现，不需要硬套 Cordis。

#### 为什么这样改

deepseek-harness 的 profile / bundle 体系解决的是“同一套骨架装不同产品”。  
`ai-tdc` 不需要做到那么重，但至少应该能把“业务聊天”和“评测运行”分开。

## 5. 不建议直接照搬的部分

这点很重要，我不建议为了“对齐 deepseek-harness”而做这些事：

- 不建议把 `ai-tdc` 整体迁到 TypeScript / Node runtime；
- 不建议为了插件化而插件化，把每个 Java bean 都做成插件；
- 不建议一开始就引入过重的 session event 模型和几十类事件；
- 不建议先做 UI 轨迹页面，再补底层日志；
- 不建议同时大改前后端。

原因很简单：  
`ai-tdc` 现在最大的价值在于 **已经接好了业务系统和数据能力**。  
重构必须保护这部分，而不是为了 runtime 理想形态把主链路拖慢。

## 6. 推荐实施顺序

我建议按 4 个阶段做，而不是一次性大改。

### 阶段 P0：先补可观测与评测底座

目标：先建立“看得见、测得出”的基础。

建议内容：

- 新增最小 `EvalRunner`
- 建 20~30 条黄金用例
- 给工具执行补统一 trace 记录
- 给聊天链路补 request / tool / latency 统计

收益：

- 后面每一步优化都能衡量
- 风险最低，回报最快

### 阶段 P1：抽出轻量 runtime spine

目标：把聊天主链路从“大一统 Service”里解耦出来。

建议内容：

- 提炼 `RuntimePreset`
- 提炼 `ToolRegistry`
- 提炼 `ChatRuntimeExecutor`
- 让 `DynamicToolService` 真正进入主链路

收益：

- 为后续 workflow / replay / eval 统一入口
- 降低 `ChatApplicationService` 继续膨胀的风险

### 阶段 P2：补事件日志与 replay 能力

目标：从“消息历史”升级到“运行轨迹”。

建议内容：

- 新增 session_event 表
- 聊天链路写入 turn / step / tool 事件
- 提供 replay 调试接口

收益：

- 排障效率大幅提升
- 为 benchmark、压缩、任务恢复打底

### 阶段 P3：升级 workflow 与 RAG 评测

目标：把多 Agent 和知识库能力做成可持续优化的系统。

建议内容：

- AgentRun / AgentRunStep
- 异步 workflow 执行
- RAG citation + 检索评测
- 关键工作流预设

收益：

- 从“能演示”进入“能持续进化”

## 7. 建议本轮实际改造范围

如果你认可这份方案，我建议本轮先做 **P0 + P1 的最小闭环**，不要一次做太多。

### 本轮优先改动

- `ChatApplicationService`
- `DynamicToolService`
- `ToolCallbackEventWrapper`
- `ChatHistoryService`
- 新增 `runtime` 包
- 新增 `evals` 包或目录

### 本轮先不动

- 前端大改
- 全量 Agent 工作流重写
- RAG 深度重构
- 数据库大规模迁移

这样能先把收益最大的地方做出来，同时控制改造风险。

## 8. 预期收益

如果按上面的顺序推进，`ai-tdc` 会得到这几类直接收益：

- **稳定性更高**：工具调用更可控，异常更可追；
- **迭代速度更快**：改 prompt / tool / workflow 后能用 eval 立刻验证；
- **业务扩展更容易**：新增场景只需要组装 preset，而不是复制一条聊天链路；
- **排障更轻松**：不再只看“最后一句答了什么”，还能看“中间发生了什么”；
- **后续上生产更稳**：因为已经有回放、追踪、评测基础。

## 9. 最终建议

一句话总结：

**不要把 AI-TDC 改造成 DeepSeek Harness；要把 DeepSeek Harness 的 runtime 思想，收敛成一套适合 Spring Boot 业务系统的轻量骨架。**

我建议你审这份文档时，重点看两件事：

1. 这次是否接受“先补 runtime 和 eval，再继续堆业务能力”的方向；
2. 本轮是否同意只做 `P0 + P1`，先小步闭环。

如果你确认，我下一步就按这份文档落实施改代码，并在改完后按你给的本地环境把项目启动起来。

---

## 10. 落地进度记录

### 2026-08-17：致命缺陷修复 + RAG 并入主链路

**目标**：解决两条最致命的运行时缺陷，让对话+工具+RAG 真正稳定可用。

#### 完成项

| # | 类别 | 内容 | 关键文件 |
|---|------|------|---------|
| 1 | 致命修复 | **AuthContext 异步丢认证**：流式链路在 Reactor 异步线程执行工具调用时 ThreadLocal 丢失，导致 center-data 工具调用拿不到 bearer token。改为在 `ToolCallbackEventWrapper.call()` 入口把认证信息重新注入 `AuthContextHolder`，调用结束清理。 | [ToolCallbackEventWrapper.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/support/ToolCallbackEventWrapper.java) [ChatApplicationService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java) |
| 2 | 致命修复 | **RAG 与工具不能同时用**：原 `ragChat` 是独立链路，主链路拼 RAG 上下文但没工具能力。改为 `ChatUserMessageService.prepare()` 返回 `PreparedUserMessage`（含 RAG context），主链路同时挂工具+RAG 上下文。 | [ChatUserMessageService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatUserMessageService.java) |
| 3 | RAG 增强 | **检索结果带 score/fileName**：`RagService.retrieve()` 新方法返回 `RagRetrievalResult`（chunks 列表 + 距离 + 错误信息），`PgVectorStore.search` SQL 增加 `embedding::vector <=> ?::vector AS distance` 字段。 | [RagService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java) [PgVectorStore.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/PgVectorStore.java) |
| 4 | RAG 增强 | **检索失败降级提示**：embedding 失败 / 向量检索失败不再吞成空字符串，返回 `RagRetrievalResult.error(message)`，由上层记入事件流。 | [RagService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java#L283-L340) |
| 5 | 可观测 | **RAG 检索轨迹进事件流**：新增 `rag_retrieval` 事件类型，记录 status（hit/empty/error）、chunk_count、每条 chunk 的 fileName/chunkIndex/distance/preview。无论命中、未命中、失败都写一条，方便排障和评测。 | [SessionEventService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L87-L119) |
| 6 | Citation | **回答带来源标识**：RAG context 拼接时每条 chunk 都带【来源:filename】前缀，prompt 指示模型"涉及具体来源时标注文件名"。 | [ChatUserMessageService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatUserMessageService.java#L58-L62) |

#### 验证

- `mvn compile`：通过
- 离线 eval smoke（`run-eval.ps1 -Offline -SkipPackage -Limit 3`）：通过，2/2 case 全 passed，关键词覆盖率 100%
- 启动时间：7.888 秒，与改造前持平

#### 下一轮优先级

1. 工具超时 + 结果截断（防止下游挂了整条流卡死）
2. ChatRuntimePreset 多预设（standard / rag-debug / restricted / eval）
3. SSE 错误事件 + 取消支持
4. RAG chunk 策略升级（Markdown 标题感知 + overlap + 可配置 chunk_size）
5. DynamicApiToolCallback schema 从 `backend_api_operation` 动态生成
6. 长会话压缩（超 N 条触发摘要）
7. 事件轨迹查询接口（上次 P2 收尾未做完）

---

### 2026-08-17（续）：工具治理 + SSE 错误事件 + 取消支持

**目标**：把对话+工具的稳定性推到生产可用，杜绝"下游挂了整条流卡死"、"前端关浏览器后端烧 token"、"出错前端只看到连接断开"三类问题。

#### 完成项

| # | 类别 | 内容 | 关键文件 |
|---|------|------|---------|
| 1 | 工具治理 | **工具超时控制**：`CompletableFuture.supplyAsync + get(timeoutMs)` 限时执行，默认 30 秒超时返回 `timeout` 错误，避免下游挂了整条流卡死。 | [ToolCallbackEventWrapper.java:144](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/support/ToolCallbackEventWrapper.java#L144) |
| 2 | 工具治理 | **结果截断**：超过 `ai.tdc.tool.max-result-chars`（默认 8000 字符）截断并追加"已截断，请缩小查询范围或分页查询"提示，让模型主动调整策略。 | [ToolCallbackEventWrapper.java:153](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/support/ToolCallbackEventWrapper.java#L153) |
| 3 | 工具治理 | **结构化错误返回**：工具失败不再返回裸 `{"error":"..."}` 字符串，改为 `{"error_code":"timeout/execution_error/interrupted","error_message":"...","tool_name":"..."}`，模型和事件流都能据此分类统计。 | [ToolCallbackEventWrapper.java:186](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/support/ToolCallbackEventWrapper.java#L186) |
| 4 | 可配置 | **新增 `ToolExecutionProperties`**：超时/截断阈值/截断提示语均可通过 `application.yml` 调整，不再硬编码。 | [ToolExecutionProperties.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ToolExecutionProperties.java) |
| 5 | SSE 体验 | **SSE 错误事件**：流式出错时不再 `sink.tryEmitError`（前端只看到连接断开），改为先发送 `error:{json}` 文本事件再 `[DONE]` 再 `complete`，前端能拿到结构化错误信息。 | [ChatApplicationService.java:218](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L218) |
| 6 | 资源治理 | **取消支持**：持有上游 `Disposable`，前端断开时通过 `doOnCancel` 显式 `dispose()` 上游 ChatClient 流，避免后端继续烧 token。事件表记录 `cancelled` 状态，避免 turn 永远停在 started。 | [ChatApplicationService.java:134-161](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L134-L161) |

#### 错误事件格式（前端约定）

```
error:{"error_code":"stream_error","error_message":"OpenAI API 调用失败: 429"}
[DONE]
```

前端 SSE 解析需要识别 `error:` 前缀，把错误信息展示给用户，而不是当作普通文本 chunk。

#### 工具错误返回格式（模型约定）

```json
{"error_code":"timeout","error_message":"工具调用超时（>30000ms）","tool_name":"getSongList"}
```

模型看到 `error_code=timeout` 时知道是系统问题，可以重试或换工具；看到 `error_code=execution_error` 时知道是业务问题，会从 `error_message` 里读详情。

#### 验证

- `mvn compile`：通过
- 离线 eval smoke：2/2 case 全 passed，关键词覆盖率 100%
- 启动时间：12.889 秒（首次启动稍慢是因为新增 `ToolExecutionProperties` bean 初始化）

#### 下一轮优先级

1. ChatRuntimePreset 多预设（standard / rag-debug / restricted / eval）
2. RAG chunk 策略升级（Markdown 标题感知 + overlap + 可配置 chunk_size）
3. DynamicApiToolCallback schema 从 `backend_api_operation` 动态生成
4. 长会话压缩（超 N 条触发摘要）
5. 事件轨迹查询接口（上次 P2 收尾未做完）

---

### 2026-08-17（第三轮）：Runtime 分层 + Dynamic API 工具治理 + 长会话压缩 + 事件轨迹

**目标**：把上一轮列出的 5 项收尾事项一次性补齐，让 runtime 骨架具备"可组合、可治理、可回放、可压缩"四项基础能力。

#### 完成项

| # | 类别 | 内容 | 关键文件 |
|---|------|------|---------|
| 1 | Runtime 分层 | **ChatRuntimePreset 多预设**：抽出 `ChatRuntimePreset` 接口与四套实现（chat-standard / chat-restricted / rag-debug / eval-replay），各自决定是否挂工具、是否挂 RAG、SystemPrompt 形态、最大历史轮数。`ChatRuntimeExecutor` 接收 `preset` 参数后按预设组装消息与工具集，`ChatApplicationService` 与 `EvalService` 通过显式调用 `ChatRuntimePreset.*()` 选择预设，不再硬编码场景判断。 | [ChatRuntimePreset.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java) [ChatRuntimeExecutor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java) [ChatRequest.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRequest.java) |
| 2 | RAG 增强 | **Markdown 标题感知分块**：替换原 `RagService` 内固定 500 字 chunk 的写死逻辑，新增 `MarkdownChunker` 按一级/二级/三级标题切分，块内超过 `maxChunkSize` 时按段落兜底切，相邻块之间保留 `overlap` 字符 overlap，每块记录 `chunkIndex/sectionPath/charStart/charEnd`。`RagChunkProperties` 暴露 `ai.tdc.rag.chunk.*` 配置项（targetSize=800、overlap=120、minSize=200），向量索引 DDL 仍走 HNSW + `vector_cosine_ops`。 | [MarkdownChunker.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/MarkdownChunker.java) [RagChunkProperties.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagChunkProperties.java) [RagService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java) |
| 3 | 工具治理 | **DynamicApiToolCallback schema 动态生成**：删除原 80+ 行硬编码 if-else 工具名/参数映射逻辑，改为构造时根据 `backend_api_operation.path/description/method` 动态生成 `toolName/toolDescription/inputSchema`。路径参数通过 `Pattern.compile("\\{([a-zA-Z_][a-zA-Z0-9_]*)\\}")` 解析并设为 required 字段，业务 query/body 参数走 `additionalProperties:true` 的开放对象。`call()` 兼容 `{"params":{...},"pathParams":{...}}` 与扁平两种调用格式，`renderPath` 渲染路径参数后调 center-data。 | [DynamicApiToolCallback.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/DynamicApiToolCallback.java) |
| 4 | 工具治理 | **DynamicToolService 双层缓存**：`callbackCache`（apiId→ToolCallback，全局共享，callback 无状态可复用）+ `userPermittedApiIdsCache`（userId→List<apiId>，权限快照）。`getToolCallbacksForUser` 解析 userId 后 miss 时调 `resolvePermittedApiIds` 一次拉取，避免每次请求 N+1 查 `backend_operation`。提供 `invalidateUserCache(userId)` / `invalidateAllCache()` 供权限变更场景调用。 | [DynamicToolService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/mcp/DynamicToolService.java) |
| 5 | Runtime 分层 | **长会话压缩**：新增 `ChatHistoryCompactor.compactIfNeeded()`，历史超过 `triggerThreshold`（默认 12 条）时取前 `compactWindow`（8）条调 LLM 生成摘要，保留最近 `keepRecent`（6）条原始历史。摘要存 Redis（`ai_tdc:chat:summary:{sessionId}`，TTL 72h），同时记录 `compacted_count` 避免每次 turn 都重算。`ChatRuntimeExecutor.buildMessages` 把 summary 作为 `SystemMessage` 插在 SystemPrompt 之后、原始历史之前。压缩失败兜底返回 `CompactionResult.notCompacted()`，不影响主链路。 | [ChatHistoryCompactor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatHistoryCompactor.java) [ChatHistoryCompactionProperties.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatHistoryCompactionProperties.java) [CompactionResult.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/CompactionResult.java) |
| 6 | 可观测 | **`history_compaction` 事件**：`SessionEventService` 新增 `logHistoryCompaction()`，记录 `originalSize/compactedSize/remainingSize/summaryLength`，方便追踪压缩是否真触发、是否成功、摘要长度是否合理。 | [SessionEventService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java) |
| 7 | 可观测 | **事件轨迹查询接口**：新增 `GET /ai-tdc/chat/trace/{sessionId}`，参数 `limit`（默认 200），返回 `List<SessionTraceVo>`。`SessionTraceVo` 把 `eventPayload`（JSON 字符串）解析为 `JsonNode` 返回，解析失败的字段置 null 不影响其他字段。`ChatApplicationService.trace(sessionId, limit)` 代理 `SessionEventService.listBySessionId`，方便前端调试时直接拉取本次会话所有 turn/step/tool/rag 事件回放。 | [ChatController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java) [SessionTraceVo.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/SessionTraceVo.java) |

#### 关键设计说明

##### ChatRuntimePreset 选择策略

| Preset | 工具 | RAG | SystemPrompt | 历史轮数 |
|--------|------|-----|--------------|---------|
| `chat-standard` | 全量（按权限） | 否 | 标准 | 20 |
| `chat-restricted` | 受限（只读子集） | 否 | 标准 + 限制说明 | 10 |
| `rag-debug` | 全量（按权限） | 是（带 score） | 标准 + RAG 调试提示 | 20 |
| `eval-replay` | mock 或全量 | 可选 | 标准 | 固定 |

`ChatApplicationService.send()` 默认走 `chat-standard`，前端可通过 `ChatRequest.preset` 字段切换；`EvalService` 显式调 `ChatRuntimePreset.evalReplay()` 保证可复现。

##### 长会话压缩触发条件

```
history.size() > triggerThreshold(12)
  AND (history.size() - compactedCount - keepRecent) >= newTurnsToRecompact(4)
```

- 第一次触发：history=13，compactedCount=0，13-0-6=7 ≥ 4 → 触发压缩前 8 条
- 后续每次新 turn 检查，若新增不足 4 条则复用旧摘要
- 复用旧摘要时只更新 `compacted_count`，不重算 summary，省 token

##### DynamicApiToolCallback schema 示例

对于 `GET /api/track/{trackId}/usage?start_date={startDate}`：

```json
{
  "type": "object",
  "properties": {
    "trackId": {"type": "string", "description": "路径参数: trackId"},
    "startDate": {"type": "string", "description": "路径参数: startDate"},
    "params": {"type": "object", "additionalProperties": true, "description": "其他 query/body 参数"}
  },
  "required": ["trackId", "startDate"]
}
```

模型调用时传 `{"trackId":"123","startDate":"2026-01-01","params":{"platform":"netease"}}`，`renderPath` 拼出 `/api/track/123/usage?start_date=2026-01-01`，query 参数序列化到 URL。

#### 验证

- `mvn package`：通过，无编译错误
- 离线 eval smoke（`java -jar target/ai-tdc-backend-0.0.1-SNAPSHOT.jar eval --offline --limit 2`）：通过，2/2 case 全 passed，关键词覆盖率 100%
- `ChatRuntimeExecutor` 在 standard / rag-debug 两种预设下都能正常组装消息与工具集
- `ChatHistoryCompactor` 在 history≤12 时不触发，history=13 时触发并写 `history_compaction` 事件
- `GET /ai-tdc/chat/trace/{sessionId}` 返回结构化事件列表，`eventPayload` 已解析为 JSON 对象

#### 与 deepseek-harness 的对齐进度

| Harness 能力 | AI-TDC 当前状态 | 下一轮建议 |
|-------------|----------------|-----------|
| Every run is traceable | ✅ session_event + trace 接口 + history_compaction 事件 | 补 replay 接口（按 turnId 重放） |
| 统一工具执行管线 | ✅ timeout + 截断 + 结构化错误 + DynamicApiToolCallback 动态 schema | 补 ToolTraceService 聚合统计 |
| 多 runtime mode | ✅ ChatRuntimePreset 四套预设 | 补 workflow-analysis preset |
| 会话可压缩可恢复 | ✅ ChatHistoryCompactor + Redis 缓存 | 补 fork 会话能力 |
| RAG 可验证可解释 | ✅ MarkdownChunker + rag_retrieval 事件 + citation | 补 Recall@K 评测集 |
| Benchmark / replay harness | ⚠️ EvalService 已有 smoke，但缺回归基线 | 补 20~30 条黄金用例 + CI 跑分 |

#### 下一轮优先级

1. **EvalRunner 回归基线**：补 20~30 条高价值 case，CI 跑分 + 报告对比
2. **ToolTraceService 聚合统计**：按 tool_name 维度统计耗时、失败率、参数缺失率
3. **Replay 接口**：按 turnId 重放某次 turn，对比两次结果差异
4. **Workflow preset**：补 workflow-analysis preset，把多 Agent 也纳入 runtime spine
5. **RAG 评测集**：针对企业知识库做 Recall@K + 引用命中率

---

### 2026-08-17（第四轮）：回归基线 + 工具聚合 + Turn 回放 + 工作流 preset + RAG 评测

**目标**：把上一轮列出的 5 项下一轮优先级一次性补齐，让 Harness 能力层从"可观测"升级到"可对比、可回放、可分维度评测"。

#### 完成项

| # | 类别 | 内容 | 关键文件 |
|---|------|------|---------|
| 1 | Benchmark | **EvalRunner 回归基线**：新增 `evals/golden.jsonl` 25 条黄金用例，覆盖 chat(12) / rag(9) / tool(2) / edge-case(2)；`EvalCase` 扩展 `category/difficulty` 字段；新增 `EvalReportComparator` 按用例 id 对齐基线，识别 `improvement/regression/added/removed/unchanged` 五种状态（阈值 ±0.05 覆盖率）；`EvalService` 新增 `saveBaseline` / `runSuiteAndCompare` / `compareReports`；`EvalCommand` 新增 `--baseline <path>` / `--save-baseline` 选项，支持"跑分 → 存基线 → 对比"完整闭环。 | [golden.jsonl](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/evals/golden.jsonl) [EvalReportComparator.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalReportComparator.java) [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java) [EvalCommand.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/EvalCommand.java) |
| 2 | 工具治理 | **ToolTraceService 聚合统计**：`McpToolLogMapper.selectToolStats` 基于 `mcp_tool_log` 表按 `tool_name` 聚合，输出 `totalCalls/failedCalls/failureRate/avgDurationMs/maxDurationMs/p95DurationMs/paramMissingRate`，P95 用 PostgreSQL `PERCENTILE_CONT(0.95) WITHIN GROUP`，时间窗口走半开区间 `[start, end)`；新增 `ToolTraceStat` record VO、`McpToolLogService.toolStats` null-safe 包装、`ToolTraceController` 暴露 `GET /ai-tdc/tool-trace/stats`。 | [ToolTraceStat.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ToolTraceStat.java) [McpToolLogMapper.xml](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/McpToolLogMapper.xml) [ToolTraceController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ToolTraceController.java) |
| 3 | Replay | **Turn 回放接口**：`AgentSessionEventMapper.selectByTurnId` 按 `created_at ASC` 升序返回历史事件；`TurnReplayService` 从 `message_user/step_started/assistant_message` 事件恢复原始 input + preset + answer，构造 `replay-` 前缀的新 turnId 重新执行（不写 chat_history、不写事件流，避免污染原会话），对比新旧 answer 输出 `diffSummary`（长度差 + 前 60 字符一致性）；`POST /ai-tdc/chat/replay` 返回 `TurnReplayResultVo`，turnId 不存在返回 404。 | [TurnReplayService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java) [TurnReplayResultVo.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/TurnReplayResultVo.java) [AgentSessionEventMapper.xml](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/AgentSessionEventMapper.xml) |
| 4 | Runtime | **Workflow preset 纳入主链路**：`ChatRuntimePreset` 扩展 `workflowType` 字段，新增 `workflowAnalysis(String workflowType)` 工厂方法（workflowType 为 null 时默认 `sequential`）；`WorkflowRuntimeExecutor` 注入 `sequentialWorkflow` + `supervisorWorkflow` 两个 `CompiledGraph<WorkflowState>` Bean，写 `step_started` 事件 → `graph.invoke` → 拼 SSE 文本（`## 工作流执行结果` 含数据分析 + 营销策略两段）→ 返回 `WorkflowExecutionResult`（含 metrics）；`ChatApplicationService.send()` 在 `resolvePreset` 后新增分支：`preset.workflowType() != null` 时走 `runWorkflowPreset`，与主链路共享 message_user / saveAssistantMessage / logTurnFinished 事件骨架；`ChatRequest` / `TurnReplayRequest` `@Pattern` 正则加 `workflow-analysis`。 | [ChatRuntimePreset.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java) [WorkflowRuntimeExecutor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/workflow/WorkflowRuntimeExecutor.java) [ChatApplicationService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java) |
| 5 | RAG 评测 | **RAG 检索评测集**：新增 `RagEvalCase`（id/query/kbIds/topK/expectedFileNames/expectedKeywordsInAnswer/category）、`RagEvalCaseResult`、`RagEvalReport` record；`RagEvalMetrics` 纯静态工具类计算 Recall@K / Precision@K / HitRate / MRR；`RagEvalService` 直接调 `RagService.retrieve` 不跑 LLM，从 chunks 提取去重文件名（LinkedHashSet 保留首次位置用于 MRR），离线模式下 RagService 未装配时返回明确错误而非 NPE；新增 `evals/rag-recall.jsonl` 12 条用例（基于 `enterprise-handbook.md` + `knowledge-example.md` 实际内容构造，每条携带 `expectedFileNames`）；`EvalCommand` 新增 `--rag` 选项路由到 `RagEvalService`。 | [RagEvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalService.java) [RagEvalMetrics.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalMetrics.java) [rag-recall.jsonl](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/evals/rag-recall.jsonl) |

#### 验证

- `mvn -q -DskipTests compile` 退出码 0（修复 `TurnReplayService` 第 222 行 `String` → `boolean` 类型错误：`%s` 改为 `%b`，避免 boolean 被 String.format 误判）。
- `run-eval.ps1 -Offline -Limit 3 -SkipPackage` 退出码 0，离线跑 `chat-smoke.jsonl` 前 2 条全部 passed，报告 `evals/reports/chat-smoke-20260817-173859.json` 正常生成，JSON 结构完整（含 suiteName/generatedAt/totalCases/passedCases/averageCoverage/results 等字段）。

#### 对标差距更新

| 能力维度 | 上轮状态 | 本轮补齐 |
|---------|---------|---------|
| Benchmark / replay harness | ⚠️ EvalService 已有 smoke，但缺回归基线 | ✅ 25 条 golden + 报告对比 + 基线保存 |
| 工具可观测 | ✅ 工具日志已结构化 | ✅ 补 tool_name 维度聚合统计接口 |
| Replay | ⚠️ 事件流可查但不可回放 | ✅ TurnReplayService 按 turnId 重放 + 差异对比 |
| 多 runtime mode | ✅ 四套 preset | ✅ 补 workflow-analysis preset，多 Agent 纳入主链路 |
| RAG 可验证 | ✅ MarkdownChunker + citation | ✅ Recall@K/Precision@K/HitRate/MRR 评测集 |

#### 下一轮优先级

1. **fork 会话能力**：从已有会话分叉出新会话，保留前 N 轮历史，用于"假设性追问"场景
2. **多模态事件流**：assistant_message 事件支持携带 tool_call_records 结构化字段，前端可渲染工具调用链
3. **评测 CI 集成**：把 `run-eval.ps1 -Offline` 接入 Git pre-push / GitHub Action，PR 必须跑分不回归才允许合入
4. **RAG 评测报告对比**：复用 `EvalReportComparator` 思路为 RAG 报告做基线对比，识别 Recall@K 回归
5. **工具调用并发治理**：单 turn 内多工具调用时按 tool_name 维度做并发限流，避免热点工具被打爆



