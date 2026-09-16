# AI-TDC 智能音乐平台 — 项目进度文档

> 📁 **目录变更（2026-09-16）**：本文件已从仓库根目录移入 `project-docs/01-项目交付/`；脚本移入 `scripts/`，其余过程文档移入 `project-docs/`。因此下文第「九、项目目录结构」中的路径为**当时快照**，最新结构见 [project-docs/README.md](../README.md) 与 [docs/01-项目总览与阅读导航.md](../../docs/01-项目总览与阅读导航.md)。本文件属历史存档，不再随代码更新。

> **文档更新时间**: 2026-09-07 (新增长会话上下文压缩 + 50 轮提醒 + 上下文管理 Drawer)
> **项目启动时间**: 2026-07-03
> **当前状态**: 后端启动成功（端口 8280），前端运行中（端口 5173）；长会话上下文管理能力已开发完成，编译/类型检查通过，待运行态验证

---

## 一、项目概览

| 维度 | 数据 |
|------|------|
| 项目名称 | AI-TDC 智能音乐平台 (ai-tdc) |
| 项目定位 | 基于 Spring AI 2.0 + MCP + 多 Agent 编排的独立 AI 智能平台，服务于音乐行业 |
| 后端技术栈 | Spring Boot 4.0.7 + Spring AI 2.0.0-RC1 + LangGraph4j 1.8.20 + MyBatis 4.0.0 + picocli 4.7.6 + JDK 25 |
| 前端技术栈 | React 19.2 + TypeScript 6.0 + Vite 8.1 + Ant Design 5.29 + Ant Design X 2.8.0 |
| 主题色 | `#ee3f2f` (与 TDC 前端统一) |
| 项目目录 | `e:\workSpace\trae-solo\refact\ai-tdc\` |

### 多数据源架构

| 数据源 | 用途 | 连接 |
|--------|------|------|
| TDC 主库 | RBAC 权限表 (backend_*) | MySQL @ 10.16.10.82:3306/center_data |
| AI-TDC 业务库 | music_history / chat_history / mcp_tool_log + pgvector 向量存储 | PostgreSQL @ 42.192.210.146:5432/ai_tdc |
| Redis | 对话记忆缓存 + 令牌管理 | 42.192.210.146:6379 |

---

## 二、用户 6 点需求变更及实现状态

> 来源: `构建SpringAI音乐平台.md` line 1925-1936

| # | 需求 | 状态 | 实现说明 |
|---|------|------|----------|
| 1 | 历史对话记录（非两个"新对话"按钮） | ✅ 已完成 | 侧边栏: 顶部"新对话"按钮 + 下方"历史对话"列表区 |
| 2 | 智能体合并到对话菜单（多智能体模式） | ✅ 已完成 | 对话页"智能体"模式按钮 + 工作流 Select (顺序/监督者) |
| 3 | AI 音乐合并到对话菜单作为选择项 | ✅ 已完成 | 对话页"AI 音乐"模式按钮 |
| 4 | TDC 能力菜单按用户权限过滤展示 | ⚠️ 部分完成 | 菜单已独立，但权限是 `MOCK_USER_PERMISSIONS` 硬编码，需接入后端 |
| 5 | 风格与 TDC 前端一致（色调等） | ✅ 已完成 | App.tsx ConfigProvider `colorPrimary: '#ee3f2f'` |
| 6 | 登录方式与 TDC 一致（邮箱验证码） | ⚠️ 部分完成 | 登录页 UI 完成（邮箱前缀+后缀选择+验证码倒计时），但发送验证码/登录是 stub |

---

## 三、前端路由与页面结构

### 路由 (App.tsx)

| 路由 | 页面 | 说明 |
|------|------|------|
| `/login` | LoginPage | 邮箱验证码登录（UI 完成，接口 stub） |
| `/chat` | ChatPage | 对话页，含 4 个模式 |
| `/knowledge` | KnowledgePage | 知识库管理（上传文档/统计/清空） |
| `/capabilities` | CapabilitiesPage | TDC 能力列表（按权限过滤，目前 mock） |
| `/skills` | SkillsPage | Skill 社区（社区/已安装/我的，目前 mock） |

### 对话页 4 模式 (chat/index.tsx)

| 模式 | 调用接口 | 说明 |
|------|----------|------|
| 普通对话 | `POST /ai-tdc/chat/send` (SSE) | streamMessage + ToolCallCard |
| 知识库 | `POST /ai-tdc/rag/chat` (SSE) | ragChat async generator |
| 智能体 | `POST /ai-tdc/agent/workflow/run` | runWorkflow (sequential/supervisor) |
| AI 音乐 | `POST /ai-tdc/music/generate` | generateMusic |

---

## 四、代码审查 Bug 修复记录 (2026-07-14)

| # | Bug | 根因 | 修复 | 验证 |
|---|-----|------|------|------|
| Fix 1 | 智能体模式调用 `streamDataAnalysis` 而非 `runWorkflow` | agent 模式分支调用了单 agent 流式函数，`agentWorkflow` 状态（顺序/监督者）从未使用 | 改为调用 `runWorkflow({query, workflowType})`，传入 `agentWorkflow` | ✅ 浏览器验证: Select 可展开显示两个选项 |
| Fix 2 | `services/chat.ts` 存在 `getChatHistory` 死代码 | 调用 `GET /chat/history` 但后端无此端点 | 删除函数 + 未使用 import | ✅ tsc 通过 |
| Fix 3 | `TdcTools` 的 `McpToolLogService` 从未被调用 | 4 个 @Tool 方法未包装日志记录，导致 `/mcp/tool-logs` 和 `/mcp/stats` 返回空 | 注入 service + `executeWithLog` 包装全部 4 个方法 | ✅ 运行时: `/mcp/stats` 返回 `{"registered_tools":6,"total_calls":0}` |
| Fix 4 | `MusicTools` 同 Fix 3 | 2 个 @Tool 方法未记录日志 | 同 Fix 3 模式 | ✅ 运行时: 6 tools 注册成功 |
| Fix 5 | `SecurityConfig` 注释与实际代码不匹配 | 注释缺少 `/agent/**`, `/music/**`, `/rag/**` 路径 | 更新 Javadoc | 静态分析通过 |
| Fix 6 | 4 个死代码页面未被路由引用 | `pages/agent`, `pages/music`, `pages/rag`, `pages/mcp` 是合并前的旧独立页面，功能已通过 service 层整合到 chat/capabilities | 删除 8 个文件 (4 tsx + 4 css) + 4 个空目录 | ✅ tsc 通过 |
| Fix 7 | AuthController 启动失败: `No qualifying bean of type 'ObjectMapper'` | Spring Boot 4.0.7 不再自动注册 ObjectMapper Bean；ChatHistoryService 用 `new ObjectMapper()` 绕过，AuthController 试图注入导致启动失败 | 移除 ObjectMapper 依赖，改用 RestClient 内置 Jackson 消息转换器（`ParameterizedTypeReference<Map<String,Object>>`）。同时新增 `ResourceAccessException` 处理（center-data 不可达时返回 503 + 中文提示） | ✅ 运行时: 启动成功，`/ai-tdc/auth/send-captcha` 在 center-data 未启动时返回 503 + `{"message":"TDC 后端服务不可达，请稍后重试"}` |
| Fix 8 | login 页丢弃后端错误消息 | `handleGetCaptcha`/`handleSubmit` 在 catch 中只显示通用消息（"发送验证码失败"），丢弃了后端返回的具体错误 | 从 `err.response.data.message` 提取后端消息，无消息时回退到通用提示 | ✅ 浏览器验证: 503 时弹出 "TDC 后端服务不可达，请稍后重试" |

### 已删除的死代码文件

- `ai-tdc-backend/.../rag/RedisVectorStore.java` — PostgreSQL 迁移后的死代码 (仍是 @Component)
- `ai-tdc-backend/.../sql/ai-tdc-new-tables.sql` — 过时的 MySQL DDL (port 3306)
- `ai-tdc-backend/.../sql/ai-tdc-music-history.sql` — 同上
- `ai-tdc-frontend/src/pages/{agent,music,rag,mcp}/` — 合并前的旧独立页面 (8 文件)

---

## 五、后端 API 接口清单

| 接口 | 方法 | 路径 | 认证 | 状态 |
|------|------|------|------|------|
| AI 对话 | POST | `/ai-tdc/chat/send` | permitAll | ✅ |
| MCP 工具列表 | GET | `/ai-tdc/mcp/tools` | permitAll | ✅ |
| MCP 工具日志 | GET | `/ai-tdc/mcp/tool-logs` | permitAll | ✅ (Fix 3/4 后有数据) |
| MCP 统计 | GET | `/ai-tdc/mcp/stats` | permitAll | ✅ (Fix 3/4 后有数据) |
| 数据分析 (SSE) | POST | `/ai-tdc/agent/data-analysis` | permitAll | ✅ |
| Agent 列表 | GET | `/ai-tdc/agent/agents` | permitAll | ✅ |
| 工作流执行 | POST | `/ai-tdc/agent/workflow/run` | permitAll | ✅ (Fix 1 后前端正确调用) |
| 音乐生成 | POST | `/ai-tdc/music/generate` | permitAll | ✅ |
| 音乐状态 | GET | `/ai-tdc/music/status/{taskId}` | permitAll | ✅ |
| 音乐历史 | GET | `/ai-tdc/music/history` | permitAll | ✅ |
| RAG 上传文件 | POST | `/ai-tdc/rag/upload` | permitAll | ✅ |
| RAG 上传文本 | POST | `/ai-tdc/rag/upload-text` | permitAll | ✅ |
| RAG 对话 (SSE) | POST | `/ai-tdc/rag/chat` | permitAll | ✅ |
| RAG 状态 | GET | `/ai-tdc/rag/status` | permitAll | ✅ |
| RAG 清空 | DELETE | `/ai-tdc/rag/clear` | permitAll | ✅ |
| MCP Server | — | `/mcp` | — | ✅ |

---

## 六、编译与运行时验证记录

| 日期 | 验证项 | 命令/方法 | 结果 |
|------|--------|----------|------|
| 2026-07-14 | 前端 TypeScript | `npx tsc --noEmit` | ✅ TSC_PASS |
| 2026-07-14 | 浏览器验证 Fix 1 | Chrome DevTools MCP | ✅ Select 展开显示两个工作流选项 |
| 2026-07-14 | 后端编译 (Fix 3/4/5) | `mvn compile` (JDK 25) | ✅ BUILD SUCCESS (108 源文件) |
| 2026-07-14 | 后端编译 (AuthController) | `mvn compile` (JDK 25) | ✅ BUILD SUCCESS (109 源文件) |
| 2026-07-14 | 后端启动 (Fix 7 修复后) | `mvn spring-boot:run` (JDK 25) | ✅ Started Application in 6.9s, port 8180 |
| 2026-07-14 | 数据库连通性 | Test-NetConnection (MySQL/PG/Redis) | ✅ 三个数据库端口可达 |
| 2026-07-14 | PostgreSQL 连接池 | 启动日志 HikariCP | ✅ AiTdcHikariPool - Start completed |
| 2026-07-14 | MCP 工具注册 | `GET /ai-tdc/mcp/tools` | ✅ 6 tools 注册 (TdcTools 4 + MusicTools 2) |
| 2026-07-14 | MCP 统计接口 | `GET /ai-tdc/mcp/stats` | ✅ `{"registered_tools":6,"total_calls":0}` |
| 2026-07-14 | Agent 列表接口 | `GET /ai-tdc/agent/agents` | ✅ 返回 data-analysis agent |
| 2026-07-14 | 验证码代理 (center-data 未启动) | `POST /ai-tdc/auth/send-captcha` | ✅ 503 + `{"message":"TDC 后端服务不可达，请稍后重试"}` |
| 2026-07-14 | 登录参数校验 | `POST /ai-tdc/auth/login` (空 captcha) | ✅ 400 + `{"message":"邮箱和验证码不能为空"}` |
| 2026-07-14 | 前端登录页 UI | Chrome DevTools MCP snapshot | ✅ 邮箱前缀+后缀选择+验证码+登录按钮均正常渲染 |
| 2026-07-14 | 前端 503 错误展示 | 浏览器点击"获取验证码" | ✅ antd message 弹出后端错误消息 |

### 运行时已知限制

- **center-data (TDC 后端) 未在本地运行**：Spring Cloud Alibaba + Nacos 配置中心依赖较重，需在云环境或完整微服务栈中启动。因此登录流程的"获取验证码 → 邮箱收到验证码 → 登录"无法在本地完整端到端验证。ai-tdc 作为微服务，已通过 503 优雅降级验证。
- **OpenAI API Key 是 placeholder**：`application.yml` 中 `openai.api-key=placeholder`，对话/RAG/Agent 功能需要真实 OpenAI 或兼容 API 的 key 才能运行。可通过环境变量 `OPENAI_API_KEY` 覆盖。
- **antd v5 + React 19 兼容性警告**：console 有 3 个非阻塞警告（`addonAfter` 废弃、`message` 静态函数无法消费 context、antd v5 官方支持 React 16~18）。功能正常，可后续升级 antd 到 v6 或迁移到 `App.useApp()` 模式。

---

## 七、待完成任务

### 已完成 ✅

| 任务 | 完成日期 | 说明 |
|------|----------|------|
| JDK 25 环境安装 | 2026-07-14 | Eclipse Temurin 25.0.3 LTS 安装到 `.tools\jdk-25`，env.ps1 环境隔离 |
| 运行时端到端验证 | 2026-07-14 | 后端启动成功，数据库连接 OK，6 个 MCP 工具注册成功，3 个核心接口返回正确数据 |
| TDC 登录接口接入 | 2026-07-14 | AuthController 代理调用 center-data，前端登录页接入真实接口，503 优雅降级 |
| 权限 SQL 准备 | 2026-07-14 | `sql/ai-tdc-api-registration.sql` 幂等脚本，待用户在 center_data 库执行 |

### 待用户操作

| 任务 | 说明 | 位置 |
|------|------|------|
| 执行权限 SQL | 在 `center_data` MySQL 库执行 `ai-tdc-api-registration.sql`，注册 4 个 ai-tdc API 到 `backend_api` 表 + 关联到 `ai-tdc:access` operation | `ai-tdc-backend/src/main/resources/sql/ai-tdc-api-registration.sql` |
| 启动 center-data | 验证登录全链路需要 center-data 在 localhost:8080 运行（依赖 Nacos 配置中心） | `e:\workSpace\trae-solo\refact\center-data` |
| 配置 OpenAI API Key | 对话/RAG/Agent 功能需要真实 key，可通过环境变量 `OPENAI_API_KEY` 覆盖 application.yml 中的 placeholder | `application.yml` line 10 |

### 中优先级（功能完善）

| 任务 | 说明 | 当前状态 | 工作量估计 |
|------|------|----------|-----------|
| TDC 能力权限过滤 | capabilities 页 `MOCK_USER_PERMISSIONS` 需改为从后端获取 | 硬编码 mock | 后端新增 `/ai-tdc/auth/permissions` 接口 + 前端对接 |
| 知识库 scope 功能 | knowledge 页有 personal/public 切换，但上传未传 scope 给后端 | UI 完成前后端未实现 | 后端 RAG 接口加 scope 参数 + 文档表加 owner_id/scope 字段 |
| Skill 社区后端 | skills 页全是 `MOCK_SKILLS`，无后端接口 | 全 mock | 建表 + CRUD 接口 + 前端对接 |
| Skill 社区上传 | "上传 Skill"按钮无 onClick | 未实现 | 上传接口 + 前端表单 |
| 知识库文档列表 | knowledge 页 `documents = []` TODO，无列表接口 | TODO | 后端列表接口 + 前端表格 |

### 远期方向

| 方向 | 说明 |
|------|------|
| 版权追踪 Agent | 监控各平台版权使用情况，异常告警 |
| 平台分发 Agent | 管理抖音/网易云/QQ音乐等平台分发流程 |
| 市场情报 Agent | 音乐市场新闻聚合、趋势分析、竞品监控 |
| 多 Agent 协作工作流 | 数据分析 → 营销方案 → AI 音乐创作 → 自动分发 |
| Agent 记忆与个性化 | 用户偏好学习，跨会话上下文 |
| MCP 工具市场 | 动态注册/发现新工具 |
| 评估与可观测性 | LangGraph4j Evaluator + Micrometer 指标采集 |

---

## 八、技术栈版本

| 技术 | 实际版本 | 状态 |
|------|----------|------|
| JDK | 25.0.3 LTS (Eclipse Temurin) | ✅ 已安装到 `.tools\jdk-25` |
| Spring Boot | 4.0.7 | ✅ |
| Spring AI | 2.0.0-RC1 | ✅ |
| LangGraph4j | 1.8.20 | ✅ |
| picocli | 4.7.6 | ✅ |
| MyBatis | 4.0.0 | ✅ |
| React | 19.2 | ✅ |
| Ant Design | 5.29 | ✅ |
| Ant Design X | 2.8.0 | ✅ |
| Vite | 8.1 | ✅ |
| TypeScript | 6.0 | ✅ |
| PostgreSQL | 16.14 + pgvector | ✅ |
| Redis | — | ✅ |

---

## 九、项目目录结构

```
ai-tdc/
├── ai-tdc-backend/                     # 后端
│   ├── pom.xml
│   ├── env.ps1                         # 环境隔离脚本 (JDK 25 + Maven)
│   └── src/main/
│       ├── java/com/aitdc/
│       │   ├── Application.java        # 双模式启动 (Web / CLI)
│       │   ├── agent/                  # 多 Agent 编排
│       │   │   ├── graph/WorkflowState.java
│       │   │   ├── MarketingStrategyAgent.java
│       │   │   └── MarketingStrategyAgentImpl.java
│       │   ├── cli/command/             # CLI (chat / query / agent)
│       │   ├── client/                  # TdcApiClient + MiniMaxClient
│       │   ├── config/
│       │   │   ├── ai/                  # ChatClient + AgentWorkflow 配置
│       │   │   ├── datasource/         # @TdcDataSource / @AiTdcDataSource
│       │   │   ├── mcp/                # MCP Tool 注册
│       │   │   └── security/           # SecurityConfig
│       │   ├── controller/
│       │   │   ├── agent/              # DataAnalysis + Workflow
│       │   │   ├── chat/               # Chat SSE
│       │   │   ├── mcp/               # MCP Tools 列表 + 日志
│       │   │   ├── music/             # AI 音乐生成
│       │   │   └── rag/               # RAG 检索
│       │   ├── mapper/                 # MyBatis Mapper (12 个)
│       │   ├── mcp/tool/              # @Tool (TdcTools + MusicTools)
│       │   ├── model/                  # Entity (15 RBAC + 3 业务)
│       │   ├── rag/                    # PgVectorStore + RagService
│       │   ├── security/              # Filter + Handler
│       │   └── service/               # music + permission + mcp + chat
│       └── resources/
│           ├── application.yml          # MySQL + PostgreSQL + Redis 配置
│           └── mapper/                  # MyBatis XML
├── ai-tdc-frontend/                    # 前端
│   ├── package.json
│   └── src/
│       ├── App.tsx                      # 路由 + ConfigProvider(#ee3f2f)
│       ├── layouts/BasicLayout.tsx
│       ├── pages/
│       │   ├── chat/                   # 对话 (4 模式: 普通/知识库/智能体/AI音乐)
│       │   ├── knowledge/             # 知识库管理
│       │   ├── capabilities/          # TDC 能力 (权限过滤)
│       │   ├── skills/               # Skill 社区
│       │   └── login/                # 邮箱验证码登录
│       └── services/                  # chat/rag/agent/music/mcp + request
├── 构建SpringAI音乐平台.md             # 沟通进度历史文档
└── PROGRESS.md                          # 本文档
```

---

## 十、长会话上下文管理（2026-09-07）

> 背景：单条会话聊太久时历史无限膨胀，既超模型上下文窗口导致丢失早期信息，也可能超出成本/体验阈值。本次新增三层能力：**自动压缩（token 预算 + 条数双触发）、50 轮换新提醒、上下文管理 Drawer**。

### 10.1 各模型上下文窗口配置

| 模型 | 上下文窗口 (token) | 依据 |
|------|---------------------|------|
| `deepseek-v4-pro` | 1,000,000 | DeepSeek V4 系 1M 窗口 |
| `deepseek-v4-flash` | 1,000,000 | 同上 |
| `MiniMax-M3` | 1,000,000 | MiniMax 官方 |
| `MiniMax-M2.7` | 204,800 | MiniMax 官方 |
| `MiniMax-M2.7-highspeed` | 204,800 | MiniMax 官方 |
| 默认兜底 | 204,800 | 未命中映射时 |

配置位置：`ChatHistoryCompactionProperties#modelMaxContextTokens`，前缀 `ai.tdc.chat.compaction`。

### 10.2 自动压缩（token 预算 + 条数双触发）

- **触发条件（任一）**：会话累计历史估算 token 达到当前模型窗口的 `tokenBudgetRatio`（默认 0.7 = 70%）；或历史条数超过 `triggerThreshold`（默认 12）。
- **执行**：取前 `compactWindow`（默认 8）条用 LLM 压成摘要，保留最近 `keepRecent`（默认 6）条原文。
- **摘要缓存**：写入 Redis `ai_tdc:chat:summary:{userId}:{sessionId}`（TTL 72h）；自上次压缩后新增 < `newTurnsToRecompact` 时复用旧摘要。
- **估算**：`ChatContextTokenEstimator` 字符级轻量估算（中文 1 字符≈1 token，英文 4 字符≈1 token），从 DB 读会话全量历史估算，避免仅用最近 20 条的失真。
- **失败兜底**：LLM 摘要失败/为空时不阻断主链路，回退原文继续。

### 10.3 50 轮换新软提醒

- 会话 user 提问数 ≥ `CONVERSATION_TURN_LIMIT`(50) 时，在 SSE 流最前注入 `conversation_too_long:{turnCount}` 事件（非阻塞）。
- 前端识别该前缀展示提醒条（带"新对话"按钮），不改变正文输出。

### 10.4 上下文管理 Drawer

前端聊天页新增 FAB（数据库图标）打开 Drawer，展示当前模型窗口用量（已用/上限/占比/消息条数/用户轮数），并提供"压缩上下文"按钮手动触发压缩（忽略触发判断直接压一次）。

### 10.5 新增接口清单

| 接口 | 方法 | 路径 | 说明 |
|------|------|------|------|
| 上下文用量 | GET | `/ai-tdc/chat/context/usage?session_id=&model=` | 返回 `ContextUsageVo{usedTokens,maxTokens,ratio,messageCount,turnCount}` |
| 手动压缩 | POST | `/ai-tdc/chat/context/compact?session_id=&model=` | 返回 `CompactionResultVo{compacted,summary,originalSize,compactedSize,remainingSize}` |

### 10.6 涉及文件清单

**后端**（`ai-tdc-backend/src/main/java/com/aitdc/`）
- `runtime/chat/ChatHistoryCompactionProperties.java` — 配置（窗口映射 + token 预算比 + 触发阈值）
- `runtime/chat/ChatContextTokenEstimator.java` — 轻量 token 估算器
- `runtime/chat/ChatHistoryCompactor.java` — 双触发压缩 + `manualCompact` + `queryContextUsage` + `ContextUsageQuery`
- `service/chat/ChatApplicationService.java` — 50 轮提醒注入 + `getContextUsage`/`manualCompact`
- `controller/chat/ChatController.java` — `/context/usage`、`/context/compact` 两接口
- `vo/ContextUsageVo.java`、`vo/CompactionResultVo.java` — 响应 VO
- `service/chat/SessionEventService.java` — `logConversationTooLong`/`logHistoryCompaction` 事件
- `service/chat/ChatHistoryService.java` + `mapper/ChatHistoryMapper(.xml)` — `countUserMessages`

**前端**（`ai-tdc-frontend/src/`）
- `services/chat.ts` — `parseStreamEvent` 处理 `conversation_too_long` + `fetchContextUsage`/`compactContext`
- `services/chat.data.d.ts` — `StreamEvent`/`ContextUsage`/`CompactResult` 类型
- `services/chat.constants.ts` — `CONVERSATION_TOO_LONG_PREFIX`
- `pages/chat/index.tsx` — 上下文 Drawer + FAB + 50 轮提醒条 + handler
- `pages/chat/chat.css` — Drawer/提醒条/压缩按钮样式

### 10.7 验证状态（2026-09-07）

| 项 | 结果 |
|----|------|
| 前端 TypeScript | ✅ `npx tsc --noEmit` 通过 |
| 后端编译 | ✅ `mvn package -DskipTests` BUILD 成功（EXIT=0） |
| 后端启动 | ✅ JAR 方式启动成功（端口 8280，JDK 25） |
| `GET /context/usage` 接口 | ✅ 200 `{"usedTokens":0,"maxTokens":204800,"ratio":0.0,"messageCount":0,"turnCount":0}`，命中真实会话走 `countBySessionAndRole` |
| `POST /context/compact` 接口 | ✅ 200 `{"compacted":false,...}` |
| 上下文管理 Drawer | ✅ 浏览器打开正常：进度条 + "0 / 1.0M tokens 已用/上限/占比/消息条数/用户轮数" + 压缩按钮 |
| Drawer 压缩按钮请求链 | ✅ 网络捕获：`GET usage` → `POST compact` → `GET usage`（刷新） |
| 50 轮提醒 | ✅ 前端事件解析 + 提醒条分支编译通过；真实触发需 ≥50 轮会话数据（未构造） |

---

## 十一、AI 文档生成（2026-09-08）

> 背景：AI 对话中让 AI 直接生成二进制文件不可行。采用大厂通行方案——**LLM 只产出 Markdown/JSON 中间产物，后端渲染引擎统一生成 Word/Excel/PDF 文件**，落盘后以附件卡片形式展示在对话中，支持带鉴权下载。典型场景：让 AI 调研"许嵩值不值得在潮汕开演唱会"并产出调研报告文件。

### 11.1 P0/P1 已交付能力

| 能力 | 说明 |
|------|------|
| Word 生成 | `generateWordDocument(fileName, content)` — Markdown → DOCX（POI XWPF，支持标题/GFM 表格/列表/代码块/引用/加粗斜体行内代码） |
| Excel 生成 | `generateExcelDocument(fileName, sheetName, headers, rows)` — 结构化表格 → XLSX（POI，表头灰底加粗 + 冻结首行 + 自适应列宽） |
| PDF 生成 | `generatePdfDocument(fileName, content)` — Markdown → HTML（flexmark）→ PDF（openhtmltopdf，自动探测中文字体，Windows/Linux 单文件 ttf/otf） |
| 附件存储 | 落盘 `document.storage-dir`（默认 `./data/attachments`，按月分目录 + UUID 文件名），元数据入 `ai_td_chat_attachment` 表 |
| 附件下载 | `GET /ai-tdc/attachment/{id}/download` — 按 `user_id` 校验归属（防水平越权），带鉴权头下载 |
| 会话关联 | `ChatContextHolder`（ThreadLocal）在工具调用线程中传递 session/turn 上下文，附件与会话/轮次绑定 |
| 前端附件卡片 | AI 消息底部展示 Word(蓝)/Excel(绿)/PDF(红) 文件卡片 + 下载按钮（fetch blob 带 Authorization 头） |
| 调研报告技能 | `research-report` Skill 种子（`sql/research-report-skill.sql`），安装后注入"拆解-检索-验证-测算-成稿-交付文档"调研工作流提示词 |

### 11.2 新增接口与工具

| 类型 | 名称 | 说明 |
|------|------|------|
| @Tool | `generateWordDocument` | 生成 Word 并返回附件 ID/下载 URL（已加入 direct-mount-tools 白名单） |
| @Tool | `generateExcelDocument` | 生成 Excel 并返回附件信息 |
| @Tool | `generatePdfDocument` | 生成 PDF 并返回附件信息 |
| REST | `GET /ai-tdc/attachment/{id}/download` | 归属校验 + 文件流下载 |

### 11.3 涉及文件清单

**后端**（`ai-tdc-backend/src/main/java/com/aitdc/`）
- `config/DocumentProperties.java` — 配置（storage-dir/pdf-font-path/max-content-chars）
- `service/document/DocumentRenderService.java` — Markdown→DOCX / 表格→XLSX / Markdown→PDF 渲染核心
- `service/document/ChatAttachmentService.java` — 落盘 + 元数据入库 + 归属校验
- `mcp/tool/DocumentTools.java` — 3 个 @Tool 文档生成工具
- `controller/chat/AttachmentController.java` — 下载接口
- `model/ChatAttachment.java` + `mapper/ChatAttachmentMapper(.xml)` — 附件表实体与 Mapper
- `context/ChatContextHolder.java` — session/turn 上下文 ThreadLocal
- `runtime/chat/ToolCallbackEventWrapper.java` — 注入 Chat 上下文到工具线程
- `runtime/chat/ChatToolRegistry.java` — 注册 DocumentTools
- `resources/sql/attachment_upgrade.sql` — `ai_td_chat_attachment` 建表
- `resources/sql/research-report-skill.sql` — 调研报告技能种子
- `resources/nacos/ai-tdc-{test,prod}.yaml` — direct-mount-tools 白名单 + document 配置段

**前端**（`ai-tdc-frontend/src/`）
- `pages/chat/index.tsx` — `DocumentAttachmentCards` 附件卡片 + 从 toolCalls 提取附件信息
- `pages/chat/trace-utils.ts` — 文档工具中文友好名
- `pages/chat/chat.css` — 附件卡片样式

### 11.4 验证状态（2026-09-08）

| 项 | 结果 |
|----|------|
| 后端编译 | ✅ `mvn compile -DskipTests` BUILD SUCCESS |
| 前端 TypeScript | ✅ `npx tsc --noEmit` 通过 |
| 依赖修复 | ✅ flexmark 0.64.8（HtmlRenderer 在核心包）+ openhtmltopdf 1.1.85（io.github 社区版，PDFBox 3.x 兼容） |
| 建表/种子 SQL | ⚠️ 待用户在 ai_tdc (PostgreSQL) 执行 `attachment_upgrade.sql` + `research-report-skill.sql` |
| 端到端（对话→生成→下载） | ⚠️ 待运行态验证（需 Nacos 配置同步 + 执行上述 SQL 后） |

### 11.5 P2 未来规划（PPT 生成 + 在线预览）

> 以下为后续迭代方向，本期不实现。

**1. PPT 生成（generatePptDocument）**
- 技术选型：Apache POI XSLF（`poi-ooxml` 已引入，无新增依赖）生成 .pptx；每页 PPT = 标题 + 要点列表 + 表格/图片占位
- LLM 中间产物协议：结构化 JSON（`slides: [{title, bullets[], table?, notes?}]`），由 AI 按调研报告章节自动拆页；封面页/目录页/章节页/结尾页四种版式模板
- 大厂方案参考：Gamma/Microsoft Copilot 均为"大纲 JSON → 版式模板渲染"路线，禁止 LLM 直接排版
- 工作量预估：后端渲染器 + 版式模板约 2~3 天，工具注册/白名单/前端卡片复用现有链路（卡片 meta 加 pptx 标签即可）

**2. 附件在线预览（不下载直接看）**
- 方案 A（轻量）：前端集成 `docx-preview` + `xlsx`（SheetJS）+ `pdf.js`（pdfjs-dist）纯前端渲染，docx/xlsx/pdf 三类均可覆盖，无后端改动，仅新增预览 Drawer/Modal
- 方案 B（重）：后端 LibreOffice headless 转 PDF 统一预览（支持 pptx），需服务器安装 LibreOffice，部署成本高
- 建议优先方案 A，pptx 预览留待 PPT 生成落地后用 pptx-preview 或转 PDF 方案补齐
- 交互设计：附件卡片增加"预览"按钮 → 右侧 Drawer 展示（与现有上下文管理 Drawer 交互一致）

**3. 其他增强（远期）**
- 附件列表管理页：按会话/日期查看历史生成文件，支持删除（逻辑删除）
- 文档模板化：支持企业品牌模板（Logo/页眉页脚/配色），按文档类型选择模板
- 定时报告：结合 Skill 定时触发（如 netease-weekly-export），周期性生成报告文档并推送飞书
