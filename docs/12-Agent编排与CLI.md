# Agent 编排与 CLI

> **板块定位**：在主聊天链路（`ChatRuntimeExecutor`）之上提供两类"多 Agent"能力——**agent-as-tool 子代理并行编排**（主 agent 把复杂任务拆成多个子任务并行派发）与**独立的数据分析 Agent**（专用 ChatClient + SSE 流式接口），并让同一个 Spring Boot 进程同时具备 Web 服务与命令行两种运行形态。
> **关键源码目录**：`com/aitdc/runtime/chat`、`com/aitdc/config/ai`、`com/aitdc/controller/agent`、`com/aitdc/cli`
> **阅读难度**：★★☆

> ⚠️ **本文档早期版本描述的 LangGraph4j 图编排方案已整体移除**（2026-09 前后）。`AgentWorkflowConfig`、`WorkflowState`、`WorkflowRuntimeExecutor`、`AgentWorkflowController`、`MarketingStrategyAgent(Impl)`、`agent/node`、`agent/state`、`agent/graph`、`WorkflowRequest`、`ChatRuntimePreset.workflowAnalysis`、`ChatApplicationService.runWorkflowPreset`、CLI 的 `agent run` 子命令均已删除，pom 中 `langgraph4j-core` / `langgraph4j-spring-ai` 依赖已移除（可查 git 历史）。现在的多 Agent 编排走 `SubagentDispatchTool` 的 agent-as-tool 模式，见下文。

## 一、整体设计

本板块解决两个彼此独立、但都"游离在主聊天链路之外"的问题：

1. **多 Agent 编排（agent-as-tool）**：复杂调研任务（多平台/多歌手/多榜单并行收集）单线工具循环效率低。`SubagentDispatchTool` 作为主 agent 工具列表中的一个可调用工具，由模型自主决定是否拆分子任务，每个子任务在专用线程池里跑完整的多轮工具循环，只回传压缩摘要。
2. **CLI 双模式**：运维/调参场景需要能在不发 HTTP 请求的情况下直接跑通聊天、查数据、跑评测。最简单可靠的做法是复用同一个 Spring 容器，只是在启动时切换到"无 Web"形态。

两者的组织关系：

| 组件 | 职责 | 入口 |
|------|------|------|
| `SubagentDispatchTool` | agent-as-tool 编排工具（工具名 `dispatch_research_subagent`） | `ChatRuntimeExecutor` 装配进工具列表 |
| `SubagentControlService` | 子 agent 运行控制注册表（精准停单个 / 整轮联动停止） | `@Component` |
| `ToolNameTolerantToolCallingManager` | 工具名幻觉容错（snake_case 归一化改写） | `ChatClientConfig.@Bean`（主/备模型共用） |
| `DataAnalysisController` + `DataAnalysisAgentConfig` | 独立数据分析 Agent（专用 ChatClient + SSE） | `POST /ai-tdc/agent/data-analysis` |
| `AiTdcCommand` + 子命令 | CLI 双模式入口 | `Application.main` |

关键依赖版本（[pom.xml](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/pom.xml#L20-L29)）：Spring Boot 4.0.7、Java 25、Spring AI **2.0.1**（从 2.0.0-RC1 升级，修复 `OpenAiChatModel$ChunkMerger` 空 chunk 触发 `NoSuchElementException` 的流式合并崩溃）、LangChain4j 1.14.1、picocli 4.7.6（**仅 core**）。

## 二、核心流程

### 2.1 子代理并行编排（SubagentDispatchTool）

模型视角：工具列表里多了一个 `dispatch_research_subagent`，入参契约（[SubagentDispatchTool.java#L143-L184](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L143-L184) 手工构建 JSON Schema）要求 `subtasks` 数组，每项含自包含的 `agent_name`（2-10 字短名）与 `objective`（查什么 + 指标 + 时间范围 + 平台/口径——子 agent 看不到主对话上下文，目标必须自带）。

`call(toolInput)`（[SubagentDispatchTool.java#L195-L225](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L195-L225)）的执行顺序：

1. 解析 `subtasks`，空列表直接返回结构化错误 `empty_subtasks`
2. 超过 `max-subagents-per-turn`（application.yml 配置，默认 4）时**截断**并附 `notice` 引导模型合并相似子任务
3. 每个子任务分配 `agentId`（`sa-` + 8 位随机串），进入 `dispatch(...)`

`dispatch(tasks, capNotice)`（[SubagentDispatchTool.java#L232-L269](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L232-L269)）：

1. 逐个 `subagentControlService.register(sessionId, agentId)`，并向 SSE 管道写 `agent:` 前缀的 `start` 事件（前端据此渲染子 agent 卡片）
2. `CompletableFuture.supplyAsync(() -> runSubagent(task), EXECUTOR)` 并行执行——`EXECUTOR` 是**静态共享线程池**（core 4 / max 8 / 队列 32，守护线程命名 `subagent-worker-N`，[SubagentDispatchTool.java#L73-L81](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L73-L81)）
3. `allOf(...).join()` 等全部跑完（整体超时由 `LongRunningTool` 机制的 `subagent-timeout-ms` 兜底，默认 10 分钟）
4. 逐个取结果并写 `finish` 事件；单个子 agent 崩溃转成结构化错误条目，**不炸整轮流**

`runSubagent(task)`（[SubagentDispatchTool.java#L277-L309](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L277-L309)）每个子 agent 的独立循环：

1. 先查 `subagentControlService.isStopped(...)`——用户已手动终止则直接返回 `stopped` 态
2. 用 `wrapperFactory` 把主 agent 的原始工具逐个包一层（独立 `agentId` + 独立调用计数 `subagent-max-tool-calls`，默认 20），子 agent 与主 agent 共用同一套依赖（事件管道/日志/限流）
3. `chatClient.prompt().system(子 agent 提示词).user(objective).tools(...).call().content()` 阻塞式跑完整多轮工具循环
4. 摘要截断到 2000 字符（`SUMMARY_MAX_CHARS`），`finally` 里 `unregister` 注销控制表

### 2.2 子 agent 停止联动（SubagentControlService）

按会话维度维护两张 `ConcurrentHashMap`：`runningAgents` 与 `stoppedAgents`（[SubagentControlService.java#L24-L81](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentControlService.java#L24-L81)）。停止是**标记式**的：子 agent 的工具包装器在每个工具调用边界检查标记，命中即中止并把"已被用户终止"作为结果回传给主 agent；不做线程强杀（阻塞中的模型调用无法安全中断）。两类入口：

- `stopAgent(sessionId, agentId)`：前端子 agent 卡片上的「手动终止」按钮，精准停单个
- `stopAll(sessionId)`：用户停整轮对话时联动，避免上游 dispose 后子 agent 还在工具循环里空跑

### 2.3 工具名幻觉容错（ToolNameTolerantToolCallingManager）

背景：模型偶尔把 camelCase 工具名幻觉成 snake_case（`searchTables` → `search_tables`），`DefaultToolCallingManager` 精确匹配失败直接抛 `IllegalStateException: No ToolCallback found`，导致整轮流失败并触发备用模型降级。

方案（[ToolNameTolerantToolCallingManager.java#L60-L118](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java#L60-L118)）：执行工具前把响应中的工具调用名做**归一化匹配**——`normalizeKey` 小写并去掉 `_`/`-` 分隔符（[ToolNameTolerantToolCallingManager.java#L123-L125](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java#L123-L125)），命中已注册工具则重建 `Generation` 把名字改写为注册名再交给委托执行；未命中（真幻觉出的不存在的工具）保持原样走原有报错路径。

装配：`ChatClientConfig.toolCallingManager`（[ChatClientConfig.java#L45-L56](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L45-L56)）声明该 `@Bean` 后，默认 `ToolCallingManager`（`@ConditionalOnMissingBean`）自动退避——主模型 `OpenAiChatModel` 自动用它，备用模型在 `FallbackChatClientConfig` 中显式注入同一 Bean，**主/备共用一套容错逻辑**。

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|------------------|------|
| `SubagentDispatchTool.getToolDefinition` | [SubagentDispatchTool.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L125-L186) | 工具名 `dispatch_research_subagent` + 手工 JSON Schema（subtasks 数组契约） |
| `SubagentDispatchTool.call` | [SubagentDispatchTool.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L195-L225) | 解析子任务 → 超上限截断 → 进入 dispatch |
| `SubagentDispatchTool.runSubagent` | [SubagentDispatchTool.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L277-L309) | 单个子 agent 独立工具循环 + 摘要截断 + 注销 |
| `SubagentControlService.stopAgent/stopAll` | [SubagentControlService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentControlService.java#L59-L75) | 标记式停止（单 agent / 整轮联动） |
| `ToolNameTolerantToolCallingManager.rewriteToolCallNames` | [ToolNameTolerantToolCallingManager.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java#L60-L118) | 工具名归一化改写（camelCase ↔ snake_case 容错） |
| `ChatClientConfig.toolCallingManager` | [ChatClientConfig.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L45-L56) | 容错 ToolCallingManager Bean（主/备模型共用） |
| `DataAnalysisAgentConfig.dataAnalysisChatClient` | [DataAnalysisAgentConfig.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/DataAnalysisAgentConfig.java#L44-L50) | 专用 ChatClient（系统提示词 + `TdcTools`） |
| `DataAnalysisController.dataAnalysis` | [DataAnalysisController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L54-L69) | SSE 流式数据分析 + 防缓冲头 |
| `DataAnalysisController.agents` | [DataAnalysisController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L76-L84) | 可用 Agent 列表（硬编码单元素） |
| `AiTdcCommand` | [AiTdcCommand.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/AiTdcCommand.java#L16-L23) | CLI 顶层命令，声明 chat/query/eval 三个子命令 |

## 四、数据模型 / 用例格式

### 4.1 子任务契约（SubagentDispatchTool）

子任务在工具内部用私有 record 承载（[SubagentDispatchTool.java#L94](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L94)）：

```java
private record SubagentTask(String agentId, String agentName, String objective) {}
```

模型侧输入输出都是**手工构建的 JSON ObjectNode**（非 Jackson 绑定 DTO）：

- 入参 schema：`subtasks[]`，每项必填 `agent_name` + `objective`
- 单个子 agent 结果（`buildAgentResult`，[SubagentDispatchTool.java#L319-L326](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L319-L326)）：`agent_id` / `agent_name` / `status`（`success` / `error` / `stopped`）/ `summary`
- 整体返回：`subagent_results` 数组 + 可选 `notice`（子任务超上限截断提示）
- 结构化错误（`buildErrorJson`）：`error_code` + `error_message`——工具内部异常**不抛出**，转成 JSON 让主 agent 自行决策
- 生命周期事件：SSE 管道里以 `agent:` 前缀推送（`event=start|finish`、`agent_id`、`status`、`objective`、`summary`），前端按前缀渲染子 agent 卡片

### 4.2 请求/响应（数据分析 Agent）

| 类型 | 字段 | 命名 |
|------|------|------|
| `DataAnalysisRequest` | `query`、`analysisType` | `analysisType` 显式 `@JsonProperty("analysis_type")` |
| `AgentInfo` | `name`、`displayName`、`description`、`endpoint` | `displayName` 显式 `@JsonProperty("display_name")` |

`DataAnalysisController.dataAnalysis` 在 analysisType 非空时把它拼进 user prompt（`【分析类型：xx】` 前缀，[DataAnalysisController.java#L62-L64](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L62-L64)），空则直接用 `query`。

## 五、接口清单 / 命令清单

### 5.1 HTTP 接口

| 方法 | 路径 | 行为 | 是否接事件流/历史 |
|------|------|------|------------------|
| POST | `/ai-tdc/agent/data-analysis` | SSE 流式数据分析，`produces=text/event-stream` | ❌ 纯文本流，不落会话历史 |
| GET | `/ai-tdc/agent/agents` | 返回可用 Agent 列表 | — |

> 原 `POST /ai-tdc/agent/workflow/run`（裸执行版工作流接口）已随 LangGraph4j 方案移除；子代理编排没有独立 HTTP 入口，它挂在主聊天链路 `POST /ai-tdc/chat/send` 的工具列表里由模型自主调用。

`data-analysis` 在写 SSE 前显式设置两个防缓冲头（[DataAnalysisController.java#L58-L61](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L58-L61)）：

- `Cache-Control: no-cache, no-store, max-age=0, must-revalidate, no-transform`
- `X-Accel-Buffering: no`

`GET /agents` 目前是**硬编码单元素列表**（[DataAnalysisController.java#L76-L84](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L76-L84)），未做注册表发现。

### 5.2 CLI 命令

顶层 `AiTdcCommand`（picocli `@Command(name="ai-tdc")`）声明三个子命令（[AiTdcCommand.java#L16-L23](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/AiTdcCommand.java#L16-L23)）：

| 命令 | 关键参数 | 衔接逻辑 |
|------|---------|---------|
| `chat` | `-m/--message`（缺省进 REPL） | 注入 `ChatClient` 默认 Bean；REPL 逐行读 stdin，`exit/quit/q` 退出 |
| `query` | `<toolName> [args...]` | 反射在 `TdcTools` 里找"返回 String 且全 String 形参"的同名方法，缺参用 `null` 占位 |
| `eval` | 见文档 14 | 三级降级：`--rag` → `--file` → `--suite` → 默认集 |

> 原 `agent run` 子命令（`AgentRunSubCommand`）已随 LangGraph4j 方案移除，但 `Application.CLI_COMMANDS` 白名单仍保留 `"agent"` 字符串（见第七节技术债 2）。

`QueryCommand` 的反射筛选条件与占位逻辑见 [QueryCommand.java#L53-L85](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/QueryCommand.java#L53-L85)；异常会解包 `InvocationTargetException` 取真实 cause 再记日志（[#L66-L71](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/QueryCommand.java#L66-L71)）。

### 5.3 调用示例

走主链路的事件流版（子代理编排的唯一入口，模型自主决定是否拆分子任务）：

```bash
curl -N -X POST 'http://localhost:8280/ai-tdc/chat/send' \
  -H 'Content-Type: application/json' \
  -H 'Authorization: Bearer <token>' \
  -d '{"conversationId":"s1","message":"同时调研腾讯/网易/抖音三个平台本周的热歌趋势并对比"}'
```

数据分析 Agent 版（SSE 流式，不落历史）：

```bash
curl -N -X POST 'http://localhost:8280/ai-tdc/agent/data-analysis' \
  -H 'Content-Type: application/json' \
  -H 'Authorization: Bearer <token>' \
  -d '{"query":"分析抖音音乐传播数据","analysis_type":"trend"}'
```

CLI 版：

```bash
java -jar ai-tdc-backend-0.0.1-SNAPSHOT.jar chat -m "你好"      # 单次对话
java -jar ai-tdc-backend-0.0.1-SNAPSHOT.jar query queryChartData hot 2026-07-01
java -jar ai-tdc-backend-0.0.1-SNAPSHOT.jar eval --suite golden --offline   # 见文档 14
```

## 六、值得学习的技术点

### ★ 1. Web/CLI 双模式共存：靠"首个参数白名单"分流，不靠 profile

[Application.java#L52-L65](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/Application.java#L52-L65)：

```java
if (args.length > 0 && isCliCommand(args[0])) {
    var context = new SpringApplicationBuilder(Application.class)
        .web(WebApplicationType.NONE)
        .properties(buildCliProperties(args))
        .headless(false)
        .run(args);
    int exitCode = context.getBean(CommandLine.class).execute(args);
    System.exit(exitCode);
} else {
    SpringApplication.run(Application.class, args);
}
```

要点：

- 判据是 `CLI_COMMANDS = {"chat","query","agent","eval","-h","--help","-V","--version"}`（[Application.java#L32-L33](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/Application.java#L32-L33)），**不是 Spring profile**。这样 `java -jar app.jar` 默认还是 Web 服务，不会误切。
- CLI 模式经 `WebApplicationType.NONE` 关闭 Web 容器，`@Value`/Bean 依然可用，命令能直接注入 `ChatClient`。
- `headless(false)` 是为保留 AWT 能力（picocli 帮助/交互场景）。
- `System.exit(exitCode)` 保证容器不因非 Web 线程存活而挂住。
- 注意：白名单里的 `"agent"` 目前已无对应子命令（`agent run` 已随 LangGraph4j 移除），命中后 picocli 会提示未知子命令并打印用法帮助（非零退出码），属于无害残留（见第七节技术债 2）。

### ★ 2. buildCliProperties：用启动参数"钉住"CLI 专属环境

[Application.java#L83-L94](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/Application.java#L83-L94) 注入 4 个属性：

| 属性 | 值 | 目的 |
|------|-----|------|
| `server.port` | `0` | 即便有 Web 相关自动配置也不占端口 |
| `spring.main.lazy-initialization` | `true` | 命令用不到的 Bean 不初始化，冷启动更快 |
| `ai.tdc.cli-mode` | `true` | 业务代码可据此跳过 Web 专属逻辑 |
| `ai.tdc.eval.offline` | `isOfflineEval(args)` | 离线评测开关 |

当且仅当 `args[0]=="eval"` 且含 `--offline` 时，额外把 **15 个 MCP autoconfiguration**（server + client 两侧）塞进 `spring.autoconfigure.exclude`（[Application.java#L34-L50](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/Application.java#L34-L50)）。这一步是必要的：离线评测试图在无外部依赖的环境里跑，MCP 相关自动配置会尝试建立连接并拖慢/破坏启动。

### ★ 3. 为什么不用 picocli-spring-boot-starter

[pom.xml#L104-L109](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/pom.xml#L104-L109) 的注释给出了答案：`picocli-spring-boot-starter` 会**锁死 Spring Boot 2.7**，与本项目的 Boot 4.0.7 不兼容。于是只引 `picocli` core，自己实现容器桥接：

- `CliConfig` 用 `new CommandLine(mainCommand, new SpringBeanFactory(applicationContext))` 构造 `CommandLine` Bean（[CliConfig.java#L26-L29](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/CliConfig.java#L26-L29)）
- `SpringBeanFactory implements CommandLine.IFactory`：`context.getBean(cls)` 优先，`BeansException` 时回退 `cls.getDeclaredConstructor().newInstance()`（[SpringBeanFactory.java#L24-L36](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/support/SpringBeanFactory.java#L24-L36)）

回退分支是必需的：picocli 内置帮助组件（`HelpCommand` 等）不在 Spring 容器里，纯反射构造即可。

### ★ 4. 子代理编排的"决策权分层"设计

`SubagentDispatchTool` 把多 Agent 编排从"代码写死的图"改成"模型自主的工具调用"，几个值得借鉴的取舍：

- **决策权在模型**：是否拆分、拆几个子任务完全由主 agent 判断，工具描述里写明了使用门槛（"能拆成 2 个以上互不依赖的分支才用，简单问题禁止使用"，[SubagentDispatchTool.java#L134-L141](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L134-L141)），避免简单问题被过度编排。
- **上下文隔离**：子 agent 看不到主对话，objective 必须自包含；结果只回传 ≤2000 字摘要，不把全量中间结果灌回主 agent 上下文。
- **错误隔离**：单个子 agent 失败/被终止返回结构化错误条目，主 agent 交叉校验后自行决定重试、跳过或基于已有信息作答。
- **静态共享线程池 + 有界队列**（[SubagentDispatchTool.java#L73-L81](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L73-L81)）：每个子 agent 是一次阻塞式模型调用循环，池化避免线程膨胀；队列打满时 `ThreadPoolExecutor` 默认由调用线程兜底执行，不丢任务。

## 七、已知问题 / 技术债 / 注意事项

1. **DTO 命名策略不统一（技术债）**
   - ai-tdc 已脱离 Nacos，配置全量在 application.yml，**未配置全局 Jackson snake_case**；请求 DTO 实测按 Java 字段名（camelCase）绑定（[SendMessageRequest.java#L10-L12](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/dto/SendMessageRequest.java#L10-L12) 有明确说明）。
   - 而 `DataAnalysisRequest.analysisType` 与 `AgentInfo.displayName` 又各自用 `@JsonProperty` 手动转下划线。
   - 同一板块内两种命名策略并存，属于需要在收敛时统一清理的债。
2. **CLI 白名单残留 `"agent"`**：`agent run` 子命令（`AgentRunSubCommand`）已随 LangGraph4j 方案删除，但 `Application.CLI_COMMANDS` 仍保留 `"agent"` 字符串（[Application.java#L32-L33](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/Application.java#L32-L33)）——命令行首参传 `agent` 会进入 CLI 形态，picocli 提示未知子命令并打印用法帮助（非零退出码），不会误启 Web 服务，属无害残留，建议随下次清理移除。
3. **`GET /ai-tdc/agent/agents` 硬编码**：返回单元素列表，新增 Agent 不会自动出现。
4. **数据分析 Agent 不落历史**：`POST /ai-tdc/agent/data-analysis` 直接返回 `chatClient.prompt().stream().content()`（[DataAnalysisController.java#L65-L68](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L65-L68)），纯文本增量流：不写会话/消息表（刷新即丢），也没有主链路那套心跳帧与 turn/step 事件协议，前端需按独立逻辑解析展示。
