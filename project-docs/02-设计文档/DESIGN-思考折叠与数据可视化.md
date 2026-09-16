# 设计文档：AI 回复「思考过程折叠」与「数据可视化确定化」

> 状态：待评审　|　日期：2026-09-07　|　范围：ai-tdc 前后端
> 背景问题：(1) AI 查询到数据后只输出纯文字，未渲染图表/表格；(2) AI 输出大量"思考过程"日记混入正文，用户只想看结论。

---

## 0. 结论先行

1. **数据可视化**：前端渲染能力**已完整存在**，问题是**触发不可靠**（prompt 弱指令 + 规则自相冲突），不是"不会画"。根治方式 = **后端按本轮任务类型，把"必须用图表"的指令动态注入到发给模型的消息里**，让可视化成为确定性行为，而非靠模型自觉。
2. **思考过程折叠**：前端**没有任何分离边界**，所有文本混在一起渲染，无从折叠。方案 = **后端约定结构化标记包裹思考独白 + 前端识别后套用与"工具调用链"同款的折叠组件**（默认收起，可展开），纯文字发散部分再由启发式兜底折叠。
3. **两者前端改动是同一处**：都落在 `ChatMarkdown` 解析与消息渲染层，可一次落地。

---

## 1. 现状诊断（代码级）

### 前端渲染链路（能力已具备）
| 组件 | 路径 | 作用 |
|------|------|------|
| `ChatMarkdown` | `ai-tdc-frontend/src/components/ChatMarkdown/index.tsx` | react-markdown + GFM + 代码块分流 |
| `BlockCode` 分发 | 同上 `index.tsx:58-89` | 按围栏语言 → echarts / html-preview / mermaid / 普通代码块 |
| `ChatEChart` | `.../ChatMarkdown/ChatEChart.tsx` | 渲染 ````echarts```` 的 JSON option |
| `ChatMermaid` | `.../ChatMarkdown/ChatMermaid.tsx` | 渲染 ````mermaid```` 结构图 |
| `ChatHtmlPreview` | `.../ChatMarkdown/ChatHtmlPreview.tsx` | 渲染 ````html-preview```` |
| 消息挂载 | `pages/chat/index.tsx:816-852` | `messageRender` 用 `ChatMarkdown` 渲染 AI 内容 |
| 工具链折叠 | `pages/chat/index.tsx:102-183` | `ToolCallChain`：整体折叠 + 单工具折叠（**可复用的折叠样式/交互**） |

### 后端链路
| 文件 | 作用 |
|------|------|
| `runtime/chat/ChatSystemPromptService.java` | 系统提示词。「输出格式规范」要求 echarts/mermaid/html-preview；「深度思考输出收敛规则」仅软约束 |
| `service/chat/ChatApplicationService.java` | 流式主链路，`subscribeStream` 逐 chunk 下发，`reasoning_content` 未单独处理 |
| 前端 `services/chat.ts` | `parseStreamEvent` 只分 `text / tool_call / error / conversation_too_long`，无"思考/数据块"事件类型 |

### 根因归纳
1. **规则冲突**：prompt 一边说"自然语言总结、先给结论"（强），一边说"优先用图表"（弱），模型倾向文字。
2. **弱指令**："优先"不是"必须"，且图表指令埋在超长 system prompt，模型易忽略。
3. **无分离边界**：思考独白与正文同流输出，前端无类型可区分，无可折叠边界。

---

## 2. 方案：思考过程折叠

### 2.1 后端：约定标记 + 注入约束
- 在 `ChatSystemPromptService.buildSystemPrompt` 的「深度思考输出收敛规则」一节，把"禁止输出思考日记"升级为**结构性约定**：
  - 凡属于推理、自我复查、"让我想想"、"我先确认"等过程性独白，必须写入一个**隐藏标记块**，标记方案见下；正文只放结论。
- 标记语法（二选一，落地时定）：
  - 方案 A：`【思考开始】...【思考结束】`，文本型标记，对任何模型都原生可输出。
  - 方案 B：`<thinking>...</thinking>`，XML 型标记，DeepSeek 系更习惯。
  - 推荐 **B（`<thinking>`）**，与主流模型/Agent 生态对齐，且便于前端流式正则捕获。
- **兜底**：即使模型未输出标记，满足下列启发式条件时前端也折叠：
  - 消息开头存在**连续无 markdown 结构（无标题/#/表格/代码块）的超长段落**（如 > 200 字且无换行层）→ 视为思考/独白，折叠。

### 2.2 前端：新增 `<ThinkingBlock>` 折叠组件
- 新建 `components/ChatMarkdown/ThinkingBlock.tsx`，交互与 `ToolCallChain` 一致：
  - 默认**收起**，显示一行摘要（如"已展示思考过程，点击展开"）；
  - 点击展开完整思考文本；
  - 复用现有折叠样式类（`tool-chain-*`）或新增等价的 `.thinking-*`。
- 接入点：`ChatMarkdown` 渲染前先做一次"思考块切分"，把 `<thinking>...</thinking>` 从正文中抽出来单独渲染为折叠块，正文保留非标记内容。

### 2.3 落点清单
| 层 | 文件 | 改动 |
|----|------|------|
| 后端 | `ChatSystemPromptService.java` | 收敛规则改为"思考必须入标记块，正文只给结论" |
| 前端 | `components/ChatMarkdown/ThinkingBlock.tsx` | **新增**折叠组件 |
| 前端 | `components/ChatMarkdown/index.tsx` | 渲染前切分 thinking 块；正文外拆分 |
| 前端 | `pages/chat/chat.css` | 折叠块样式（可与工具链统一） |

---

## 3. 方案：数据可视化确定化

### 3.1 后端：按本轮任务类型动态注入"可视化指令"（核心）
不依赖模型从长 prompt 自觉，而是在**请求真正发给模型前**，根据本轮的上下文决定是否注入一条强指令。触发信号：
- 本轮发生了**工具调用且返回了结构化数据**（趋势/对比/占比类），或
- 用户问题含"播放量/同比/环比/趋势/对比/份额/榜单/分布"等数据关键词。

注入方式（在 `ChatApplicationService` 组装 user 消息时拼接一段 `\n\n【可视化要求】...`）：
> 你刚才通过工具拿到了结构化数据。若数据属于【随时间变化】→ 必须用 ````echarts```` 的 line 图；【多对象对比】→ bar 图；【占比构成】→ pie 图；同时保留一份精简的 GFM 表格和一行结论。禁止只用纯文字堆数值。

这样"该用图表"的指令出现在**本轮最靠近数据的位置**，触发率远高于埋在 system prompt。

### 3.2 后端：澄清 prompt 规则冲突
`ChatSystemPromptService.java:92-100` 措辞升级：
- "优先用数据图表" → "**数据类回答必须输出对应的 echarts 图表**"；
- 弱化"纯文字总结/先给结论"与图表要求的冲突：明确"图表 + 一行结论"为数据类回答的标准板式。

### 3.3 前端：图表组件增强（非必需，可选）
- `ChatEChart` 已有 `baseOption` 兜底（透明底/自适应/axis tooltip），渲染稳健；
- 可选：当 `echarts` code block 解析失败时，前端把其中嵌的 GFM 表格降级渲染为表格，保证"数据不丢失、样式不白屏"。

### 3.4 落点清单
| 层 | 文件 | 改动 |
|----|------|------|
| 后端 | `ChatSystemPromptService.java` | 图表从"优先"改"必须"；澄清与"纯文字/先给结论"的板式关系 |
| 后端 | `service/chat/ChatApplicationService.java` | 本轮动态注入「可视化要求」（依据工具返回/关键词） |
| 前端（可选） | `components/ChatMarkdown/ChatEChart.tsx` | echarts 解析失败时降级表格兜底 |

---

## 4. 兼容与兜底
- **标记缺省**：模型未写 `<thinking>` → 启发式折叠（长无结构段落）。
- **图表解析失败**：`BlockCode` 已回退普通代码块（`index.tsx:69`），不丢内容；可选再降级表格。
- **历史消息**：历史回放的 `content` 可能已含未折叠文本，新增折叠只对**新会话/新回复**生效，不回溯。
- **模型差异**：动态注入的「可视化要求」对所有模型都生效，不依赖特定模型的格式偏好。

---

## 5. 验证方案
1. 构造一次"版权 KPI 业务线月度"类查询 → 确认 AI 输出 ````echarts```` line 图 + 表格 + 一行结论，而非纯文字。
2. 开启"深度思考"提问 → 确认思考独白被折叠，正文只显示结论。
3. 边界用例：数据为空 / echarts 解析失败 → 确认降级正常，内容不丢、无白屏。
4. 回归：历史消息、流式中断（取消）、错误提示均不受影响。

---

## 6. 待你确认的决策点
1. 思考标记用 `<thinking>`（推荐）还是 `【思考开始】/【思考结束】`？
2. 动态注入的「可视化要求」是否接受"发生后端每轮判断注入"的开销（很小，仅拼接字符串）？
3. 是否需要「历史消息不回溯」的限制？还是希望历史里已生成的纯文字数据回复也补渲染？