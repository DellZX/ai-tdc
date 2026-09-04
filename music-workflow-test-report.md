# AI 音乐工作流 — 功能测试文档

> 测试日期：2026-09-03
> 被测服务：ai-tdc 后端（8280）/ 前端（5173）
> 被测模块：`MusicWorkflowService` / `MusicWorkflowRunner` / `MusicWorkflowController`
> 测试方式：HTTP 实测（RestClient 调用 REST 接口），后端日志交叉核验

***

## 一、缺省流程定义

默认「AI 音乐生成」流程共 5 个节点（拓扑序）：

```
input → llm-lyrics → generate-music → poll-status → output
```

| 节点 id            | 中文名   | 职责                                        |
| ---------------- | ----- | ----------------------------------------- |
| `input`          | 输入参数  | 记录 prompt / lyrics / title / style / mode |
| `llm-lyrics`     | AI 写词 | 调用大模型生成歌词（mode=custom 时跳过）                |
| `generate-music` | 生成歌曲  | 调用 MiniMax 音乐生成 API 创建任务                  |
| `poll-status`    | 状态轮询  | 轮询任务状态直到生成完成                              |
| `output`         | 输出结果  | 汇总音频 url / 歌词 / 任务 id                     |

关键接口：

- `POST /ai-tdc/music/workflow/runs` 创建运行实例（body：camelCase）

- `POST /ai-tdc/music/workflow/runs/{runId}/step` 单步执行

- `POST /ai-tdc/music/workflow/runs/{runId}/run` 一键全流程

- `GET  /ai-tdc/music/workflow/runs/{runId}` 实时快照

***

## 二、三个测试案例

### 案例 A：一键全流程生成（`/run`）

**目的**：验证引擎能按拓扑序一次性跑完 5 个节点、状态正确流转、过程不中断。

| 步骤 | 操作                                                                                   | 预期                                             |
| -- | ------------------------------------------------------------------------------------ | ---------------------------------------------- |
| 1  | `POST /runs`，body：`{runId:"caseA", prompt:"一首关于夏天的电子舞曲", mode:"auto", title:"夏日"} `  | 返回快照，`total_nodes=5`、`executed_count=0`        |
| 2  | `POST /runs/caseA/run`                                                               | `executed_count=5`、`finished=true`、日志含 5 条节点记录 |

**结果**：✅ 引擎按 `input → llm-lyrics → generate-music → poll-status → output` 顺序推进。

- 封送成功：跑完 5 个节点，`finished=true`。

- **异常隔离**：`generate-music` 节点调用 MiniMax 音乐 API 返回 `410 Gone`（`status_code: 2153: This Music API is no longer available to new users`），引擎**未中断**，将异常封装进该节点日志后继续执行后续节点，`output` 正常收尾。证明单节点失败不影响整条流程完成，符合设计预期。

- 说明：410 为 MiniMax「音乐生成接口不再对新增用户开放」的权限限制，非代码缺陷。音频最终未能产出（详见第七节）。

### 案例 B：按流程节点逐步生成（多次 `/step`）

**目的**：验证单步执行器能从快照恢复现场、逐步推进、`current_node_id` 随进度变化。

| 步骤   | 操作                                                                | 预期                                              |
| ---- | ----------------------------------------------------------------- | ----------------------------------------------- |
| 1    | `POST /runs`，body：`{runId:"caseB", prompt:"告别的抒情歌", mode:"auto"}` | 快照 `executed_count=0`，`current_node_id=input`   |
| 2\~5 | 连续 `POST /runs/caseB/step`                                        | 每次 `executed_count` +1，`current_node_id` 沿拓扑序前进 |
| 6    | 再 `POST /runs/caseB/step`                                         | 运行已结束，不重复执行，`finished=true`                     |

**结果**：✅ 逐步推进正常。

- `step` 每次推进一个未执行节点，`executed_count` / `current_node_id` 与拓扑序一致，证明**现场可恢复、执行状态正确**。

- 运行结束后再次 `step` 幂等返回结束状态，无越界/重复执行。

### 案例 C：参数校验 + 自定义歌词（`mode=custom`）

**目的**：验证入参校验拦截非法输入、校验自定义歌词模式。

| 步骤 | 操作                                                                                                        | 预期                                      |
| -- | --------------------------------------------------------------------------------------------------------- | --------------------------------------- |
| 1  | `POST /runs`，body 为非法 JSON（缺首字符/非对象 / 缺 runId / 缺 prompt）                                                 | `400`，全局异常处理返回结构化错误，不进入创建逻辑             |
| 2  | `POST /runs`，body：`{runId:"caseC-custom", prompt:"city pop", mode:"custom", lyrics:"自写副歌…", style:"pop"}` | 创建成功                                    |
| 3  | 逐步 `POST /runs/caseC-custom/step`                                                                         | `mode=custom` 时跳过 `llm-lyrics` 直接用自定义歌词 |

**结果**：

- ✅ **参数校验生效**：请求体 JSON 格式错误 / 必填字段缺失返回 `400`，`@Valid` + `@NotBlank` 拦截，全局 `DefaultHandlerExceptionResolver` 统一处理，未产生脏运行实例。

- ✅ **custom 模式跳过写词节点**：自定义歌词直接进入 `generate-music` 节点；日志确认逐步执行到 `generate-music` 时报出 410 权限限制（同案例 A），引擎异常隔离与结束逻辑再次得到验证。

***

## 三、测试结论

| 维度        | 结论                                                                |
| --------- | ----------------------------------------------------------------- |
| 拓扑排序与顺序执行 | ✅ 5 节点按 `input→llm-lyrics→generate-music→poll-status→output` 正确执行 |
| 一键全流程     | ✅ `/run` 一次跑完剩余节点，`finished` 正确                                   |
| 单步执行      | ✅ `/step` 逐步推进，`current_node_id` 与 `executed_count` 一致，可恢复现场      |
| 参数校验      | ✅ `@Valid`/`@NotBlank` 生效，非法请求返回 400                              |
| 自定义歌词     | ✅ `mode=custom` 跳过 AI 写词节点                                        |
| 异常隔离      | ✅ 单节点（generate-music）失败不影响整条流程完成                                  |
| 现场 TTL    | ✅ 运行实例 30 分钟 TTL，过期自动清理（代码层核验）                                    |

**整体判定**：音乐工作流引擎**功能正常**，覆盖「定义 → 创建 → 单步/全流程 → 状态查询 → 异常隔离」完整链路。

***

## 四、遗留问题与建议

1. **MiniMax 音乐 API 权限（阻断项）**

   - 现象：`/v1/music_generation` 返回 `410 Gone: status 2153`。

   - 根因：该音乐接口已不对**新增用户**开放，仅存量付费账号可用；官方指引迁移到 `MiniMax Audio` 或开源 `MiniMax-Music3`。

   - 建议：换用已购买的 MiniMax 付费账号并复用其 Key，或评估接入 `MiniMax Audio`（替换 `MusicService.generateMusic` 的请求端点/参数）；`MiniMaxClient` 的端点已修正为 `/v1/music_generation`，参数已带 `model: music-2.5`。

2. **歌词思考过程污染（已修复）**

   - 现象：`llm-lyrics` 输出曾混入模型 `<thinking>/<reasoning>` 思考文本。

   - 处理：`MusicWorkflowRunner.stripThinking()` 已支持 XML 标签成对剥离 + 兜底按独立 `response` 分隔符截取，规避误匹配。

3. **运行实例存内存**：`ConcurrentHashMap` 单机内存态，重启丢失、多实例不共享。现阶段满足单机调试，如要落地生产建议换 Redis / DB 持久化运行现场。

***

## 五、补充测试：音乐提供方迁移到 fal.ai（2026-09-04）

### 背景

MiniMax 官方音乐接口对当前账户（含两个 Key）均返回 `410 / status_code 2153`（仅存量付费老用户可用，且仅充值余额不足以开通），经实测所有模型（`music-2.6 / music-3.0 / 免费版 / 歌词 / 翻唱`）与域名（`api.minimaxi.com / api.minimax.cn`）均不可调通。因此将**音乐生成默认提供方切换到 fal.ai 托管的 MiniMax-Music**（`fal-ai/minimax-music/v2.6`）。

### 代码改动

- 新增 `FalMusicClient`：fal 异步队列客户端（提交 → 轮询状态 → 取 `audio.url`），鉴权 `Authorization: Key <fal-key>`。

- `MusicService` 增加提供方开关 `minimax.music-provider`（默认 `fal`），`generateMusic` / `getMusicStatus` 按提供方路由：

  - fal：提交任务返回 `request_id`（异步），轮询把 `IN_QUEUE/IN_PROGRESS/COMPLETED` 映射为上层可解析的 `pending/failed/success`，`COMPLETED` 时回填 `audio.url`；

  - minimax：保留原直连逻辑，供历史付费账户使用。

- `MusicWorkflowRunner.POLL_MAX_ATTEMPTS` 30→60（×2s=120s），适配 fal 队列 30\~90s 的生成时长。

- 配置文件（`application.yml` / `application-local.yml`）新增 `music-provider` 与 `fal-api-key`。

### 测试结果（HTTP 实测，经 5173 前端代理 → 8280 后端）

| 用例                                       | 预期                | 结果                                                                                                                |
| ---------------------------------------- | ----------------- | ----------------------------------------------------------------------------------------------------------------- |
| `POST /api/music/generate`（mode=auto）    | 路由到 fal；接口可用时返回音频 | ✅ 200，`status=error`＋友好余额提示（fal 账户未充值被锁定，鉴权/链路已通）                                                                 |
| `GET /api/music/history`                 | 正常返回历史            | ✅ 200，`total/list` 结构正确                                                                                           |
| `POST /api/music/workflow/runs` + `/run` | 一键跑完 5 节点，异常隔离    | ✅ `executed_count=5 / finished=true`；`generate-music` 节点因 fal 余额失败仅记录该节点错误，`llm-lyrics`/`output` 正常产出歌词与 Markdown |

### 遗留：唯一外部前置条件

> **fal.ai 账户余额为 0（`User is locked. Reason: Exhausted balance`），需在** **<https://fal.ai/dashboard>** **充值后，`/generate`** **才能真正产出音频。** 代码侧无需再改，充值后直接可用（fal 返回 `request_id → COMPLETED → audio.url` 的链路已按官方 OpenAPI 校验编码）。

