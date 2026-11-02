# AI-TDC Eval Suites

当前评测集先按 P0 目标保持轻量，优先覆盖两类基线：

- `chat-smoke.jsonl`：纯聊天基础能力，适合快速冒烟
- `rag-smoke.jsonl`：种子知识库问答，适合验证 RAG 基线
- `core-regression.jsonl`：混合回归集，适合改 runtime / prompt 后做一次回归
- `incident-regression.jsonl`：事故回归集，mockAnswer 为真实事故输出形态（expectGuardHit=true，防线命中任一信号才算通过），改防线代码后必跑：`eval --suite incident-regression --offline`
- `export-contract.jsonl`：导出契约在线验收集（2026-10-27 事故 12ad3134 正向回归），case 带 `preset=chat-standard` 走真实工具链路（动态工具 + exportData 服务端导出），需带有效 token：`eval --suite export-contract --token <center-data Bearer token>`；判定为关键词覆盖 + 伪调用检测，验证大列表导出走"查询→预览→exportData 导出"契约而非翻页手拼
- `main-model-compat.jsonl`：主模型兼容性验收集（2026-10-30 主模型切 ZHIPU/GLM-5.3-Flash 回归）。前 3 条 `eval-replay` 纯模型链路（免 token，带 mockAnswer 可离线冒烟）；后 3 条 `chat-standard` 真实工具链路（需 token），验证 GLM-5.3-Flash 的 Function Calling 能稳定触发静态/动态工具与 exportData 导出契约，报告 `metrics.toolCallCount` 应大于 0：`eval --suite main-model-compat --token <center-data Bearer token>`

每条 case 可选携带 `mockAnswer`，用于离线回归模式：

- CLI：`eval --suite rag-smoke --offline`
- 脚本：`.\scripts\run-eval.ps1 -Suite rag-smoke -Offline`

离线模式会直接使用 `mockAnswer` 做关键词覆盖率校验，不调用外部模型，适合余额不足或需要稳定回归基线时使用。

## 约定

- `kbIds=[1]` 对应企业知识库 `enterprise-handbook.md`
- `kbIds=[2]` 对应示例知识库 `knowledge-example.md`

这两个知识库由 `RagService` 在启动时自动检查并初始化；如果本地库已被人工改动，RAG 类 case 的结果可能随之变化。
