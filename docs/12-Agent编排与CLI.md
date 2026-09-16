# Agent 编排与 CLI

> **板块定位**：用 LangGraph4j 把「数据分析 → 营销策略」串成可编排的多 Agent 工作流，并让同一个 Spring Boot 进程同时具备 Web 服务与命令行两种运行形态。
> **关键源码目录**：`com/aitdc/agent`、`com/aitdc/config/ai`、`com/aitdc/runtime/workflow`、`com/aitdc/controller/agent`、`com/aitdc/cli`
> **阅读难度**：★★☆

## 一、整体设计

本板块解决两个彼此独立、但都"游离在主聊天链路之外"的问题：

1. **多 Agent 编排**：主链路（`ChatRuntimeExecutor`）是"单轮对话 + 工具调用"的固定范式，无法表达"先分析、后出策略"这种有向流程。因此引入 LangGraph4j，用图（`StateGraph`）描述节点与流转，并把图的执行结果重新塞回主链路的事件流。
2. **CLI 双模式**：运维/调参场景需要能在不发 HTTP 请求的情况下直接跑通聊天、查数据、跑工作流、跑评测。最简单可靠的做法是复用同一个 Spring 容器，只是在启动时切换到"无 Web"形态。

两者的组织关系：

| 组件 | 职责 | 入口 |
|------|------|------|
| `AgentWorkflowConfig` | 定义并编译两张图（sequential / supervisor） | `@Bean` |
| `MarketingStrategyAgent(Impl)` | 图中的一个"策略生成"节点所依赖的能力 | 接口注入 |
| `WorkflowState` | 图内流转的状态容器 | `AgentState` 子类 |
| `WorkflowRuntimeExecutor` | 把图接入主链路事件流 | `ChatApplicationService` 调用 |
| `AgentWorkflowController` | 裸执行版 HTTP 接口（不接事件流） | `POST /ai-tdc/agent/workflow/run` |
| `AiTdcCommand` + 子命令 | CLI 双模式入口 | `Application.main` |

关键依赖版本（[pom.xml](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/pom.xml#L24-L128)）：Spring Boot 4.0.7、Java 25、LangGraph4j 1.8.20（`langgraph4j-core` + `langgraph4j-spring-ai`）、picocli 4.7.6（**仅 core**）。

## 二、核心流程

### 2.1 顺序工作流（sequential，默认）

```
START → data_analysis → marketing_strategy → END
```

节点内联在 Config 中，全部是同步 `ChatClient.call()`：

- `data_analysis`：读 `WorkflowState.query()` → 调 `dataAnalysisChatClient` → 写回 `analysis_result`
- `marketing_strategy`：读 `analysisResult()` → 调 `MarketingStrategyAgent.generateStrategy` → 写回 `strategy_result`

### 2.2 监督者工作流（supervisor）

```
START → supervisor ──(条件路由)──> data_analysis ──> supervisor
                          ├──────> marketing_strategy ─> supervisor
                          └──────> END
```

`supervisor` 节点本身是**空动作**（`AsyncNodeAction.node_async(state -> Map.of())`），它只作为"分叉锚点"存在；真正的决策逻辑放在 `addConditionalEdges` 的 `AsyncEdgeAction` 里：

- `analysisResult` 为空 → 去 `data_analysis`
- `strategyResult` 为空 → 去 `marketing_strategy`
- 都非空 → `end`

这种写法把**路由判断与节点实现解耦**：节点只关心"我产出什么"，"下一步去哪"由边决定，后续新增节点不需要改动已有节点。

### 2.3 接入主链路（WorkflowRuntimeExecutor）

`WorkflowRuntimeExecutor.execute(...)` 的执行顺序（[WorkflowRuntimeExecutor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/workflow/WorkflowRuntimeExecutor.java#L63-L111)）：

1. 从 `preset.workflowType()` 取图名（null 兜底 `"sequential"`），选 `sequentialWorkflow` / `supervisorWorkflow`
2. 写 `step_started` 事件（与单 turn 聊天口径对齐）
3. `graph.invoke(inputs)`（**同步阻塞**），异常被 `catch` 住只记 `warn`，转成 `errorMessage`
4. `buildSseText(...)` 把两段结果拼成 Markdown 文本块
5. 返回 `WorkflowExecutionResult` 记录（含 metrics、空工具调用列表）

调用方 `ChatApplicationService.runWorkflowPreset(...)`（[ChatApplicationService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L514-L552)）负责：落用户消息 → 执行工作流 → 落 assistant 消息（`source="workflow"`）→ 写 `assistant_message` / `turn_finished` 事件 → 把整段文本一次性 `sink.tryEmitNext` 后补 `[DONE]`。

> 与单 turn 聊天的差异：不挂聊天工具、不走 RAG、不做历史压缩；因为是同步图，输出不是逐 token 流而是**一次性整段推送**。

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|------------------|------|
| `MarketingStrategyAgent.generateStrategy` | [MarketingStrategyAgent.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/agent/MarketingStrategyAgent.java#L10-L18) | 策略生成能力接口（为多 Agent 编排预留） |
| `MarketingStrategyAgentImpl.generateStrategy` | [MarketingStrategyAgentImpl.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/agent/MarketingStrategyAgentImpl.java#L33-L41) | 用固定系统提示词 + `chatClient.prompt()` 同步生成策略 |
| `WorkflowState.query/analysisResult/strategyResult` | [WorkflowState.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/agent/graph/WorkflowState.java#L28-L40) | 以字符串 key 读 Map，`value(key, "")` 默认值兜底防 NPE |
| `WorkflowState.factory` | [WorkflowState.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/agent/graph/WorkflowState.java#L45-L47) | `AgentStateFactory<WorkflowState>`，供 `StateGraph` 构造 |
| `AgentWorkflowConfig.sequentialWorkflow` | [AgentWorkflowConfig.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/AgentWorkflowConfig.java#L36-L58) | 编译顺序图（两节点三边） |
| `AgentWorkflowConfig.supervisorWorkflow` | [AgentWorkflowConfig.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/AgentWorkflowConfig.java#L70-L108) | 编译监督者图（空 supervisor + 条件边） |
| `WorkflowRuntimeExecutor.execute` | [WorkflowRuntimeExecutor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/workflow/WorkflowRuntimeExecutor.java#L63-L111) | 选图 → 写事件 → invoke → 拼文本 |
| `WorkflowRuntimeExecutor.buildSseText` | [WorkflowRuntimeExecutor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/workflow/WorkflowRuntimeExecutor.java#L127-L144) | 拼 `## 工作流执行结果` / `### 数据分析` / `### 营销策略` |
| `AgentWorkflowController.run` | [AgentWorkflowController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/AgentWorkflowController.java#L48-L66) | 同步裸执行，直接返回 Map |
| `DataAnalysisController.dataAnalysis` | [DataAnalysisController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L54-L69) | SSE 流式数据分析 + 防缓冲头 |
| `DataAnalysisAgentConfig.dataAnalysisChatClient` | [DataAnalysisAgentConfig.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/DataAnalysisAgentConfig.java#L44-L50) | 专用 ChatClient（系统提示词 + `TdcTools`） |
| `ChatRuntimePreset.workflowAnalysis` | [ChatRuntimePreset.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java#L76-L79) | 生成 `workflow-analysis` 预设（关工具/RAG/历史） |

### workflowType 的来源

`WorkflowRuntimeExecutor` 的 `workflowType` 不是 HTTP 参数，而是从**预设**里取的：`ChatRuntimePreset.workflowAnalysis(String)` 产出 `name="workflow-analysis"`、`enableStaticTools=false`、`enableDynamicTools=false`、`enableRag=false`、`enableHistory=false`、`ragTopK=0`、`workflowType=sequential|supervisor`。

主链路在 [ChatApplicationService.java#L126-L129](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L126-L129) 用 `preset.workflowType() != null` 作为唯一判据分流——只要前端 `POST` 聊天请求带 `preset=workflow-analysis`，就走工作流分支。

## 四、数据模型 / 用例格式

### 4.1 WorkflowState

继承 `org.bsc.langgraph4j.state.AgentState`，三个字段全部以**字符串 key 存 Map**，不做字段声明：

| 方法 | key | 默认值 | 说明 |
|------|-----|--------|------|
| `query()` | `query` | `""` | 用户输入 |
| `analysisResult()` | `analysis_result` | `""` | 数据分析输出 |
| `strategyResult()` | `strategy_result` | `""` | 营销策略输出 |

`value(key, "")` 的默认值兜底是核心设计：图执行过程中某个节点尚未产出时，读取不会 NPE，也就让「空值即未完成」成为条件路由的判据。

> **现状说明**：`com/aitdc/agent/node/` 与 `com/aitdc/agent/state/` 目前**只有 `package-info.java`**，没有实际类；节点未抽类，直接以 Lambda 内联在 `AgentWorkflowConfig` 中。[package-info.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/agent/node/package-info.java) 声明的"graph node implementations"尚未落地。

### 4.2 WorkflowExecutionResult（record）

定义在 `WorkflowRuntimeExecutor` 内部：`analysisResult` / `strategyResult` / `sseText` / `metrics` / `errorMessage` / `toolCallRecords`（当前恒为 `List.of()`，节点内的工具调用未记录）。

### 4.3 请求/响应

| 类型 | 字段 | 命名 |
|------|------|------|
| `WorkflowRequest` | `query`、`workflowType` | **camelCase**（见下节技术债） |
| `DataAnalysisRequest` | `query`、`analysisType` | `analysisType` 显式 `@JsonProperty("analysis_type")` |
| `AgentInfo` | `name`、`displayName`、`description`、`endpoint` | `displayName` 显式 `@JsonProperty("display_name")` |

## 五、接口清单 / 命令清单

### 5.1 HTTP 接口

| 方法 | 路径 | 行为 | 是否接事件流 |
|------|------|------|--------------|
| POST | `/ai-tdc/agent/workflow/run` | 按 `workflowType` 选图同步执行，返回 `{query, analysis_result, strategy_result}` | ❌ 未接（裸执行） |
| POST | `/ai-tdc/agent/data-analysis` | SSE 流式数据分析，`produces=text/event-stream` | ❌ |
| GET | `/ai-tdc/agent/agents` | 返回可用 Agent 列表 | — |

`data-analysis` 在写 SSE 前显式设置两个防缓冲头（[DataAnalysisController.java#L57-L61](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L57-L61)）：

- `Cache-Control: no-cache, no-store, max-age=0, must-revalidate, no-transform`
- `X-Accel-Buffering: no`

`GET /agents` 目前是**硬编码单元素列表**（[DataAnalysisController.java#L76-L84](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/agent/DataAnalysisController.java#L76-L84)），未做注册表发现。

### 5.2 CLI 命令

顶层 `AiTdcCommand`（picocli `@Command(name="ai-tdc")`）声明四个子命令：

| 命令 | 关键参数 | 衔接逻辑 |
|------|---------|---------|
| `chat` | `-m/--message`（缺省进 REPL） | 注入 `ChatClient` 默认 Bean；REPL 逐行读 stdin，`exit/quit/q` 退出 |
| `query` | `<toolName> [args...]` | 反射在 `TdcTools` 里找"返回 String 且全 String 形参"的同名方法，缺参用 `null` 占位 |
| `agent run` | `<query>`、`-t/--type`（默认 `sequential`） | 注入两张 `CompiledGraph`，与 `AgentRunSubCommand` 内联执行 |
| `eval` | 见文档 14 | 三级降级：`--rag` → `--file` → `--suite` → 默认集 |

`QueryCommand` 的反射筛选条件与占位逻辑见 [QueryCommand.java#L54-L85](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/QueryCommand.java#L54-L85)；异常会解包 `InvocationTargetException` 取真实 cause 再记日志（[#L66-L71](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/QueryCommand.java#L66-L71)）。

### 5.3 调用示例

走主链路的事件流版（推荐，会落会话历史 + 事件轨迹）：

```bash
# 注意 preset 走 workflow-analysis，请求体按 camelCase 绑定
curl -N -X POST 'http://localhost:8080/ai-tdc/chat/send' \
  -H 'Content-Type: application/json' \
  -H 'Authorization: Bearer <token>' \
  -d '{"conversationId":"s1","message":"分析本周热歌榜趋势","preset":"workflow-analysis"}'
```

裸执行版（无事件流、无历史，仅看两张图跑出来的文本）：

```bash
curl -X POST 'http://localhost:8080/ai-tdc/agent/workflow/run' \
  -H 'Content-Type: application/json' \
  -d '{"query":"分析抖音音乐传播数据","workflowType":"supervisor"}'
```

CLI 版：

```bash
java -jar ai-tdc-backend-0.0.1-SNAPSHOT.jar chat -m "你好"      # 单次对话
java -jar ai-tdc-backend-0.0.1-SNAPSHOT.jar query queryChartData hot 2026-07-01
java -jar ai-tdc-backend-0.0.1-SNAPSHOT.jar agent run "分析热歌榜" -t supervisor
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

- 判据是 `CLI_COMMANDS = {"chat","query","agent","eval","-h","--help","-V","--version"}`，**不是 Spring profile**。这样 `java -jar app.jar` 默认还是 Web 服务，不会误切。
- CLI 模式经 `WebApplicationType.NONE` 关闭 Web 容器，`@Value`/Bean 依然可用，命令能直接注入 `ChatClient`。
- `headless(false)` 是为保留 AWT 能力（picocli 帮助/交互场景）。
- `System.exit(exitCode)` 保证容器不因非 Web 线程存活而挂住。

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

[pom.xml#L116-L121](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/pom.xml#L116-L121) 的注释给出了答案：`picocli-spring-boot-starter` 会**锁死 Spring Boot 2.7**，与本项目的 Boot 4.0.7 不兼容。于是只引 `picocli` core，自己实现容器桥接：

- `CliConfig` 用 `new CommandLine(mainCommand, new SpringBeanFactory(applicationContext))` 构造 `CommandLine` Bean（[CliConfig.java#L27-L29](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/CliConfig.java#L27-L29)）
- `SpringBeanFactory implements CommandLine.IFactory`：`context.getBean(cls)` 优先，`BeansException` 时回退 `cls.getDeclaredConstructor().newInstance()`（[SpringBeanFactory.java#L24-L36](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/support/SpringBeanFactory.java#L24-L36)）

回退分支是必需的：picocli 内置帮助组件（`HelpCommand` 等）不在 Spring 容器里，纯反射构造即可。

### ★ 4. "路由与节点解耦"的条件边写法

`supervisor` 空节点 + `AsyncEdgeAction.edge_async(...)` 返回**字符串路由键**，再通过 `addConditionalEdges(..., Map.of("data_analysis","data_analysis", ..., "end", StateGraph.END))` 映射到实际节点。路由键与节点名是两个独立命名空间，便于将来把 end 换成 `human_review` 之类的真实节点而不动节点实现。

## 七、已知问题 / 技术债 / 注意事项

1. **DTO 的 snake_case 策略不一致（技术债）**
   - 项目通过 Nacos 把 Jackson 全局配成 snake_case 响应，但**请求体绑定实测忽略了 `@JsonNaming(SnakeCaseStrategy)`**，因此 `WorkflowRequest` 按 camelCase 绑定，前端 POST 必须传 `workflowType`（[WorkflowRequest.java#L9-L11](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/dto/WorkflowRequest.java#L9-L11) 有明确说明）。
   - 而 `DataAnalysisRequest.analysisType` 与 `AgentInfo.displayName` 又各自用 `@JsonProperty` 手动转下划线。
   - 同一板块内"三种命名策略并存"，属于需要在收敛时统一清理的债。
2. **`agent/node`、`agent/state` 是空包**：仅有 `package-info.java`，节点未抽类。当前是"配置即图"的极简实现，图规模一大，Config 会变成"上帝类"。
3. **`POST /ai-tdc/agent/workflow/run` 未接事件流**：直接 `graph.invoke` 后拼 Map 返回，异常会向上抛给全局异常处理器，与主链路的 `turn_started/step_started/...` 事件口径不一致。主链路版本走 `WorkflowRuntimeExecutor`。
4. **`GET /ai-tdc/agent/agents` 硬编码**：返回单元素列表，新增 Agent 不会自动出现。
5. **工具调用不可见**：`WorkflowExecutionResult.toolCallRecords` 恒为空——节点内 `ChatClient` 即使触发了工具，也不会进入主链路工具追踪，前端无法展示工作流内部的工具调用轨迹。
6. **同步阻塞语义**：`CompiledGraph.invoke` 与节点内 `ChatClient.call()` 都是同步的，整段文本一次性推送，前端拿不到逐 token 流。若要流式，需要改造为节点内 `.stream()` 并用 `Sinks` 透传。