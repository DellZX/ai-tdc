# 评测体系 Eval

> **板块定位**：给一个"以 LLM 为核心、输入输出都不确定"的系统建立可回归的质量基线——既评端到端回答质量，也单独评 RAG 检索质量，并接入 CI 强制卡回归。
> **关键源码目录**：`com/aitdc/eval`、`com/aitdc/cli/command/EvalCommand.java`、`src/main/resources/evals`
> **阅读难度**：★★☆

## 一、整体设计

### 1.1 为什么是"双轨"

LLM 应用的失败模式有两类，混在一起评会导致定位困难：

| 轨 | 服务 | 评什么 | 打分方式 | 失败时说明 |
|----|------|--------|---------|-----------|
| 端到端 | `EvalService` | 从用户消息到最终回答的整条链路 | 关键词覆盖率（`expectedKeywords`） | 可能是检索、提示词、模型任一环节 |
| 检索层 | `RagEvalService` | 只调 `RagService.retrieve`，**不调 LLM** | Recall@K / Precision@K / HitRate / MRR | 只可能是 chunk/embedding/索引问题 |

分开的收益：当端到端掉分时，先跑一遍 RAG 轨——如果检索指标没变，就能把锅从"召回"切换到"生成侧"（提示词、模型版本、工具），排查区间立刻缩小一半。`RagEvalService` 的类注释把这一互补关系写得很明确（[RagEvalService.java#L31-L48](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalService.java#L31-L48)）。

### 1.2 两个刻意设计的降级点

1. **`ObjectProvider` 延迟取 Bean**：`EvalService` 与 `RagEvalService` 都不直接注入 `ChatRuntimeExecutor` / `RagService`，而是注入 `ObjectProvider<T>`。原因在离线模式（`--offline` + `ai.tdc.eval.offline=true`）下这些 Bean 根本不会被装配（大量 autoconfiguration 被 exclude），构造期强注入会直接启动失败。改成 `getIfAvailable()` 后：拿不到 → 返回明确错误消息，而不是 NPE。
2. **离线模式用 `mockAnswer`**：不调用任何外部模型，直接用用例里预置的期望答案跑覆盖率校验，保证"同输入同输出"，适合余额不足 / 网络受限 / CI 环境。

## 二、核心流程

### 2.1 端到端评测（EvalService）

```
runDefaultSuite/runClasspathSuite/runSuite
  → loadClasspathSuite(resourcePath)  读成 EvalSuiteSource(name, lines)
  → loadCases(lines, limit)           逐行 readValue → List<EvalCase>
  → for each case: runCase(case, offline)
  → buildReport(suiteName, results)   汇总
  → writeReport(report)               落 evals/reports/<suite>-<ts>.json
```

`runCase` 的分支（[EvalService.java#L124-L144](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L124-L144)）：

- **offline=true** → `buildOfflineCaseResult`：取 `evalCase.mockAnswer()`；为空则返回 `passed=false`、`responseSource="mock"`、错误信息 `"Offline mode requires mockAnswer in suite case"`
- **在线** → `chatUserMessageService.buildUserMessage(message, kbIds)` 组装带 RAG 上下文的用户消息 → `chatRuntimeExecutor.execute(new ChatExecutionRequest(null,null,userMessage,List.of(),null,null,null,null,evalReplay()))`，即**用 `eval-replay` 预设**（禁工具/禁历史/禁 RAG）
- **异常** → `buildErrorCaseResult`：`passed=false`、coverage 0、`responseSource="runtime"`、错误信息兜底为异常类名

### 2.2 关键词覆盖率算法

[EvalService.java#L176-L206](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L176-L206)：

```java
String normalizedAnswer = answer.toLowerCase(Locale.ROOT);
for (String keyword : expectedKeywords) {
    if (!normalizedAnswer.contains(keyword.toLowerCase(Locale.ROOT))) {
        missingKeywords.add(keyword);
    }
}
double coverage = expectedKeywords.isEmpty() ? 1D
    : (double)(expectedKeywords.size() - missingKeywords.size()) / expectedKeywords.size();
```

要点：

- 双侧都 `toLowerCase(Locale.ROOT)`——避免土耳其语 `I/i` 之类区域敏感大小写导致的诡异不匹配
- 用 `contains` 而非分词/语义相似度：判断标准**完全确定、可复现**，是"回归检测"而非"质量评分"的好选择
- `passed = missingKeywords.isEmpty()`——覆盖率不是阈值判定，**只要有一个期望关键词缺失就算不通过**
- `expectedKeywords` 为空时 coverage 记为 `1D`（无期望即视为满足）

### 2.3 报告落盘与基线

- `writeReport` 用**相对路径** `Paths.get("evals", "reports")`，即相对于进程工作目录（实际为 `ai-tdc-backend`），与仓库里已存在的 `evals/reports/*.json` 对齐
- 文件名 = `sanitizeSuiteName(suiteName) + "-" + yyyyMMdd-HHmmss + ".json"`；`sanitizeSuiteName` 先剥扩展名再 `replaceAll("[^a-zA-Z0-9-_]+", "-")`
- `saveBaseline` 把本次报告**复制**成固定名基线（不带时间戳），目标是 `evals/baselines/`
- `compareReports(baseline, current)` 委托 `EvalReportComparator`，返回对比报告路径

### 2.4 报告对比（EvalReportComparator）

```
readReport(baseline) / readReport(current)
  → indexById(caseResults)        用 LinkedHashMap 按 id 建索引
  → unionKeys(baseline, current)  先基线后当前，保证输出稳定
  → 逐 id 计算 delta = currCoverage - baseCoverage → resolveStatus
  → 汇总 deltaCoverage / deltaPassRate / deltaLatencyMs
  → writeCompareReport → evals/reports/compare/<baseline>-compare-<ts>.json
```

五种状态与判定阈值 **0.05**（[EvalReportComparator.java#L173-L195](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalReportComparator.java#L173-L195)）：

| 状态 | 条件 |
|------|------|
| `added` | 基线无、当前有 |
| `removed` | 基线有、当前无 |
| `improvement` | `false→true`，或 `delta ≥ 0.05` |
| `regression` | `true→false`，或 `delta ≤ -0.05` |
| `unchanged` | 其他 |

注意判定顺序：**passed 的翻转优先于阈值**——`true→false` 无论覆盖率变化多小都算回归。

### 2.5 RAG 检索评测

```
runDefaultSuite / runClasspathSuite / runSuite
  → loadCases → for each: runCase
       ragServiceProvider.getIfAvailable()  // null → 返回明确失败结果
       topK = case.topK() > 0 ? case.topK() : 4
       ragService.retrieve(query, topK, kbIds)   // 不调 LLM
       extractRetrievedFileNames(result)          // 按距离升序去重
       计算四个指标
  → buildReport（各指标求平均后 round4）
  → writeReport
```

`extractRetrievedFileNames` 用 `LinkedHashSet` 按**首次出现**去重（[RagEvalService.java#L177-L191](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalService.java#L177-L191)）：同一个文件可能命中多个 chunk，去重后只保留**最靠前**的位置——这正是 MRR 需要的语义（"首个相关结果排第几"）。

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|------------------|------|
| `EvalService` 构造器 | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L47-L57) | 三个 `ObjectProvider`，支持离线降级 |
| `EvalService.loadCases` | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L110-L122) | jsonl 逐行 `readValue`，空行跳过，`limit` 早停 |
| `EvalService.runCase` | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L124-L144) | 离线/在线分流 + 异常兜底 |
| `EvalService.buildCaseResult` | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L176-L206) | 关键词覆盖率 + passed 判定 |
| `EvalService.buildReport` | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L242-L265) | 汇总 total/passed/avgCoverage/avgLatency |
| `EvalService.writeReport` | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L267-L279) | 相对路径落盘 + suite 名消毒 |
| `EvalService.saveBaseline` | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L298-L316) | 复制为固定名基线 |
| `EvalService.compareReports` | [EvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L338-L345) | 委托对比器 |
| `EvalReportComparator.compare` | [EvalReportComparator.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalReportComparator.java#L47-L105) | 按 id 对齐 + 并集输出 |
| `EvalReportComparator.resolveStatus` | [EvalReportComparator.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalReportComparator.java#L173-L195) | 五状态判定（阈值 0.05） |
| `RagEvalMetrics.recallAtK` | [RagEvalMetrics.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalMetrics.java#L31-L40) | 召回率 |
| `RagEvalMetrics.precisionAtK` | [RagEvalMetrics.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalMetrics.java#L49-L58) | 精确率 |
| `RagEvalMetrics.hitRate` | [RagEvalMetrics.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalMetrics.java#L67-L75) | 命中率 |
| `RagEvalMetrics.mrr` | [RagEvalMetrics.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalMetrics.java#L84-L97) | 倒数排名 |
| `RagEvalService.runCase` | [RagEvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalService.java#L126-L169) | 直调 `retrieve`，不调 LLM |
| `RagEvalService.extractRetrievedFileNames` | [RagEvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalService.java#L177-L191) | LinkedHashSet 去重保序 |
| `RagEvalService.round4` | [RagEvalService.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalService.java#L221-L223) | 指标保留 4 位小数 |
| `RagEvalReportComparator.resolveStatus` | [RagEvalReportComparator.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalReportComparator.java#L180-L196) | 五状态判定（阈值 0.1） |
| `EvalSuiteSource` | [EvalSuiteSource.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/support/EvalSuiteSource.java#L14-L15) | 用例集来源 record（`name` + `lines`），classpath/文件两种输入统一承载 |

## 四、数据模型 / 用例格式

### 4.1 用例（jsonl，一行一条）

`src/main/resources/evals/` 下 5 个文件（行数已核实）：

| 文件 | 条数 | 字段结构 | 用途 |
|------|------|---------|------|
| `golden.jsonl` | **25** | `id`、`message`、`kbIds`、`expectedKeywords`、`category`、`difficulty`、`mockAnswer` | 黄金用例集（端到端默认集） |
| `chat-smoke.jsonl` | **2** | `id`、`message`、`kbIds`、`expectedKeywords`、`mockAnswer` | 纯聊天冒烟，CI 首选 |
| `core-regression.jsonl` | **4** | 同上（含 RAG 用例） | 改 runtime/prompt 后回归 |
| `rag-recall.jsonl` | **12** | `id`、`query`、`kbIds`、`topK`、`expectedFileNames`、`expectedKeywordsInAnswer`、`category` | RAG 检索轨默认集 |
| `rag-smoke.jsonl` | **4** | `id`、`message`、`kbIds`、`expectedKeywords`、`mockAnswer` | 端到端形式的 RAG 冒烟 |

字段结构差异要点：

- 端到端（`EvalCase`）：以 `message` + `expectedKeywords` 为核心，`category`/`difficulty` 为**后加的扩展字段**，旧 suite 没有则反序列化为 `null`（保留了 5 字段兼容构造器，[EvalCase.java#L20-L26](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalCase.java#L20-L26)）
- 检索（`RagEvalCase`）：以 `query` + `expectedFileNames` 为核心，**没有 `mockAnswer`**（不跑 LLM），多出 `topK`；同样保留旧构造器
- `rag-smoke.jsonl` 名字虽含 rag，但用的是**端到端字段结构**（`message`/`expectedKeywords`），归类上属于端到端轨——别被文件名误导

`golden.jsonl` 的 `category` 取值实测为 `chat` / `rag` / `tool` / `edge-case`，`difficulty` 取 `easy` / `medium` / `hard`。

### 4.2 README 约定

[evals/README.md](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/evals/README.md) 约定：

- `kbIds=[1]` → 企业知识库 `enterprise-handbook.md`
- `kbIds=[2]` → 示例知识库 `knowledge-example.md`
- 这两个库由 `RagService` **启动时自动检查并初始化**；若本地库被人工改动，RAG 类 case 结果会随之变化（即 RAG 用例不保证跨环境可复现）

### 4.3 报告结构

端到端报告 JSON（[chat-smoke-20260817-173859.json](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/evals/reports/chat-smoke-20260817-173859.json) 实测）：

```json
{
  "suiteName": "chat-smoke.jsonl",
  "generatedAt": "2026-08-17T17:38:59.5013506",
  "totalCases": 2,
  "passedCases": 2,
  "averageCoverage": 1.0,
  "averageLatencyMs": 0.0,
  "results": [
    { "id": "greeting", "passed": true, "keywordCoverage": 1.0,
      "missingKeywords": [], "answer": "...", "responseSource": "mock",
      "errorMessage": null,
      "metrics": { "presetName": "offline-mock", "latencyMs": 0, "toolCallCount": 0 } }
  ]
}
```

> `metrics` 实际序列化含 9 个字段（[ChatExecutionMetrics.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatExecutionMetrics.java#L10-L42)）：`presetName`、`latencyMs`、`toolCallCount` 之外还有 `model`/`thinkingEnabled`/`finishReason`/`promptTokens`/`completionTokens`/`totalTokens`，离线 mock 场景下这些为 `null` 未被写出。

RAG 报告 JSON：顶层为 `suiteName` / `generatedAt` / `totalCases` / `averageRecallAtK` / `averageHitRate` / `averageMrr` / `averageLatencyMs` / `results[]`，`results` 项含 `id`、`query`、`retrievedFileNames`、`expectedFileNames`、`recallAtK`、`precisionAtK`、`hitRate`、`mrr`、`latencyMs`、`errorMessage`。

### 4.4 RAG 四指标公式（含边界）

| 指标 | 公式 | 空集合边界 |
|------|------|-----------|
| `recallAtK` | `\|retrieved ∩ expected\| / \|expected\|` | expected 空 → **1**；retrieved 空 → 0 |
| `precisionAtK` | `\|retrieved ∩ expected\| / \|retrieved\|` | retrieved 空 → **0**；expected 空 → **1** |
| `hitRate` | 命中 ≥1 条即 1，否则 0 | expected 空 → **1**；retrieved 空 → 0 |
| `mrr` | `1 / 首个相关结果位置`（1-based） | expected 空 → **1**；retrieved 空 → 0；未命中 → 0 |

相关性判定为**文件名精确匹配**（区分大小写，`expected.contains(retrieved.get(i))` / `retrieved::contains`），类注释也说明了这是当前基线，将来可扩展为 `startsWith`/`contains` 模糊匹配（[RagEvalMetrics.java#L16-L17](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalMetrics.java#L16-L17)）。

## 五、接口清单 / 命令清单

### 5.1 CLI：`EvalCommand` 的 7 个选项

[EvalCommand.java#L35-L54](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/EvalCommand.java#L35-L54)：

| 选项 | 类型 | 作用 |
|------|------|------|
| `-s, --suite` | String | classpath 用例集名（如 `golden`、`rag-smoke`），内部自动补 `.jsonl` 与 `evals/` 前缀 |
| `-f, --file` | Path | 文件系统 jsonl 路径 |
| `-l, --limit` | Integer | 只跑前 N 条 |
| `--offline` | boolean | 用 `mockAnswer` 代替真实模型调用 |
| `--baseline` | Path | 与基线报告对比 |
| `--save-baseline` | boolean | 把本次结果存为基线 |
| `--rag` | boolean | 切到 RAG 检索轨（默认 `rag-recall.jsonl`） |

**三级降级选择**（[EvalCommand.java#L93-L117](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/EvalCommand.java#L93-L117)）：

```
--rag ?
  ├─ --file   → ragEvalService.runSuite(file, limit)
  ├─ --suite  → ragEvalService.runClasspathSuite(normalize(suite), limit)
  ─ 默认     → ragEvalService.runDefaultSuite(limit)          // rag-recall.jsonl
: 
  ├─ --file   → evalService.runSuite(file, limit, offline)
  ├─ --suite  → evalService.runClasspathSuite(normalize(suite), limit, offline)
  ─ 默认     → evalService.runDefaultSuite(limit, offline)    // golden.jsonl（25 条）
```

`--rag` 与 `--baseline` / `--save-baseline` 会一起路由到 `RagEvalService`（[EvalCommand.java#L68-L87](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/EvalCommand.java#L68-L87)），即**一个命令同时覆盖两条轨**。

### 5.2 脚本：`run-eval.ps1`

[run-eval.ps1](file:///e:/workSpace/trae-solo/refact/ai-tdc/scripts/run-eval.ps1) 参数：`-Suite`、`-SuiteFile`、`-Limit`、`-Offline`、`-SkipPackage`。三段流程：

1. **环境锁定**：显式设置 `JAVA_HOME`（`.tools\jdk-25`）、`MAVEN_HOME`、`PATH`，避免会话里的 java/mvn 污染编译与运行结果
2. **独立子进程打包**：用一个新的 `powershell.exe -NoProfile` 执行 `mvn -DskipTests -Dmaven.compiler.encoding=UTF-8 package`（`-SkipPackage` 可跳过），保证跑的是最新代码
3. **`java -jar ... eval` 显式进入 CLI 模式**：参数含 `-Dspring.profiles.active=local` 与三个编码属性（`file/stdout/stderr.encoding=UTF-8`），第一个位置参数是 `eval`——这正是 [Application.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/Application.java#L54) 判定 CLI 模式的白名单命中点
4. **残留参数说明**：第 3 步的 `-Dspring.profiles.active=local` 是 Nacos 时代多 profile 的遗留参数——项目已脱离 Nacos、application.yml 无任何 profile，该参数现为无效残留（无害），可随下次脚本清理移除。

### 5.3 CI：`.github/workflows/eval.yml`

位置 [`ai-tdc/.github/workflows/eval.yml`](file:///e:/workSpace/trae-solo/refact/ai-tdc/.github/workflows/eval.yml)（**注意实际在 `ai-tdc/` 下，不在 `ai-tdc-backend/` 里**）。

| 项 | 内容 |
|----|------|
| 触发 | `pull_request` → `main`/`develop`；`push` → `main`；路径过滤为 `ai-tdc/ai-tdc-backend/**`（PR 触发额外包含 `.github/workflows/eval.yml` 自身） |
| 环境 | ubuntu-latest + Temurin JDK 25 + Maven 仓库缓存（key 取 `pom.xml` hash） |
| 构建 | `mvn -B -DskipTests compile` → `mvn -B -DskipTests package` |
| 评测 | ① `eval --suite chat-smoke --limit 5 --offline` ② `eval --suite golden --limit 5 --offline` |
| 基线对比 | 检查 `evals/baselines/golden-baseline.json` 是否存在，存在则加 `--baseline` 跑对比，否则跳过 |
| 产物 | `actions/upload-artifact@v4` 上传 `evals/reports/*.json`，保留 14 天，`if: always()` |

CI 只跑**离线 + limit 5**：既不需要模型密钥，也把耗时压到最低，定位是"关键用例别在 PR 阶段被改坏"的冒烟关卡。CI 命令同样带着 `-Dspring.profiles.active=local` 残留参数（同 §5.2 说明，无效但无害）。

## 六、值得学习的技术点

### ★ 1. `ObjectProvider` 解决"Bean 可能不存在"

`EvalService` / `RagEvalService` 都注入 `ObjectProvider<T>` 而不是 `T`，把"Bean 是否存在"从**启动期硬约束**变成**运行期软判断**。这是"同一份代码既要跑在线又要跑离线/裁剪环境"的标准解法，比 `@ConditionalOnProperty` 拆分两套实现更轻。

### ★ 2. `MISSING = -1D` 占位避免语义混淆

`RagEvalReportComparator` 在"用例缺失"时填 `-1D` 而不是 `0D`（[RagEvalReportComparator.java#L44-L45](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalReportComparator.java#L44-L45)）。原因：`0` 是"真实评测得 0 分"的合法值，用 `-1` 才能把"这条用例不存在"和"这条用例考砸了"区分开，否则人工看报告时极易误判。

### ★ 3. 两条轨的阈值为什么要不一样（0.05 vs 0.1）

| 轨 | 阈值 | 原因 |
|----|------|------|
| 端到端 | **0.05** | 覆盖率由确定性字符串包含计算，波动理应很小，需要更灵敏的报警 |
| 检索 | **0.1** | RAG 跑在 HNSW **近似**索引上，同样的 query 也可能有排名抖动；阈值太紧会天天误报 |

`RagEvalReportComparator` 的类注释把这一点写清楚了（[RagEvalReportComparator.java#L30-L32](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/RagEvalReportComparator.java#L30-L32)）。**阈值不是拍脑袋，而是由被测对象的确定性决定的**——这是很有启发的一点。

### ★ 4. 并集 + 稳定排序保证输出可比对

对比器用 `unionKeys` 取基线 ∪ 当前，并按 `LinkedHashMap` 插入序输出（先基线后当前），使"两次跑出的对比报告"在用例集合相同情况下结构稳定、diff 可读。`indexById` 用 `LinkedHashMap` 而非 `HashMap` 是同一目的。

### ★ 5. 用例格式向后兼容

`EvalCase`/`RagEvalCase` 都是 record，但都额外保留了一个"旧字段数"的构造器。新增 `category`/`difficulty`/`topK` 时不破坏历史 jsonl，Jackson 缺字段填 `null`。这是"用例集是长期资产"的一种务实态度。

## 七、已知问题 / 技术债 / 注意事项

1. **`EvalService.saveBaseline` 的基线命名有 bug（已核实）**
   [EvalService.java#L298-L316](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L298-L316) 用 `reportName.indexOf('-')`（**第一个**连字符）截取 suite 名，而注释里写的是 `chat-smoke-20260817-165317.json -> chat-smoke-baseline.json`。实际执行：
   - `chat-smoke-20260817-165317.json` → 第一个 `-` 在 `chat` 后 → 结果是 **`chat-baseline.json`**（丢掉 `smoke`）
   - `golden-20260817-165317.json` → 无前置连字符 → **`golden-baseline.json`**（符合预期，也是 CI 引用的名字）
   
   后果：多段 suite 名（`chat-smoke`、`core-regression`）的基线会**互相覆盖**（都落到 `<第一段>-baseline.json`），且与注释不符。对照组：`RagEvalService.saveBaseline` 用 `lastIndexOf` 回溯两段来剥离时间戳，逻辑是正确的 —— 端到端这一侧属于漏改。

2. **`EvalService.saveBaseline` 与 `RagEvalService.saveBaseline` 实现不一致**：前者按"第一个连字符"截断，后者按"最后两个连字符"回溯。同一套体系里两种命名推导方式，是潜在踩坑点。

3. **RAG 用例不可跨环境复现**：`kbIds=[1]/[2]` 依赖 `RagService` 启动时自动初始化的种子库；README 已明说"若本地库被人工改动，结果可能随之变化"。CI 里因此**没有**跑 RAG 轨（只跑 chat-smoke / golden）。

4. **关键词覆盖率不等于回答质量**：`contains` 匹配只能证明"关键词出现过"，无法判断语义正确性；`golden.jsonl` 里的 `mockAnswer` 是人工写的"标准答案"，其质量直接决定基线质量。

5. **`--suite` 传相对路径会拼错**：`normalizeSuiteName` 固定拼 `"evals/"` 前缀（[EvalCommand.java#L113-L117](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/cli/command/EvalCommand.java#L113-L117)），因此 `-s golden`/`-s evals/golden.jsonl` 两种写法结果不同（后者会变成 `evals/evals/golden.jsonl`）。文档/CI 统一用短名可规避。

6. **报告默认落在进程工作目录**：`Paths.get("evals","reports")` 是相对路径，从 `ai-tdc/` 目录启动 Java 会把报告写到 `ai-tdc/evals/reports`，与仓库约定的 `ai-tdc-backend/evals/reports` 不同。`run-eval.ps1` 通过 `Push-Location $BackendDir` 规避了这点，手工敲 `java -jar` 时容易踩。

7. **`evals/baselines/` 当前不存在**：仓库里只有 `evals/reports/`（19 个历史报告，其中 3 个 `eval-report-*.json` 是早期未指定 suite 名时生成的）。因此 CI 的"Compare with baseline"步骤目前必然走 `else` 分支跳过——要真正启用回归卡口，需要先跑一次 `--save-baseline` 并把基线提交进仓库。

8. **`mockAnswer` 缺失时用例会被判失败**：离线模式下没有 `mockAnswer` 的 case 直接 `passed=false`（[EvalService.java#L146-L159](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/eval/EvalService.java#L146-L159)）。`golden.jsonl` 当前 25 条**全部带 `mockAnswer`**，所以离线可用；新增用例时若忘了补 `mockAnswer`，会以"失败"形式暴露，而不是静默跳过。