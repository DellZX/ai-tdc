# AI 对话运行时与 SSE 流式

> **板块定位**：从 HTTP 入口到 LLM token 落地的完整运行链路——SSE 推送、五阶段编排、消息/工具装配、模型降级、工具治理与事件回放。
> **关键源码目录**：`com/aitdc/controller/chat`、`com/aitdc/service/chat`、`com/aitdc/runtime/chat`
> **阅读难度**：★★☆

---

## 一、整体设计

一次对话被拆成「入口层 → 编排层 → 运行时层 → 治理层」四段，每层只做一件事：

| 层 | 代表类 | 职责 |
|----|--------|------|
| 入口（Controller） | [ChatController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L38-L210) | 参数校验 + SSE 响应头 + 透传 Service |
| 编排（Application Service） | [ChatApplicationService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L96-L164) | 认证解析、预设选择、历史压缩、订阅流、落库与事件 |
| 运行时（Runtime） | [ChatRuntimeExecutor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L66-L87) | 消息装配、工具装配、阻塞执行入口 |
| 治理（Governance） | [ToolCallbackEventWrapper.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L93-L149) / [ToolConcurrencyLimiter.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L59-L104) | 超时、限流、截断、认证上下文注入、SSE 工具事件 |

三条设计主线：

1. **认证随数据流走，不依赖 ThreadLocal**：Reactor 异步线程池不会继承 HTTP 请求线程的 `ThreadLocal`，因此 `userId / userEmail / token / Authentication` 在编排层一次性解析后，随 [ChatExecutionRequest.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatExecutionRequest.java#L28-L40) 流入异步链路，最后由工具包装器在**执行线程内**重新注入 `AuthContextHolder`。
2. **Sinks 作为单一出口**：所有输出（正文 chunk、工具事件、错误、`[DONE]`）都 `tryEmitNext` 到同一个 `Sinks.Many<String>`，前端只需解析一条流。
3. **失败一律降级而非中断**：主模型失败降级备用模型；摘要失败回退原文；工具失败返回结构化错误 JSON 给模型自愈。

---

## 二、核心流程

### 2.1 请求生命周期（五阶段）

`ChatApplicationService.send()` 共 6 个阶段（源码注释写"阶段0~阶段5"）：

```
阶段0  权限门卫     thinking=true 且无 ai-tdc:deep-thinking → 直接返回 error: + [DONE]，不进链路
阶段1  认证上下文   resolveSessionId / turnId=UUID / getCurrentUser / extractToken / resolveUserEmail
                   + 落 turn_started、request_header 事件
阶段2  选预设       resolvePreset → workflowType 非空则走 runWorkflowPreset 分支返回
阶段3  历史与消息   loadHistoryAndCompact（压缩）→ prepareUserMessage（RAG/可视化注入）
                   → saveUserMessage（落库）→ 落 message_user、rag_retrieval 事件
阶段4  组装请求     buildExecutionRequest → chatRuntimeExecutor.prepare() → 落 step_started 事件
阶段5  订阅流       subscribeStream（attemptStream 首次发起）→ prependConversationWarning 拼提醒
```

对应位置：[send() L96-L164](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L96-L164)。

### 2.2 流式订阅与降级时序

```
subscribeStream()                           ← L294
  └─ attemptStream(attemptNo=0, useFallback=false)
       ├─ promptSpec = client.prompt().messages(prepared.messages())
       ├─ applyModelOptions(promptSpec, model, thinking)   ← 注入 model 与 thinking.extraBody
       ├─ promptSpec.tools(wrappedTools)                   ← 仅在非空时挂载
       └─ promptSpec.stream().chatResponse()
            ├─ doOnNext      → responseBuilder.append(chunk); sink.tryEmitNext(chunk)
            ├─ doOnComplete  → handleCompletion()  → 落 assistant_message → [DONE]
            ├─ doOnError     → attemptNo==0 ? 降级 attemptStream(1, true, FALLBACK_CHAT)
            │                                : handleError() → error: + [DONE]
            ─ subscribe()   → upstreamRef.set(disposable)
  └─ sink.asFlux().doOnCancel(...)          ← 客户端断开
```

降级提示会作为正文片段插入：`"\n\n> ⚠️ 主模型调用失败，已自动切换备用模型重新回答…\n\n"`（[L378-L380](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L372-L388)），用户无感知地看到"换了模型"的说明。

`FALLBACK_CHAT = "qwen3.8-flash"`（[L58](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L55-L59)）——注意降级跨越了厂商（主链路默认 DeepSeek，兜底走通义千问）。

### 2.3 客户端断开

`sink.asFlux().doOnCancel()` 做两件事（[L310-L318](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L310-L318)）：

1. `upstream.dispose()` —— 主动取消上游 ChatClient 订阅，**避免后端继续为无人接收的流烧 token**；
2. `handleClientDisconnect()` —— 把该 turn 的事件流收口为 `cancelled / client_disconnected`，防止事件表里 turn 永远停在 `started`。

---

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|------------------|------|
| `ChatController.send` | [ChatController.java:75-84](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L75-L84) | 设置 `no-transform` / `X-Accel-Buffering: no` 后返回 `Flux<String>` |
| `ChatController.models` | [ChatController.java:58-61](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L58-L61) | 代理 `ModelCatalogService.listModels()` |
| `ChatController.history` | [ChatController.java:86-93](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L86-L93) | 会话消息列表，`limit` 默认 50、上限 200 |
| `ChatController.trace` | [ChatController.java:133-140](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L133-L140) | 会话事件轨迹（调试面板） |
| `ChatController.replay` | [ChatController.java:158-165](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L158-L165) | 轮次重放，`null` 时返回 404 |
| `ChatApplicationService.send` | [ChatApplicationService.java:96-164](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L96-L164) | 五阶段编排主入口 |
| `ChatApplicationService.subscribeStream` | [ChatApplicationService.java:294-319](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L294-L319) | 绑定完成/错误/取消回调，返回 `sink.asFlux()` |
| `ChatApplicationService.attemptStream` | [ChatApplicationService.java:329-391](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L329-L391) | 单次流式尝试 + 首次失败降级 |
| `ChatApplicationService.handleCompletion` | [ChatApplicationService.java:622-673](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L622-L673) | 收集工具记录、构建 metrics、落库、`[DONE]` |
| `ChatApplicationService.handleError` | [ChatApplicationService.java:675-706](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L675-L706) | 先发 `error:{json}` 再 `[DONE]`，最后 `complete` |
| `ChatApplicationService.handleClientDisconnect` | [ChatApplicationService.java:741-755](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L741-L755) | 断开时把 turn 收口为 `cancelled` |
| `ChatApplicationService.resolvePreset` | [ChatApplicationService.java:789-801](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L789-L801) | 显式 preset > thinking > kbIds > standard |
| `ChatApplicationService.appendConclusionFallback` | [ChatApplicationService.java:715-736](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L715-L736) | 有工具调用但正文缺结论时补一段说明 |
| `ChatRuntimeExecutor.prepare` | [ChatRuntimeExecutor.java:66-72](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L66-L72) | 装配消息 + 工具，产出 `PreparedChatRuntime` |
| `ChatRuntimeExecutor.execute` | [ChatRuntimeExecutor.java:74-87](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L74-L87) | 阻塞版（`promptSpec.call()`），评测/回放复用 |
| `ChatRuntimeExecutor.buildMessages` | [ChatRuntimeExecutor.java:135-171](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L135-L171) | 消息顺序装配（system → 摘要 → 历史 → 技能 → 本轮） |
| `ChatRuntimeExecutor.buildWrappedTools` | [ChatRuntimeExecutor.java:202-223](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L202-L223) | 用 `ToolCallbackEventWrapper` 逐个包装 |
| `ChatToolRegistry.resolveTools` | [ChatToolRegistry.java:149-184](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L149-L184) | Hybrid 分层挂载 |
| `ToolCallbackEventWrapper.call` | [ToolCallbackEventWrapper.java:93-149](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L93-L149) | 限流 → 超时执行 → 截断 → 事件/记录 |
| `ToolCallbackEventWrapper.invokeWithTimeout` | [ToolCallbackEventWrapper.java:162-173](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L162-L173) | `supplyAsync` + `get(timeout)`，认证上下文在执行线程内注入 |
| `ToolConcurrencyLimiter.tryAcquire` | [ToolConcurrencyLimiter.java:59-90](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L59-L90) | 两层信号量：global → per-tool |
| `ModelCatalogService.listModels` | [ModelCatalogService.java:148-169](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L148-L169) | 10 分钟缓存 + 失败回退内置列表 |
| `SessionEventService.logEvent` | [SessionEventService.java:261-282](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L261-L282) | 统一事件写入（失败仅 warn，不影响主链路） |
| `TurnReplayService.replay` | [TurnReplayService.java:61-91](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L61-L91) | 从事件表还原输入 → 阻塞重跑 → 输出对比 |
| `PageContextService.buildPromptSegment` | [PageContextService.java:65-83](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/PageContextService.java#L65-L83) | 页面路由 → 注入 system prompt 的说明段 |

---

## 四、关键数据载体 / 数据结构

### 4.1 `ChatExecutionRequest`（一次执行的运行时上下文）

[ChatExecutionRequest.java:28-40](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatExecutionRequest.java#L28-L40) 是 record，12 个字段：`sessionId / turnId / message / history / historySummary / userId / userEmail / token / authentication / preset / skill / pageRoute`。

**为什么要把认证信息一次性塞进来**：链路后半段跑在 Reactor 异步线程，请求线程的 `ThreadLocal`（`AuthContextHolder`、`SecurityContextHolder`）都不会自动传播。若在工具调用时再去"取当前登录用户"，拿到的是 `null`——历史上曾出现"工具调用不带认证头访问 center-data 返回 401"。所以策略是 **主线程一次性解析、随请求对象携带、执行线程内回填**：

```java
// ChatApplicationService.java:238-257 —— 组装阶段一次性把认证信息写入
return new ChatExecutionRequest(
    sessionId, turnId, preparedMsg.content(),
    compaction.recentHistory(), compaction.summary(),
    userId, userEmail, token,
    SecurityContextHolder.getContext().getAuthentication(),  // 动态工具权限判定用
    preset, resolveSkillMention(request), request.pageRoute());
```

`authentication` 用于动态工具权限判定（`DynamicToolService.getToolCallbacksForUser`），`token / userEmail` 用于工具实际调用下游接口时的认证头。

### 4.2 `PreparedChatRuntime` / `PreparedUserMessage` / `ChatBlockingExecutionResult`

| 载体 | 位置 | 说明 |
|------|------|------|
| `PreparedChatRuntime` | [PreparedChatRuntime.java:10-13](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/PreparedChatRuntime.java#L10-L13) | `preset + List<Message> + List<ToolCallbackEventWrapper>` |
| `PreparedUserMessage` | [PreparedUserMessage.java:8-10](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/PreparedUserMessage.java#L8-L10) | 拼好 RAG 上下文的 `content` + 检索轨迹 |
| `ChatBlockingExecutionResult` | [ChatBlockingExecutionResult.java:10-13](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatBlockingExecutionResult.java#L10-L13) | 阻塞版返回：`content + toolCalls + metrics` |
| `ChatExecutionMetrics` | [ChatExecutionMetrics.java:10-42](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatExecutionMetrics.java#L10-L42) | preset/耗时/工具数/model/thinking/finish_reason/三类 token |

### 4.3 消息装配顺序（及其原因）

[buildMessages L135-L171](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L135-L171) 固定顺序：

| 序 | 消息 | 原因 |
|----|------|------|
| 1 | `SystemMessage(buildSystemPrompt(...))` | 角色与规则必须最先建立 |
| 2 | `SystemMessage("以下是历史对话摘要：…")` | 摘要**在原始 system prompt 之后、历史原文之前**：先给模型"关键事实"，再给最近几轮原文，避免长会话 token 爆炸 |
| 3 | 历史原文（user/assistant 交替） | 按 `role` 还原为 `UserMessage/AssistantMessage`，跳过 `content` 为空的记录 |
| 4 | `SystemMessage(skillContext)` | `@技能` 说明放在**历史之后、本轮之前**：离本轮越近，对"这次要按技能执行"的约束越强 |
| 5 | `UserMessage(userMessage)` | 本轮提问永远最后 |

只有 `preset.enableHistory() == true` 才会装配第 2、3 段——`eval-replay` 靠这一点保证"同输入同输出"。

`buildSkillContext` 命中已安装技能时还会触发 `skillService.recordSkillUse()`（[L186](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L176-L200)），把使用量回流给技能市场排序。

### 4.4 `ChatRuntimePreset` 的 6 个工厂

[ChatRuntimePreset.java:35-96](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java#L35-L96)，字段：`name / enableStaticTools / enableDynamicTools / enableRag / enableHistory / ragTopK / workflowType / enableResearchTools`。

| 工厂 | name | 静态工具 | 动态工具 | RAG | 历史 | topK | workflowType | 研究工具 |
|------|------|---------|---------|-----|------|------|--------------|----------|
| `standard()` | chat-standard | ✅ | ✅ | ✅ | ✅ | 4 | null | ❌ |
| `restricted()` | chat-restricted | ❌ | ✅ | ✅ | ✅ | 4 | null | ❌ |
| `deepResearch()` | deep-research | ✅ | ✅ | ✅ | ✅ | 4 | null | ✅ |
| `ragDebug()` | rag-debug | ✅ | ✅ | ✅ | ✅ | **6** | null |  |
| `evalReplay()` | eval-replay | ❌ | ❌ | ❌ | ❌ | 0 | null | ❌ |
| `workflowAnalysis(type)` | workflow-analysis |  | ❌ |  | ❌ | 0 | sequential/supervisor | ❌ |

`of(name)` 按名字解析，未知/null 一律回落到 `standard()`（[L84-L96](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java#L84-L96)）。`workflowType != null` 的预设不进单 turn 链路，改由 `WorkflowRuntimeExecutor` 跑多 Agent 图。

---

## 五、接口清单与 SSE 事件协议

### 5.1 `ChatController` 全部 11 个接口

类级路径 `/ai-tdc/chat`，类上有 `@Validated`（[L35-L38](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L35-L38)）。

| # | 方法 | 路径 | 入参 | 返回 | 行号 |
|---|------|------|------|------|------|
| 1 | GET | `/models` | — | `List<ChatModelVo>` | [L58-61](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L58-L61) |
| 2 | POST | `/send` | `@Valid ChatRequest` + `Authorization` 头 | `Flux<String>`（`text/event-stream`） | [L75-84](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L75-L84) |
| 3 | GET | `/history` | `session_id`(≤100)、`limit`(默认50/≤200) | `List<ChatHistoryVo>` | [L86-93](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L86-L93) |
| 4 | GET | `/sessions` | `page_num`(默认1)、`page_size`(默认20/≤100)、`keyword`(≤100) | `SessionPageVo` | [L95-101](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L95-L101) |
| 5 | GET | `/sessions/locate` | `session_id`(≤100)、`page_size`(默认20/≤100) | `SessionLocateVo` | [L109-114](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L109-L114) |
| 6 | DELETE | `/sessions/{sessionId}` | `@PathVariable`(≤100) | `void` | [L116-120](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L116-L120) |
| 7 | GET | `/trace/{sessionId}` | `@PathVariable`(≤100)、`limit`(默认200/≤200) | `List<SessionTraceVo>` | [L133-140](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L133-L140) |
| 8 | POST | `/replay` | `@Valid TurnReplayRequest` | `ResponseEntity<TurnReplayResultVo>`（不存在→404） | [L158-165](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L158-L165) |
| 9 | POST | `/fork` | `@Valid SessionForkRequest` | `SessionForkResultVo` | [L182-185](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L182-L185) |
| 10 | GET | `/context/usage` | `session_id`(≤100)、`model`(可选) | `ContextUsageVo` | [L193-198](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L193-L198) |
| 11 | POST | `/context/compact` | `session_id`(≤100)、`model`(可选) | `CompactionResultVo` | [L205-210](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L205-L210) |

`ChatRequest` 的校验（[ChatRequest.java:27-46](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/dto/ChatRequest.java#L27-L46)）：`message` 非空且 ≤20000，`preset` 用白名单正则，`model` 限定 `[A-Za-z0-9._-]{1,64}`，`skill` 限定 `^$|^@?[A-Za-z0-9_-]{1,100}$`，`pageRoute` ≤200。

### 5.2 SSE 实现要点

**为什么用 `Flux<String>` 而不是 `SseEmitter`**

- `Flux` 天然支持背压与取消传播：`doOnCancel` 能拿到真实的客户端断开信号，从而 `dispose()` 上游（[L310-L318](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L310-L318)）；
- 与 Spring AI 的响应式 `stream()` 直接对接，无需手动线程与心跳；
- 代价是需要自己用 `Sinks.Many` 做多源汇聚（正文 chunk 来自 ChatClient，工具事件来自工具回调线程，两者都往同一个 sink 写）。

**两个响应头的作用**（[L80-L82](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L63-L84)）：

| 头 | 值 | 作用 |
|----|----|------|
| `Cache-Control` | `no-cache, no-store, max-age=0, must-revalidate, no-transform` | `no-transform` 是 HTTP 标准指令"禁止中间层改写响应体"。**Vite dev-server 的压缩中间件见到该标记会跳过本响应**，否则整条 SSE 会被 gzip 层缓冲到流结束才一次性下发，前端失去打字机效果——即"假流式" |
| `X-Accel-Buffering` | `no` | 生产环境 nginx 反代默认缓冲代理响应，该头通知 nginx 对本响应禁用缓冲，保证每个 chunk 立即透传 |

两者缺一不可：前者治前端开发服务器，后者治生产 nginx。

### 5.3 SSE 事件协议

后端所有输出都通过 `Sinks.Many<String>.tryEmitNext` 下发，前端按**前缀**分流：

| 事件 | 格式 | 后端产出位置 | 含义 |
|------|------|-------------|------|
| `text` | 裸文本 chunk | [`doOnNext` → `sink.tryEmitNext(chunk)` L364-L366](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L355-L367) | 正文增量，直接追加渲染 |
| `tool_call:` | `tool_call:{"tool_name":…,"status":…,"args":…\|"result":…}` | [`emitEvent` L278-L294](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L278-L294) | 工具事件**三态**：`running`（开始时，带 `args`）/ `success`（带 `result` 摘要）/ `error`（带 `result`=错误信息） |
| `error:` | `error:{"error_code":…,"error_message":…}` | [`buildErrorEvent` L757-L768](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L757-L768)，发射点 [L104-106](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L101-L107)（权限拒绝）、[L703](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L699-L705)（流错误）、[L547](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L543-L549)（工作流错误） | 三类 `error_code`：`permission_denied` / `stream_error` / `workflow_error` |
| `conversation_too_long:` | `conversation_too_long:{turnCount}` | [`prependConversationWarning` L172-L182](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L172-L182) | 会话轮数 ≥50 的软提醒，前端展示提醒条 + "新对话"按钮，不打断正文 |
| `[DONE]` | 字面量 | [L106](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L101-L107) / [L541](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L538-L542) / [L671](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L669-L673) / [L704](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L699-L705) | 流结束标记，**共 4 个发射点**（权限拒绝、工作流、正常完成、错误） |

一个容易踩的点：[handleError L699-L705](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L699-L705) 的注释明确说明了**为什么不用 `tryEmitError`**——直接 `tryEmitError` 前端只能看到 SSE 连接断开，拿不到错误信息；改为"先发 `error:{json}` 文本事件，再 complete"。

---

## 六、值得学习的技术点（★）

### ★1 认证上下文"随数据流携带 + 执行线程内回填"

`ToolCallbackEventWrapper` 是 `new` 出来的（每次请求一个），它把 `bearerToken / userEmail / userId / sessionId / turnId` 作为字段持有，在 `invokeWithTimeout` 的 `CompletableFuture.supplyAsync` **lambda 内部**才写入 `ThreadLocal`（[L162-L173](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L162-L173)）：

```java
CompletableFuture<String> future = CompletableFuture.supplyAsync(() -> {
    populateAuthContext();          // 必须在执行线程内，否则 ForkJoinPool 线程看不到
    try {
        return delegate.call(toolInput);
    } finally {
        AuthContextHolder.clear();  // ForkJoinPool 线程会被复用，必须清理
        ChatContextHolder.clear();
    }
});
return future.get(toolProperties.getCallTimeoutMs(), TimeUnit.MILLISECONDS);
```

注释里直接写了血泪教训：**"在 wrapper 线程上 populate 不会被 ForkJoinPool 的执行线程看到（曾导致工具调用不带任何认证头访问 center-data 而 401）"**。这条规则对所有"ThreadLocal + 异步线程池"组合都通用。

### ★2 超时不做"中断"，只做"结果放弃"

`CompletableFuture.get(timeout)` 超时**不会取消后台任务**（[注释 L156](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L151-L161) 明确说明："超时不强制中断后台任务（工具调用可能已下发到下游），但本次结果以 timeout 错误返回"）。这是刻意的：HTTP 请求已经发出，强行中断本地线程并不能收回下游的副作用，不如让模型拿到 `timeout` 结构化错误自己决定重试或换策略。

### ★3 Hybrid 分层挂载：把"工具爆炸"从上下文里挪走

`ChatToolRegistry.resolveTools` 实际分了 5 层（[L149-L184](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L149-L184)）：

| 层 | 内容 | 是否下发真实 schema |
|----|------|-------------------|
| 静态层 | 21 个 `*Tools` bean（`collectStaticCallbacks` [L211-L222](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L211-L222)） | 仅白名单内 |
| 研究层 | `webSearch + dbQueryTools + tableExploreTools`（[L225-L231](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L225-L231)），仅 `enableResearchTools` | 仅白名单内 |
| 动态层 | `dynamicToolService.getToolCallbacksForUser(authentication)` | 否（进目录） |
| 直挂白名单 | `ai.tdc.tool.direct-mount-tools` 命中的静态工具 | ✅ 真实 schema |
| 元工具层 | `ToolSearchMetaTool(search_tools)` + `ToolCallMetaTool(call_tool)` | ✅ 固定 2 个 |

**双通道幂等**：直挂工具**同时保留在 `ToolCatalog` 目录中**（[L172](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L168-L179)），所以模型既可以原生调用，也可以走 `search_tools → call_tool` 按名调用，两条路径都通、都不会报"未找到工具"。

白名单来自 Nacos（`ai-tdc-test.yaml:99` / `ai-tdc-prod.yaml:102`，28 个高频工具，含 `getSongList`、`listMonitorTracks`、`webSearch`、`queryDb`、文档生成三件套）；代码默认值是空 List（[ToolExecutionProperties.java:66](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ToolExecutionProperties.java#L57-L66)），**本地无 Nacos 时退化为纯元工具模式**。

`ToolCatalog` 的检索是纯词法打分，不依赖向量服务：词元在 `name(×4) / path(×2) / description(×1)` 命中加权，整句完整命中工具名或路径额外 +10，单词元命中次数封顶 3 防刷分；中文切二元组（[ToolCatalog.java:118-180](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L117-L180)）。

### ★4 两层信号量限流 + "per-tool 失败必须回滚 global"

`ToolConcurrencyLimiter` 是**单例 Bean**——因为 `ToolCallbackEventWrapper` 每次请求 new，限流状态只有放共享组件里才能跨请求生效（[L26-L27 注释](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L24-L33)）。

`tryAcquire` 是两阶段获取（[L59-L90](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L59-L90)）：先拿 global，再拿 per-tool；**per-tool 拿不到时必须 `globalSemaphore.release()` 回滚**，否则 global 许可泄漏，多次限流后全局信号量被吃干，所有工具都调不动：

```java
if (perTool.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
    return true;
}
globalSemaphore.release();          // ← 关键：失败回滚已持有的 global 许可
log.warn("Tool rate limited (per-tool): tool={}, limit={}", ...);
return false;
```

`release()` 用 `get` 而不是 `computeIfAbsent`（[L98-L104](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L92-L104)），避免 release 路径凭空创建信号量。`call()` 的 `finally` 无条件释放（[L145-L148](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L145-L148)）——"无论成功失败都要释放并发许可，否则会造成许可泄漏"。

默认参数：per-tool=2、global=8、获取许可等待 5s（[ToolExecutionProperties.java:39/47/55](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ToolExecutionProperties.java#L32-L55)）。

### ★5 结构化错误 JSON 让模型"自愈"

工具失败时不再返回裸字符串，而是 `{"error_code","error_message","tool_name"}`（[buildErrorJson L212-L224](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L207-L224)），`error_code` 取值 `rate_limited / timeout / execution_error / interrupted`。模型能据此区分"业务失败"和"系统失败"，事件流也能分类统计；同时写一条 `tool_result` 事件（status=error）。

### ★6 结果截断带"自解释提示"

超过 `maxResultChars`（默认 8000）时截断并追加 `truncationNotice`（[L179-L188](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L175-L188)）："…已截断，如需完整数据请缩小查询范围或分页查询"。让模型知道"结果被裁剪了"，会主动调整查询策略，而不是以为数据就这么多。

### ★7 事件表惰性建表

`SessionEventService.ensureTableReady()`（[L284-L306](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L284-L306)）用 `AtomicBoolean` 缓存建表状态，首次写事件时 `information_schema` 查表 → 不存在则 `CREATE TABLE IF NOT EXISTS` → 建两个索引（`session_id,created_at` 与 `turn_id,created_at`）。好处是**零 DDL 脚本依赖**，坏处是"第一次写事件多两次查询"，且生产环境按规约不应由应用建表。

事件写入全程 `try/catch` 吞异常只 warn（[logEvent L261-L282](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L261-L282)），保证**观测不影响主链路**。

### ★8 事件表 11 种事件类型

| 事件类型 | 写入方法 | 行号 |
|---------|---------|------|
| `turn_started` | `logTurnStarted` | [L66-L71](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L66-L71) |
| `request_header` | `logRequestHeader`（只记 `user_email` 与 `has_bearer_token` 布尔，**不落 token 明文**） | [L73-L79](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L73-L79) |
| `message_user` | `logUserMessage` | [L81-L86](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L81-L86) |
| `rag_retrieval` | `logRagRetrieval`（命中/未命中/失败都写，chunk 只存元信息+200 字预览） | [L98-L120](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L88-L120) |
| `step_started` | `logStepStarted`（preset/history_size/tool_count） | [L122-L129](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L122-L129) |
| `tool_call` | `logToolCall` | [L131-L136](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L131-L136) |
| `tool_result` | `logToolResult` | [L138-L147](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L138-L147) |
| `assistant_message` | `logAssistantMessage`（含结构化 `tool_call_records`） | [L149-L161](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L149-L161) |
| `turn_finished` | `logTurnFinished`（status=success/error/cancelled） | [L192-L202](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L192-L202) |
| `history_compaction` | `logHistoryCompaction` | [L227-L236](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L227-L236) |
| `conversation_too_long` | `logConversationTooLong` | [L241-L245](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L239-L245) |

`assistant_message` 单条事件就带完整 `tool_call_records`（[buildToolCallRecords L175-L190](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L163-L190)，args 截 2000、result 截 500），**不依赖 `tool_call/tool_result` 回放即可还原调用轨迹**。

### ★9 轮次回放用 `replay-` 前缀隔离

`TurnReplayService.buildReplayRequest`（[L167-L183](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L164-L183)）把 sessionId/turnId 都换成 `"replay-" + UUID`，加上请求里 `history=List.of()`、`preset` 可被 `presetOverride` 覆盖，实现"**不写历史、不写事件、不污染原会话**"的重放。输入来自事件表三处：`message_user.message`（缺失回落 `turn_started.message`）、`step_started.preset`、`assistant_message.content`。

输出对比很轻量：`identical`（严格相等）+ `diffSummary`（长度差 + 前 60 字符是否一致，[buildDiffSummary L260-L275](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L257-L275)）。

### ★10 页面上下文注入：精确匹配 + 最长前缀匹配

`PageContextService.resolveRoute`（[L86-L102](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/PageContextService.java#L85-L110)）先 `selectByRoute` 精确查，未命中再遍历全表做**最长前缀匹配**，从而让 `/artist/plat_detail/:artistId` 这类带参详情页复用 `/artist/plat_detail/new` 的配置。产出段硬截断 500 字符（`MAX_SEGMENT_CHARS`）控 token。

### ★11 `ModelCatalogService`：单源拉取 + 三层筛选 + 10 分钟缓存

[ModelCatalogService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L148-L169)：

1. **拉取**：`GET {spring.ai.openai.base-url}/models`，自带 `Authorization: Bearer`，连 5s / 读 10s 短超时（[L269-L292](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L265-L297)）；
2. **三层筛选**：① 五家厂商前缀正则（DeepSeek/qwen/glm/kimi/MiniMax，`LinkedHashMap` 保序且 DeepSeek 在首位为默认）；② 黑名单剔除专用模型（embedding/vl/audio/coder/deep-research…）、日期快照（`-YYYY-MM-DD`、`-YYYYMMDD`、`-YYYY`）、参数量标注版（`-8b`、`-a95b`、`-2.4t`）、`preview`/`-latest`/内部测试；③ 版本排序每厂商取最高版本代最多 2 个，同版本内按 `-max > -pro > -plus > -turbo > -flash` 排序，不足额从次高版本补位（[pickLatest L209-L235](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L205-L246)）；
3. **缓存**：`volatile cachedModels + cachedAt` 10 分钟（`CACHE_TTL_MS`）；
4. **失败回退**：拉取为空或筛完为空 → 返回内置 `DEFAULT_MODELS`（10 个）**且不写缓存**，下次请求重试（[L154-L168](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L142-L169)）。

### ★12 为什么必须同时提供 sync/async 客户端

`FallbackChatClientConfig` 手工构建备用客户端（[L34-L70](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/FallbackChatClientConfig.java#L17-L70)），注释点明了关键约束：

> Spring AI 的 `OpenAiChatModel.Builder` 要求同时提供 sync/async 客户端，否则 `build()` 会走 `OpenAiSetup` 从 `spring.ai.openai.*` 属性重建客户端并校验凭据。

所以写法是"以 `OpenAIClientAsyncImpl` 为主，sync 客户端通过 `asyncClient.sync()` 派生"，共享同一份 `ClientOptions`（含超时 3600s、OkHttp HTTP 层）。备用客户端与自动装配的主客户端**完全隔离**（独立超时/重试），主客户端仍是 `ChatClientConfig` 里带默认 system prompt 的那个（[ChatClientConfig.java:18-28](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L15-L28)）——但注意，备用客户端没有默认 system，因为 `prepared.messages()` 里已经带了 `SystemMessage`。

### ★13 模型选择与"深度思考"解耦

`applyModelOptions`（[L459-L476](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L453-L476)）把模型名与 thinking 开关落到 `OpenAiChatOptions`：

- `model` 非空 → `builder.model(model)`；
- 仅当模型名以 `deepseek` 或 `qwen` 开头时，才注入 `extraBody: {"thinking":{"type":"enabled|disabled"}}`；其他厂商（glm/kimi/MiniMax）不注入，避免未知参数兼容性风险；
- 用 `promptSpec.options(builder)` 传 **builder 而非 `builder.build()`**（Spring AI 2.0 的泛型要求，注释 L474 有说明）。

即"深度思考"不是一个模型，而是请求参数，这一点和直觉相反——它同时会切换 preset 到 `deep-research`（挂研究工具），并注入 `thinking=enabled`。

---

## 七、已知问题 / 技术债 / 注意事项

1. **`/models` 的 Javadoc 与实现不一致**：`ChatController` 注释写的是"DeepSeek / MiniMax 各自的 `/models` 接口聚合"（[L52-L56](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L52-L61)），但 `ModelCatalogService` 是**百炼单源**（只拉 `bailianBaseUrl/models`），并且注释明确写"阿里云百炼单源"（[L24-L27](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L24-L42)）。多厂商模型是通过**百炼一个源**筛选出来的，不是分厂商调各自接口。
2. **`ChatRuntimePreset` 类注释说"五套预设"，实际列了 6 个工厂**（[L9-L22](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java#L3-L22)），且 `restricted()` 在生产链路中**没有任何调用点**（`resolvePreset` 只会产出 deep-research / rag-debug / chat-standard，或走前端显式传参）。
3. **`ChatClientConfig` 的 `defaultSystem` 实际不生效**：主链路每次都用 `client.prompt().messages(prepared.messages())` 显式带 SystemMessage，`defaultSystem` 的简短提示（[L21-L26](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L18-L28)）会被 `ChatSystemPromptService` 的 14 段大 prompt 覆盖/叠加，属于历史遗留。
4. **降级只重试一次且不分错误类型**：`attemptNo == 0` 时无条件降级（[L372-L388](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L372-L388)），限流、参数错误、余额不足都会触发一次备用模型重发；若备用也失败则直接 `error:` 收尾。注释里也承认曾出现 `402 insufficient balance` 这类账户问题被当成"主模型失败"。
5. **`appendConclusionFallback` 是启发式兜底**：用正则匹配句尾（`让我|我需|我先|…`）判定"思考态未收敛"（[L728-L735](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L715-L736)），属于对模型输出的"打补丁"，存在误判可能；根因仍在提示词层（已用"结论必须 `## 结论` 收尾"约束缓解）。
6. **`ToolCallbackEventWrapper.call()` 的 `records` 用同步 List**：`Collections.synchronizedList`（[L63-L64](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L63-L64)），注释说明是因为"并发限流生效后同一 wrapper 的 `call()` 可能在多线程并发进入"。但 `getToolCallRecords()` 直接返回内部引用（[L251-L253](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L251-L253)），调用方遍历时若仍有工具在写，会暴露同步 List 的遍历不一致问题。
7. **工具超时不中断后台任务**：超时后 `supplyAsync` 的任务仍在跑，会继续占用 per-tool/global 许可（`finally` 在任务真正结束才执行）与下游连接。极端情况下 `acquireTimeout` 之后的调用会把并发度打满，属于已知取舍。
8. **`TurnReplayService` 存在两个不同的 "replayTurnId"**：执行请求里的 `replayTurnId`（[L169](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L164-L183)）与返回 VO 里的 `replayTurnId`（[L217](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L198-L229)）是**两次独立生成的 UUID**，返回值与"实际执行用的 turnId"对不上（注释写"保留原行为"）。
9. **回放的 `eval-replay` 与真实 preset 语义差异**：`TurnReplayRequest.presetOverride` 的正则白名单**不含 `deep-research`**（[TurnReplayRequest.java:16](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/dto/TurnReplayRequest.java#L14-L17)），所以无法用 override 复现深度思考预设，只能沿用原 turn 记录的 preset。
10. **`/send` 用 `HttpServletResponse.setHeader` 设头**：在返回 `Flux` 的 WebMVC 场景下依赖"方法体先于响应提交执行"，若后续改为 WebFlux 或加了异步拦截器需重新评估（更稳的写法是 `ResponseEntity` + `headers`）。
11. **`resolveUserEmail` 依赖 Redis 反查**：`SecurityContext` 里拿不到邮箱时用 `ai-tdc:token-email:{token}` 反查（[L815-L828](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L803-L828)），该 key 由登录流程写入；Redis 异常只 warn 返回 null，工具调用可能因此缺少 `user_email` 标识。
12. **`trace` 接口的权限门卫是"查得到才放行"**：`getHistoryByUser(sessionId, userId, 1).isEmpty()` 即返回空列表（[L584-L592](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L581-L592)）。注意其底层 SQL 含 `user_id = ? OR user_id IS NULL` 口径（详见文档 05），匿名消息会让任何登录用户都能通过这层门卫。