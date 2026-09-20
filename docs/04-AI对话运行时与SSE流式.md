# AI 对话运行时与 SSE 流式

> **板块定位**：从 HTTP 入口到 LLM token 落地的完整运行链路——SSE 推送、五阶段编排、消息/工具装配、模型降级、工具治理与事件回放。
> **关键源码目录**：`com/aitdc/controller/chat`、`com/aitdc/service/chat`、`com/aitdc/runtime/chat`
> **阅读难度**：★★☆

---

## 一、整体设计

一次对话被拆成「入口层 → 编排层 → 运行时层 → 治理层」四段，每层只做一件事：

| 层 | 代表类 | 职责 |
|----|--------|------|
| 入口（Controller） | [ChatController.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L35-L232) | 参数校验 + SSE 响应头 + 透传 Service |
| 编排（Application Service） | [ChatApplicationService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L113-L178) | 认证解析、预设选择、历史压缩、订阅流、落库与事件、显式停止 |
| 运行时（Runtime） | [ChatRuntimeExecutor.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L69-L90) | 消息装配、工具装配、阻塞执行入口 |
| 治理（Governance） | [ToolCallbackEventWrapper.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L123-L220) / [ToolConcurrencyLimiter.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L80-L147) | 超时、分布式限流、调用数上限、截断、认证上下文注入、SSE 工具事件 |

三条设计主线：

1. **认证随数据流走，不依赖 ThreadLocal**：Reactor 异步线程池不会继承 HTTP 请求线程的 `ThreadLocal`，因此 `userId / userEmail / token / Authentication` 在编排层一次性解析后，随 [ChatExecutionRequest.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatExecutionRequest.java#L28-L40) 流入异步链路，最后由工具包装器在**执行线程内**重新注入 `AuthContextHolder`。
2. **Sinks 作为单一出口**：所有输出（正文 chunk、工具事件、子 agent 事件、错误、`[DONE]`、`[PING]` 心跳）都 `tryEmitNext` 到同一个 `Sinks.Many<String>`，前端只需解析一条流。
3. **失败一律降级而非中断**：主模型失败降级备用模型；摘要失败回退原文；工具失败返回结构化错误 JSON 给模型自愈。

一条重要的运行时约定：**生成与 SSE 连接解耦**。客户端断开（切菜单/刷新/负载切断）不再终止生成，后端继续跑到完成并落库；仅通过显式接口 `POST /ai-tdc/chat/stop` 终止（见 2.3）。静默期靠 15 秒 `[PING]` 心跳帧保活，避免网关按空闲超时掐断连接。

---

## 二、核心流程

### 2.1 请求生命周期（五阶段）

`ChatApplicationService.send()` 共 6 个阶段（源码注释写"阶段0~阶段5"）：

```
阶段0  权限门卫     thinking=true 且无 ai-tdc:deep-thinking → 直接返回 error: + [DONE]，不进链路
阶段1  认证上下文   resolveSessionId / turnId=UUID / getCurrentUser / extractToken / resolveUserEmail
                   + 落 turn_started、request_header 事件
阶段2  选预设       resolvePreset（显式 preset > thinking > kbIds > standard）
阶段3  历史与消息   loadHistoryAndCompact（压缩）→ prepareUserMessage（RAG/可视化注入）
                   → saveUserMessage（落库）→ 落 message_user、rag_retrieval 事件
阶段4  组装请求     buildExecutionRequest → chatRuntimeExecutor.prepare() → 落 step_started 事件
阶段5  订阅流       subscribeStream（attemptStream 首次发起）→ prependConversationWarning 拼提醒
```

对应位置：[send() L113-L178](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L113-L178)。

### 2.2 流式订阅与降级时序

```
subscribeStream()                           ← L308
  └─ attemptStream(attemptNo=0, useFallback=false)
       ├─ promptSpec = client.prompt().messages(prepared.messages())
       ├─ applyModelOptions(promptSpec, useFallback, model, thinking)
       │    ← 注入 model / thinking.extraBody / 请求级 timeout（2.0.1 必须显式设置，见 ★14）
       ├─ promptSpec.tools(wrappedTools)                   ← 仅在非空时挂载
       └─ promptSpec.stream().chatResponse()
            ├─ doOnNext      → responseBuilder.append(chunk); sink.tryEmitNext(chunk)
            ├─ doOnComplete  → handleCompletion()  → 落 assistant_message → [DONE]
            ├─ doOnError     → attemptNo==0 ? 降级 attemptStream(1, true, FALLBACK_CHAT)
            │                                : handleError() → error: + [DONE]
            ─ subscribe()   → upstreamRef.set(disposable)
            │                 + activeGenerations.put(sessionId, …)  ← 注册进行中的生成
  └─ sink.asFlux().mergeWith(heartbeat)     ← 15s [PING] 心跳 + 客户端断开仅记日志
```

降级提示会作为正文片段插入：`"\n\n> ⚠️ 主模型调用失败，已自动切换备用模型重新回答…\n\n"`（[L397-L400](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L391-L403)），用户无感知地看到"换了模型"的说明。

`FALLBACK_CHAT = "qwen3.8-flash"`（[L58](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L55-L58)）——注意降级跨越了厂商（主链路默认 DeepSeek，兜底走通义千问）。

### 2.3 客户端断开与显式停止（重要变更）

**客户端断开 ≠ 终止生成**。[subscribeStream L331-L337](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L331-L337) 的 `doOnCancel` **只记日志、不 dispose 上游**：

```java
.doOnCancel(() ->
    // 客户端断开(切菜单/刷新/负载切断)不再终止生成:生成与连接解耦,
    // 上游继续跑到完成并正常落库,前端可通过历史接口/断线自愈找回完整回复
    log.info("Client disconnected, generation continues in background: sessionId={}, turnId={}",
        sessionId, turnId))
.mergeWith(heartbeat);
```

这样设计的原因：用户切菜单/刷新页面时并不想丢掉这次回答，后台跑完后正常落库，前端回到会话即可从历史接口找回完整回复。代价是"没人看的流也在烧 token"，由显式停止接口兜底。

**显式停止是唯一的终止入口**。`ChatController` 的 [`POST /stop` L97-L105](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L97-L105) 按 `agent_id` 是否传入分流到两个方法：

| 方法 | 位置 | 行为 |
|------|------|------|
| `stopGeneration(sessionId)` | [L740-L774](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L740-L774) | 从 `activeGenerations`（[L63-L64](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L62-L64) 注册表）取出本轮生成的上游并 `dispose()`；**联动 `subagentControlService.stopAll()` 停掉该会话全部运行中的子 agent**；半成品正文追加"已手动停止生成"标记后兜底落库；事件表记 `turn_finished(cancelled, user_stopped)`；最后 `tryEmitComplete()` 收流 |
| `stopSubagent(sessionId, agentId)` | [L788-L810](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L788-L810) | 标记式停止：`SubagentControlService.stopAgent()` 登记终止标记，子 agent 在**下一个工具调用边界**自检命中后收尾；同时向当前 SSE 流发 `agent:` 终止事件，让前端卡片立即切到已终止态 |

两个方法都做**归属校验**（仅发起人本人可停止），`SubagentControlService`（[SubagentControlService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentControlService.java#L33-L78)）提供 `register/unregister/isStopped/stopAgent/stopAll/clearSession` 六个操作，终止标记在内存注册表中，会话删除时清理。

---

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|------------------|------|
| `ChatController.send` | [ChatController.java:75-84](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L75-L84) | 设置 `no-transform` / `X-Accel-Buffering: no` 后返回 `Flux<String>` |
| `ChatController.stop` | [ChatController.java:97-105](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L97-L105) | 显式停止：`agent_id` 非空停单个子 agent，否则停整轮 |
| `ChatController.models` | [ChatController.java:58-61](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L58-L61) | 代理 `ModelCatalogService.listModels()` |
| `ChatController.history` | [ChatController.java:107-114](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L107-L114) | 会话消息列表，`limit` 默认 50、上限 200 |
| `ChatController.trace` | [ChatController.java:154-161](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L154-L161) | 会话事件轨迹（调试面板） |
| `ChatController.replay` | [ChatController.java:179-186](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L179-L186) | 轮次重放，`null` 时返回 404 |
| `ChatApplicationService.send` | [ChatApplicationService.java:113-178](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L113-L178) | 五阶段编排主入口 |
| `ChatApplicationService.subscribeStream` | [ChatApplicationService.java:308-338](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L308-L338) | 绑定完成/错误/取消回调，拼 15s 心跳，返回 `sink.asFlux()` |
| `ChatApplicationService.attemptStream` | [ChatApplicationService.java:348-413](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L348-L413) | 单次流式尝试 + 首次失败降级 + 注册 `activeGenerations` |
| `ChatApplicationService.handleCompletion` | [ChatApplicationService.java:599-651](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L599-L651) | 收集工具记录、构建 metrics、落库、`[DONE]` |
| `ChatApplicationService.handleError` | [ChatApplicationService.java:653-698](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L653-L698) | 半成品兜底落库 → 先发 `error:{json}` 再 `[DONE]`，最后 `complete` |
| `ChatApplicationService.stopGeneration` | [ChatApplicationService.java:740-774](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L740-L774) | 用户主动停止整轮生成（dispose 上游 + 联动停子 agent + 半成品落库） |
| `ChatApplicationService.stopSubagent` | [ChatApplicationService.java:788-810](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L788-L810) | 精准停止单个子 agent（标记式 + `agent:` 事件通知前端） |
| `ChatApplicationService.resolvePreset` | [ChatApplicationService.java:844-856](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L844-L856) | 显式 preset > thinking > kbIds > standard |
| `ChatApplicationService.appendConclusionFallback` | [ChatApplicationService.java:707-728](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L707-L728) | 有工具调用但正文缺结论时补一段说明 |
| `ChatRuntimeExecutor.prepare` | [ChatRuntimeExecutor.java:69-75](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L69-L75) | 装配消息 + 工具，产出 `PreparedChatRuntime` |
| `ChatRuntimeExecutor.execute` | [ChatRuntimeExecutor.java:77-90](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L77-L90) | 阻塞版（`promptSpec.call()`），评测/回放复用 |
| `ChatRuntimeExecutor.buildMessages` | [ChatRuntimeExecutor.java:141-177](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L141-L177) | 消息顺序装配（system → 摘要 → 历史 → 技能 → 本轮） |
| `ChatRuntimeExecutor.buildWrappedTools` | [ChatRuntimeExecutor.java:208-239](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L208-L239) | 用 `ToolCallbackEventWrapper` 逐个包装 + 挂载子 agent 编排工具 |
| `ChatToolRegistry.resolveTools` | [ChatToolRegistry.java:145-180](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L145-L180) | Hybrid 分层挂载 |
| `ToolCallbackEventWrapper.call` | [ToolCallbackEventWrapper.java:123-220](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L123-L220) | 调用计数 → 终止自检 → 限流 → 超时执行 → 截断 → 事件/记录 |
| `ToolCallbackEventWrapper.invokeWithTimeout` | [ToolCallbackEventWrapper.java:233-249](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L233-L249) | `supplyAsync` + `get(timeout)`，认证上下文在执行线程内注入；`LongRunningTool` 用自定义超时 |
| `ToolConcurrencyLimiter.tryAcquire` | [ToolConcurrencyLimiter.java:80-127](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L80-L127) | Redisson 可过期信号量两层获取：global → per-tool |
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
// ChatApplicationService.java:252-271 —— 组装阶段一次性把认证信息写入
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

[buildMessages L141-L177](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L141-L177) 固定顺序：

| 序 | 消息 | 原因 |
|----|------|------|
| 1 | `SystemMessage(buildSystemPrompt(...))` | 角色与规则必须最先建立 |
| 2 | `SystemMessage("以下是历史对话摘要：…")` | 摘要**在原始 system prompt 之后、历史原文之前**：先给模型"关键事实"，再给最近几轮原文，避免长会话 token 爆炸 |
| 3 | 历史原文（user/assistant 交替） | 按 `role` 还原为 `UserMessage/AssistantMessage`，跳过 `content` 为空的记录 |
| 4 | `SystemMessage(skillContext)` | `@技能` 说明放在**历史之后、本轮之前**：离本轮越近，对"这次要按技能执行"的约束越强 |
| 5 | `UserMessage(userMessage)` | 本轮提问永远最后 |

只有 `preset.enableHistory() == true` 才会装配第 2、3 段——`eval-replay` 靠这一点保证"同输入同输出"。

`buildSkillContext` 命中已安装技能时还会触发 `skillService.recordSkillUse()`（[L192](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L182-L206)），把使用量回流给技能市场排序。

### 4.4 `ChatRuntimePreset` 的 5 个工厂

[ChatRuntimePreset.java:31-38](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java#L31-L38)，字段：`name / enableStaticTools / enableDynamicTools / enableRag / enableHistory / ragTopK / enableResearchTools`（早期版本的 `workflowType` 字段已随多 Agent 图链路下线删除）。

| 工厂 | name | 静态工具 | 动态工具 | RAG | 历史 | topK | 研究工具 |
|------|------|---------|---------|-----|------|------|----------|
| `standard()` | chat-standard | ✅ | ✅ | ✅ | ✅ | 4 | ❌ |
| `restricted()` | chat-restricted | ❌ | ✅ | ✅ | ✅ | 4 | ❌ |
| `deepResearch()` | deep-research | ✅ | ✅ | ✅ | ✅ | 4 | ✅ |
| `ragDebug()` | rag-debug | ✅ | ✅ | ✅ | ✅ | **6** | ❌ |
| `evalReplay()` | eval-replay | ❌ | ❌ | ❌ | ❌ | 0 | ❌ |

`of(name)` 按名字解析，未知/null 一律回落到 `standard()`（[L68-L79](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimePreset.java#L68-L79)）。类注释声明"五套预设"，实际工厂也是 5 个，一致。

---

## 五、接口清单与 SSE 事件协议

### 5.1 `ChatController` 全部 12 个接口

类级路径 `/ai-tdc/chat`，类上有 `@Validated`（[L35-L38](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L35-L38)）。

| # | 方法 | 路径 | 入参 | 返回 | 行号 |
|---|------|------|------|------|------|
| 1 | GET | `/models` | — | `List<ChatModelVo>` | [L58-61](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L58-L61) |
| 2 | POST | `/send` | `@Valid ChatRequest` + `Authorization` 头 | `Flux<String>`（`text/event-stream`） | [L75-84](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L75-L84) |
| 3 | POST | `/stop` | `session_id`(≤100)、`agent_id`(可选，≤64) | `boolean`（是否终止成功） | [L97-105](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L97-L105) |
| 4 | GET | `/history` | `session_id`(≤100)、`limit`(默认50/≤200) | `List<ChatHistoryVo>` | [L107-114](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L107-L114) |
| 5 | GET | `/sessions` | `page_num`(默认1)、`page_size`(默认20/≤100)、`keyword`(≤100) | `SessionPageVo` | [L116-122](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L116-L122) |
| 6 | GET | `/sessions/locate` | `session_id`(≤100)、`page_size`(默认20/≤100) | `SessionLocateVo` | [L130-135](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L130-L135) |
| 7 | DELETE | `/sessions/{sessionId}` | `@PathVariable`(≤100) | `void` | [L137-141](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L137-L141) |
| 8 | GET | `/trace/{sessionId}` | `@PathVariable`(≤100)、`limit`(默认200/≤200) | `List<SessionTraceVo>` | [L154-161](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L154-L161) |
| 9 | POST | `/replay` | `@Valid TurnReplayRequest` | `ResponseEntity<TurnReplayResultVo>`（不存在→404） | [L179-186](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L179-L186) |
| 10 | POST | `/fork` | `@Valid SessionForkRequest` | `SessionForkResultVo` | [L203-206](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L203-L206) |
| 11 | GET | `/context/usage` | `session_id`(≤100)、`model`(可选) | `ContextUsageVo` | [L214-219](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L214-L219) |
| 12 | POST | `/context/compact` | `session_id`(≤100)、`model`(可选) | `CompactionResultVo` | [L226-231](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L226-L231) |

`ChatRequest` 的校验（[ChatRequest.java:27-46](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/dto/ChatRequest.java#L27-L46)）：`message` 非空且 ≤20000，`preset` 用白名单正则，`model` 限定 `[A-Za-z0-9._-]{1,64}`，`skill` 限定 `^$|^@?[A-Za-z0-9_-]{1,100}$`，`pageRoute` ≤200。

### 5.2 SSE 实现要点

**为什么用 `Flux<String>` 而不是 `SseEmitter`**

- `Flux` 天然支持背压与取消传播：`doOnCancel` 能拿到真实的客户端断开信号——只是现在**不再用它终止生成**（语义见 2.3），仅记录断开日志；
- 与 Spring AI 的响应式 `stream()` 直接对接，无需手动线程管理；
- 代价是需要自己用 `Sinks.Many` 做多源汇聚（正文 chunk 来自 ChatClient，工具事件来自工具回调线程，心跳来自独立 interval 流，三者都往同一个 sink 写）。

**15 秒心跳保活**（[L324-L337](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L324-L337)）：

```java
// 心跳:每 15s 注入一条 [PING] 帧。模型推理/工具执行期间主链路可能长时间静默,
// 上层负载/网关会按空闲超时切断 SSE(实测:静默期必掐,持续有数据不掐),
// 心跳保证静默期也一直有数据流动;takeUntilOther 绑定主流结束,避免心跳流永不终止
Flux<String> heartbeat = Flux.interval(java.time.Duration.ofSeconds(15))
    .map(i -> SSE_PING_FRAME)
    .takeUntilOther(sink.asFlux().then());
```

前端识别到 `[PING]` 直接忽略。配套地，`application.yml` 里 `spring.mvc.async.request-timeout: 0` 关闭 Spring MVC 异步请求超时，双保险确保长回合不被服务端主动断开。

**两个响应头的作用**（[L80-L82](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L75-L84)）：

| 头 | 值 | 作用 |
|----|----|------|
| `Cache-Control` | `no-cache, no-store, max-age=0, must-revalidate, no-transform` | `no-transform` 是 HTTP 标准指令"禁止中间层改写响应体"。**Vite dev-server 的压缩中间件见到该标记会跳过本响应**，否则整条 SSE 会被 gzip 层缓冲到流结束才一次性下发，前端失去打字机效果——即"假流式" |
| `X-Accel-Buffering` | `no` | 生产环境 nginx 反代默认缓冲代理响应，该头通知 nginx 对本响应禁用缓冲，保证每个 chunk 立即透传 |

两者缺一不可：前者治前端开发服务器，后者治生产 nginx。入口链路上 nginx(8101) 直连 8280，SSE 转发配置已带 `proxy_http_version 1.1` 与 `Connection ""`（关闭连接复用），保证流式不被缓冲。

### 5.3 SSE 事件协议

后端所有输出都通过 `Sinks.Many<String>.tryEmitNext` 下发，前端按**前缀**分流：

| 事件 | 格式 | 后端产出位置 | 含义 |
|------|------|-------------|------|
| `text` | 裸文本 chunk | [`doOnNext` → `sink.tryEmitNext(chunk)` L384](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L375-L385) | 正文增量，直接追加渲染 |
| `tool_call:` | `tool_call:{"tool_name":…,"status":…,"args":…\|"result":…[,"agent_id":…]}` | [`emitEvent` L370-390](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L370-L390) | 工具事件**三态**：`running`（开始时，带 `args`）/ `success`（带 `result` 摘要）/ `error`（带 `result`=错误信息）；子 agent 的工具调用带 `agent_id`，前端据此归到对应子 agent 卡片 |
| `agent:` | `agent:{"event":"start\|finish","agent_id":…,"status":…,"summary":…}` | [`SubagentDispatchTool`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/SubagentDispatchTool.java#L195) 派生/收尾时 + [`stopSubagent` L794-L807](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L788-L810) | 子 agent 生命周期事件：派生（start）、完成/失败/终止（finish），前端渲染子 agent 卡片 |
| `[PING]` | 字面量 | [`heartbeat` L327-L329](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L324-L329) | 15 秒心跳帧，前端识别后忽略，仅保活 |
| `error:` | `error:{"error_code":…,"error_message":…}` | [`buildErrorEvent` L812-823](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L812-L823)，发射点 [L121-L124](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L118-L124)（权限拒绝）、[L695](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L691-L697)（流错误） | 两类 `error_code`：`permission_denied` / `stream_error` |
| `conversation_too_long:` | `conversation_too_long:{turnCount}` | [`prependConversationWarning` L186-196](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L186-L196) | 会话轮数 ≥50 的软提醒，前端展示提醒条 + "新对话"按钮，不打断正文 |
| `[DONE]` | 字面量 | [L123](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L118-L124) / [L649](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L647-L650) / [L696](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L691-L697) | 流结束标记，**共 3 个发射点**（权限拒绝、正常完成、错误） |

一个容易踩的点：[handleError L691-L697](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L691-L697) 的注释明确说明了**为什么不用 `tryEmitError`**——直接 `tryEmitError` 前端只能看到 SSE 连接断开，拿不到错误信息；改为"先发 `error:{json}` 文本事件，再 complete"。另外 `handleError` 现在会先把**半成品内容兜底落库**（追加"生成失败被截断"标记，[L680-L689](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L680-L689)），避免长回合回答全部丢失。

---

## 六、值得学习的技术点（★）

### ★1 认证上下文"随数据流携带 + 执行线程内回填"

`ToolCallbackEventWrapper` 是 `new` 出来的（每次请求一个），它把 `bearerToken / userEmail / userId / sessionId / turnId` 作为字段持有，在 `invokeWithTimeout` 的 `CompletableFuture.supplyAsync` **lambda 内部**才写入 `ThreadLocal`（[L233-L249](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L233-L249)）：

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
return future.get(timeoutMs, TimeUnit.MILLISECONDS);
```

注释里直接写了血泪教训：**"在 wrapper 线程上 populate 不会被 ForkJoinPool 的执行线程看到（曾导致工具调用不带任何认证头访问 center-data 而 401）"**。这条规则对所有"ThreadLocal + 异步线程池"组合都通用。

### ★2 超时不做"中断"，只做"结果放弃"；长耗时工具独立超时

`CompletableFuture.get(timeout)` 超时**不会取消后台任务**（[注释 L222-L232](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L222-L232) 明确说明："超时不强制中断后台任务（工具调用可能已下发到下游），但本次结果以 timeout 错误返回"）。这是刻意的：HTTP 请求已经发出，强行中断本地线程并不能收回下游的副作用，不如让模型拿到 `timeout` 结构化错误自己决定重试或换策略。

超时值按工具类型区分（[L236-L238](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L234-L238)）：实现 `LongRunningTool` 标记接口的工具（如派生子 agent 的编排工具 `dispatch_research_subagent`，内部要等所有并行子 agent 跑完完整工具循环）用自定义的 `toolTimeoutMs()`（默认 10 分钟，`subagent-timeout-ms: 600000`），普通工具统一 30 秒（`call-timeout-ms: 30000`）。长耗时工具还**跳过下游并发限流**（不占 per-tool/global 额度，[L163-L176](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L157-L176)），因为它的并发压力体现在内部子 agent 各自的工具调用上。

### ★3 Hybrid 分层挂载：把"工具爆炸"从上下文里挪走

`ChatToolRegistry.resolveTools` 实际分了 5 层（[L145-L180](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L145-L180)）：

| 层 | 内容 | 是否下发真实 schema |
|----|------|-------------------|
| 静态层 | 20 个 `*Tools` bean（`collectStaticCallbacks` [L207-L218](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L207-L218)） | 仅白名单内 |
| 研究层 | `webSearch + dbQueryTools + tableExploreTools`（[L221-L227](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L221-L227)），仅 `enableResearchTools`（deep-research） | 仅白名单内 |
| 动态层 | `dynamicToolService.getToolCallbacksForUser(authentication)` | 否（进目录） |
| 直挂白名单 | `ai.tdc.tool.direct-mount-tools` 命中的静态工具（`pickDirectMountCallbacks` [L191-L204](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L191-L204)） | ✅ 真实 schema |
| 元工具层 | `ToolSearchMetaTool(search_tools)` + `ToolCallMetaTool(call_tool)` | ✅ 固定 2 个 |

**双通道幂等**：直挂工具**同时保留在 `ToolCatalog` 目录中**（[L167-L168](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatToolRegistry.java#L164-L179)），所以模型既可以原生调用，也可以走 `search_tools → call_tool` 按名调用，两条路径都通、都不会报"未找到工具"。

白名单来自 **application.yml** 的 `ai.tdc.tool.direct-mount-tools`（28 个高频工具，含 `getSongList`、`listMonitorTracks`、`webSearch`、`queryDb`、文档生成三件套；其中 `webSearch/searchTables/listDbTables/describeTable/queryDb` 为深度思考专用，普通对话不挂载）。项目已脱离 Nacos，全部配置收敛在本地 `application.yml`；代码默认值是空 List（[ToolExecutionProperties.java:94](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ToolExecutionProperties.java#L86-L94)），白名单为空时退化为纯元工具模式。

`ToolCatalog` 的检索是纯词法打分，不依赖向量服务：词元在 `name(×4) / path(×2) / description(×1)` 命中加权，整句完整命中工具名或路径额外 +10，单词元命中次数封顶 3 防刷分；中文切二元组（[ToolCatalog.java:96-180](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/ToolCatalog.java#L96-L180)）。

### ★4 Redisson 分布式限流："per-tool 失败必须回滚 global" + 租期自动回收

`ToolConcurrencyLimiter` 是**单例 Bean**——因为 `ToolCallbackEventWrapper` 每次请求 new，限流状态只有放共享组件里才能跨请求生效（[L37-L38 注释](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L15-L42)）。

限流用 **Redisson `RPermitExpirableSemaphore`**（Redis 可过期信号量）承载，per-tool / global 两层额度**全集群共享同一份**，不是"每台实例 N 个"——多实例部署下本地 `Semaphore` 会把总额度放大 N 倍。每个许可申请时带租期（`permit-lease-ms: 60000`），执行结束显式释放；实例崩溃/释放漏掉时**租期到期由 Redis 自动回收**，不会像本地信号量那样永久泄漏额度。

`tryAcquire` 返回**三态凭证 `ToolPermit`**（[L80-L127](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L80-L127)）：`acquired`（拿到，含许可 ID）/ `rateLimited`（真限流）/ `interrupted`（线程被中断）——中断与并发额度无关，单独归类避免模型把"请求被取消"误读成"接口被限流"。两阶段获取中，**per-tool 拿不到时必须在 `finally` 里归还已到手的全局许可**，否则 global 额度泄漏：

```java
} finally {
    // 非成功出口统一归还全局许可（中断/单工具限流/异常路径）
    if (!kept && globalPermitId != null) {
        releaseQuietly(global, globalPermitId);
    }
}
```

`release(toolName, permit)`（[L135-L147](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L135-L147)）对未申请的许可（限流/中断/fail-open 放行）直接跳过；调用方 `call()` 的 `finally` 无条件释放（[L216-L219](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L216-L219)）。Redis 不可用时 **fail-open 放行 + 告警**（[L117-L120](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolConcurrencyLimiter.java#L117-L120)）——宁可短时限流失效也不能阻断对话。

默认参数（代码默认值 / application.yml 覆盖值）：per-tool=16/32、global=32/64、获取许可等待 2s、租期 60s（[ToolExecutionProperties.java:40-66](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ToolExecutionProperties.java#L32-L66)、[application.yml:82-93](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/application.yml#L79-L93)）。注意：调整并发上限后需删除对应 Redis key（`ai_tdc:tool:semaphore:*`）或重启全部实例才生效（permits 数初始化后缓存在 Redis）。

### ★5 单轮调用数软/硬上限 + 子 agent 独立计数

除并发限流外，还有一层**调用次数治理**（[ToolCallbackEventWrapper.call L126-L145](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L126-L145)）：

- **软上限**（`tool-call-warn-threshold: 30`）：达到后每次调用给返回结果追加"尽快收尾"提示（[appendSoftLimitNotice L272-L280](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L272-L280)）。软上限到硬上限之间持续提醒，模型对持续性提醒的收敛响应明显好于一次性提醒；提示只追加到给模型的正文，不进事件流。
- **硬上限**（`max-tool-calls-per-turn: 40`）：超过后**直接拒绝执行**（不占并发额度、不触发下游），返回 `tool_call_limit` 结构化错误，强制模型基于已有结果收尾。实测失控案例：单轮 86 次调用、12 分钟静默后流超时失败——硬上限就是为这类自驱循环兜底。
- **子 agent 独立计数**：每轮所有主 agent wrapper 共享一个 `AtomicInteger turnCallCount`（[ChatRuntimeExecutor L212-L213](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L211-L230)），子 agent 的工具用独立的小上限（`subagent-max-tool-calls: 20`），与主 agent 分开计数。
- **子 agent 终止自检**：每次工具调用前检查 `subagentControlService.isStopped()`，命中即返回 `agent_stopped` 错误不再执行。

### ★6 结构化错误 JSON 让模型"自愈"

工具失败时不再返回裸字符串，而是 `{"error_code","error_message","tool_name"}`（[buildErrorJson L304-L316](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L304-L316)），`error_code` 取值 `rate_limited / timeout / execution_error / interrupted / tool_call_limit / agent_stopped`。模型能据此区分"业务失败"和"系统失败"，事件流也能分类统计；同时写一条 `tool_result` 事件（status=error）。

### ★7 结果截断带"自解释提示"

超过 `maxResultChars`（默认 8000）时截断并追加 `truncationNotice`（[L255-L264](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L255-L264)）："…已截断，如需完整数据请缩小查询范围或分页查询"。让模型知道"结果被裁剪了"，会主动调整查询策略，而不是以为数据就这么多。

### ★8 事件表惰性建表

`SessionEventService.ensureTableReady()`（[L284-L306](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L284-L306)）用 `AtomicBoolean` 缓存建表状态，首次写事件时 `information_schema` 查表 → 不存在则 `CREATE TABLE IF NOT EXISTS` → 建两个索引（`session_id,created_at` 与 `turn_id,created_at`）。好处是**零 DDL 脚本依赖**，坏处是"第一次写事件多两次查询"，且生产环境按规约不应由应用建表。

事件写入全程 `try/catch` 吞异常只 warn（[logEvent L261-L282](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L261-L282)），保证**观测不影响主链路**。

### ★9 事件表 11 种事件类型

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

`turn_finished` 的 `error_detail` 现在承载停止归因：用户主动停止时记 `user_stopped`（[stopGeneration L769-L770](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L769-L770)），与客户端断开（不断开 turn，等自然完成）区分开。

`assistant_message` 单条事件就带完整 `tool_call_records`（[buildToolCallRecords L175-L190](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/SessionEventService.java#L163-L190)，args 截 2000、result 截 500），**不依赖 `tool_call/tool_result` 回放即可还原调用轨迹**。

### ★10 轮次回放用 `replay-` 前缀隔离

`TurnReplayService.buildReplayRequest`（[L167-L183](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L167-L183)）把 sessionId/turnId 都换成 `"replay-" + UUID`，加上请求里 `history=List.of()`、`preset` 可被 `presetOverride` 覆盖，实现"**不写历史、不写事件、不污染原会话**"的重放。输入来自事件表三处：`message_user.message`（缺失回落 `turn_started.message`）、`step_started.preset`、`assistant_message.content`。

输出对比很轻量：`identical`（严格相等）+ `diffSummary`（长度差 + 前 60 字符是否一致，[buildDiffSummary L260-L275](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L260-L275)）。

### ★11 页面上下文注入：精确匹配 + 最长前缀匹配

`PageContextService.resolveRoute`（[L86 起](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/PageContextService.java#L86-L110)）先 `selectByRoute` 精确查，未命中再遍历全表做**最长前缀匹配**，从而让 `/artist/plat_detail/:artistId` 这类带参详情页复用 `/artist/plat_detail/new` 的配置。产出段硬截断 500 字符（`MAX_SEGMENT_CHARS`，[L23](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/PageContextService.java#L23)）控 token。

### ★12 `ModelCatalogService`：单源拉取 + 三层筛选 + 10 分钟缓存

[ModelCatalogService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L148-L169)：

1. **拉取**：`GET {spring.ai.openai.base-url}/models`，自带 `Authorization: Bearer`，连 5s / 读 10s 短超时；
2. **三层筛选**：① 五家厂商前缀正则（DeepSeek/qwen/glm/kimi/MiniMax，`LinkedHashMap` 保序且 DeepSeek 在首位为默认）；② 黑名单剔除专用模型（embedding/vl/audio/coder/deep-research…）、日期快照（`-YYYY-MM-DD`、`-YYYYMMDD`、`-YYYY`）、参数量标注版（`-8b`、`-a95b`、`-2.4t`）、`preview`/`-latest`/内部测试；③ 版本排序每厂商取最高版本代最多 2 个，同版本内按 `-max > -pro > -plus > -turbo > -flash` 排序，不足额从次高版本补位（[pickLatest L209](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L209-L246)）；
3. **缓存**：`volatile cachedModels + cachedAt` 10 分钟（`CACHE_TTL_MS`，[L48](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ModelCatalogService.java#L48)）；
4. **失败回退**：拉取为空或筛完为空 → 返回内置 `DEFAULT_MODELS` **且不写缓存**，下次请求重试。

### ★13 为什么必须同时提供 sync/async 客户端 + 工具名容错管理器

`FallbackChatClientConfig` 手工构建备用客户端（[L33-L73](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/FallbackChatClientConfig.java#L33-L73)），注释点明了关键约束：

> Spring AI 的 `OpenAiChatModel.Builder` 要求同时提供 sync/async 客户端，否则 `build()` 会走 `OpenAiSetup` 从 `spring.ai.openai.*` 属性重建客户端并校验凭据。

所以写法是"以 `OpenAIClientAsyncImpl` 为主，sync 客户端通过 `asyncClient.sync()` 派生"，共享同一份 `ClientOptions`（含超时 3600s、OkHttp HTTP 层）。备用客户端与自动装配的主客户端**完全隔离**（独立超时/重试），主客户端仍是 `ChatClientConfig` 里带默认 system prompt 的那个（[ChatClientConfig.java:25-35](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L25-L35)）——但注意，备用客户端没有默认 system，因为 `prepared.messages()` 里已经带了 `SystemMessage`。

**主/备模型共用自定义 `ToolCallingManager`**：`ChatClientConfig` 声明了 `toolCallingManager` Bean（[L45-L56](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L45-L56)），装饰 `DefaultToolCallingManager` 为 [`ToolNameTolerantToolCallingManager`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java)。声明后 Spring AI 自动装配的默认实现（`@ConditionalOnMissingBean`）退避，主模型自动使用；备用模型在 `FallbackChatClientConfig` 里显式注入同一个 Bean（[L40/L67](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/FallbackChatClientConfig.java#L35-L73)）。作用见已知问题第 3 条：模型把 camelCase 工具名幻觉成 snake_case 时按归一化 key（小写+去 `_/-`）改写为注册名再执行，避免 `No ToolCallback found` 炸整轮流。

### ★14 模型选择与"深度思考"解耦 + 请求级超时必须显式设置

`applyModelOptions`（[L484-L502](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L484-L502)）把模型名、thinking 开关与超时落到 `OpenAiChatOptions`：

- **timeout 必须显式设置**：`builder.timeout(useFallback ? fallbackTimeout : openaiTimeout)`（[L489](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L484-L502)）。Spring AI 2.0.1 中每次新建 options builder 时该字段为空，生效值会回退 60s 默认值并覆盖全局配置的 3600s——长耗时推理/工具往返会被 60s 读超时掐断（P0 修复点，构造器注入两个 `@Value` 超时，[L78-L82](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L78-L82)）；
- `model` 非空 → `builder.model(model)`；
- 仅当模型名以 `deepseek` 或 `qwen` 开头时，才注入 `extraBody: {"thinking":{"type":"enabled|disabled"}}`；其他厂商（glm/kimi/MiniMax）不注入，避免未知参数兼容性风险；
- 用 `promptSpec.options(builder)` 传 **builder 而非 `builder.build()`**（Spring AI 2.0 的泛型要求，注释 L500 有说明）。

即"深度思考"不是一个模型，而是请求参数，这一点和直觉相反——它同时会切换 preset 到 `deep-research`（挂研究工具），并注入 `thinking=enabled`。

---

## 七、已知问题 / 技术债 / 注意事项

1. **`/models` 的 Javadoc 与实现不一致**：`ChatController` 注释写的是"DeepSeek / MiniMax 各自的 `/models` 接口聚合"（[L52-L61](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/chat/ChatController.java#L52-L61)），但 `ModelCatalogService` 是**百炼单源**（只拉百炼 `compatible-mode/v1/models`）。多厂商模型是通过**百炼一个源**筛选出来的，不是分厂商调各自接口。
2. **Spring AI 已从 2.0.0-RC1 升级到 2.0.1**（pom.xml 有注释说明）：RC1 的 `OpenAiChatModel$ChunkMerger` 流式合并空 chunk 会抛 `NoSuchElementException`，导致整轮流崩溃且**备用模型兜底也跟着失败**（降级重发再次走同一条合并路径）；2.0.1 修复。升级引入的另一个行为变化是 chat 级 `timeout` 默认 60s 且优先级高于全局 `spring.ai.openai.timeout`，所以 `applyModelOptions` 必须显式设置请求级超时（见 ★14），`application.yml` 的 `spring.ai.openai.chat.options.timeout: 3600s` 也为此显式覆盖。
3. **工具名幻觉容错靠自定义 `ToolCallingManager`**：模型偶尔把 camelCase 工具名写成 snake_case（如 `searchTables` → `search_tables`），默认实现精确匹配找不到回调直接抛 `IllegalStateException: No ToolCallback found`，整轮流失败并触发备用模型降级。`ToolNameTolerantToolCallingManager`（[config/ai](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java)）在执行前按归一化 key（小写 + 去 `_/-`）改写为注册名再执行；真幻觉出的不存在工具保持原样走原有报错路径。
4. **降级只重试一次且不分错误类型**：`attemptNo == 0` 时无条件降级（[L391-L404](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L391-L404)），限流、参数错误、余额不足都会触发一次备用模型重发；若备用也失败则直接 `error:` 收尾。注释里也承认曾出现 `402 insufficient balance` 这类账户问题被当成"主模型失败"。
5. **`appendConclusionFallback` 是启发式兜底**：用正则匹配句尾（`让我|我需|我先|…`）判定"思考态未收敛"（[L717-L723](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L707-L728)），属于对模型输出的"打补丁"，存在误判可能；根因仍在提示词层（已用"结论必须 `## 结论` 收尾"约束缓解）。
6. **`ToolCallbackEventWrapper` 的 `records` 用同步 List**：`Collections.synchronizedList`（[L74](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L73-L74)），注释说明是因为"并发限流生效后同一 wrapper 的 `call()` 可能在多线程并发进入"。但 `getToolCallRecords()` 直接返回内部引用（[L343-L345](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ToolCallbackEventWrapper.java#L343-L345)），调用方遍历时若仍有工具在写，会暴露同步 List 的遍历不一致问题。
7. **工具超时不中断后台任务**：超时后 `supplyAsync` 的任务仍在跑，会继续占用下游连接。相对早期本地信号量方案，许可租期（60s）到期由 Redis 自动回收已缓解"额度永久泄漏"，但下游调用本身仍会跑完，属于已知取舍。
8. **`TurnReplayService` 存在两个不同的 "replayTurnId"**：执行请求里的 `replayTurnId`（[L169](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L167-L183)）与返回 VO 里的 `replayTurnId`（[L217](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/TurnReplayService.java#L198-L229)）是**两次独立生成的 UUID**，返回值与"实际执行用的 turnId"对不上（注释写"保留原行为"）。
9. **回放的 `eval-replay` 与真实 preset 语义差异**：`TurnReplayRequest.presetOverride` 的正则白名单**不含 `deep-research`**（[TurnReplayRequest.java:16](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/dto/TurnReplayRequest.java#L14-L17)），所以无法用 override 复现深度思考预设，只能沿用原 turn 记录的 preset。
10. **`/send` 用 `HttpServletResponse.setHeader` 设头**：在返回 `Flux` 的 WebMVC 场景下依赖"方法体先于响应提交执行"，若后续改为 WebFlux 或加了异步拦截器需重新评估（更稳的写法是 `ResponseEntity` + `headers`）。
11. **`resolveUserEmail` 依赖 Redis 反查**：`SecurityContext` 里拿不到邮箱时用 `ai-tdc:token-email:{token}` 反查（[L870-L883](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L858-L883)），该 key 由登录流程写入；Redis 异常只 warn 返回 null，工具调用可能因此缺少 `user_email` 标识。
12. **`trace` 接口的权限门卫是"查得到才放行"**：`getHistoryByUser(sessionId, userId, 1).isEmpty()` 即返回空列表（[L561-L569](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L561-L569)）。注意其底层 SQL 含 `user_id = ? OR user_id IS NULL` 口径（详见文档 05），匿名消息会让任何登录用户都能通过这层门卫。
13. **断连后生成继续，token 成本依赖用户显式停止**：客户端断开不再终止生成（见 2.3），若用户放弃对话且不点停止，后台会跑完整个回合。这是"断线找回完整回复"体验换来的成本，由前端在页面卸载等场景按需调用 `/stop` 兜底。
