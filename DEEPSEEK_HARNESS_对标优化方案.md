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
