# Skill 生态系统

> **板块定位**：Skill 是"可被 AI 动态调用的能力插件"——用户通过 ZIP 包上传一份带 `SKILL.md` 的说明书，在对话中用 `@技能名` 唤起，模型即按该技能的步骤执行任务，而不是走默认通用流程。
> **关键源码目录**：`com/aitdc/service/SkillService.java`、`com/aitdc/service/SkillPackageService.java`、`com/aitdc/controller/skill`、`com/aitdc/mcp/tool/SkillTools.java`、`com/aitdc/runtime/chat/ChatRuntimeExecutor.java`
> **阅读难度**：★★☆

---

## 一、整体设计

Skill 生态对齐 **Anthropic Agent Skills Specification**：ZIP 包根目录必须含全大写 `SKILL.md`，文件头部用 YAML frontmatter 声明元信息（`name / description / version / author / tags / overview / example / system_prompt`），可选 `scripts/`、`references/`、`assets/` 子目录（[SkillPackageService.java:37-L51](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L34-L51)）。

四条能力入口：

| 入口 | 载体 | 消费方 |
|------|------|--------|
| 技能市场 REST | [SkillController](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/skill/SkillController.java#L41-L53) 13 个接口 | 前端技能市场页 |
| AI 工具 | [SkillTools](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SkillTools.java#L17-L72) 的 `findSkills` / `installSkill` | 对话中的模型（自主搜索并安装技能） |
| 显式唤起 | `@技能名` | 用户在消息里直接点名技能 |
| 草稿审核 | [ReflectionController](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/reflection/ReflectionController.java#L74-L97) `/skill-drafts/*` | AI 自省自动生成草稿 → 人工发布 |

设计主线：

1. **技能是数据不是代码**：技能包被解压成一行行记录存进 PostgreSQL（`ai_td_skill` + `ai_td_skill_file`），唤起时把 Markdown 正文注入 SystemMessage，不需要重新部署。
2. **唤起必须显式且已安装**：`@技能名` 只在"当前用户已安装集合"内匹配，未安装的技能名静默不注入（[ChatRuntimeExecutor L176-L183](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L176-L183)）。
3. **上传是攻击面**：ZIP 是典型的不可信输入，四重体积限制 + 路径穿越检查是当前的硬约束；扩展名白名单虽在类注释中列出，但实际未做拦截（见第七节第 11 条）。

---

## 二、核心流程

### 2.1 ZIP 上传：四段式解析

`doParse` 只做编排，三个阶段各自独立成方法（符合后端架构规范"四段分层"要求）：

```
processUpload(file, ownerId, ownerName)                       ← @Transactional
  ├─ validateZipFile      压缩包 ≤10MB、后缀 .zip、非空
  ├─ doParse(zipBytes)
  │    ├─ 阶段1 unzipEntries        解压 + 安全校验 → List<ParsedFile>
  │    ├─ 阶段2 locateEntryFile     定位 SKILL.md（全大写）
  │    ─ 阶段3 parseFrontmatterToPackage
  │            frontmatter → 正文 → catalog（从 ## 标题提炼）→ files → name 兜底
  ├─ selectByNameAndOwner 同 owner 下 name 唯一性校验
  ├─ buildSkillFromPackage → insertSkill
  ├─ 逐条组装 SkillFile → batchInsert
  └─ updateSkillPackageInfo（version / size_bytes / file_count / skill_type）
```

**四重体积限制**（[SkillPackageService.java:57-L70](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L57-L70)）：

| 限制 | 阈值 | 校验点 |
|------|------|--------|
| 压缩包大小 | ≤ 10MB | `validateZipFile`（解压前） |
| 解压后总大小 | ≤ 50MB | `unzipEntries` 累计 |
| 文件数量 | ≤ 100 | `unzipEntries` 计数 |
| 单文件大小 | ≤ 1MB | `readEntryContent` 边读边判 |

**路径穿越检查**：`name.contains("..") || name.startsWith("/") || name.startsWith("\\")` 直接拒绝（[L280-L284](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L280-L284)）。

**扩展名白名单**（9 种）：`md / txt / json / yaml / yml / py / js / ts / sh`。注意它**当前只用于决定是否填充 `contentText`，并不拒绝压缩包内的未知扩展名文件**（详见第七节第 11 条）。

**技能类型分类**（[classifySkillType L480-L493](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L480-L493)）：有 py/js/ts/sh → `WITH_SCRIPTS`；否则路径含 `assets/` → `WITH_ASSETS`；否则 `MARKDOWN_ONLY`。

**文件双存**：`content byte[]`（bytea，原始字节，下载时原样还原）+ `contentText`（text，供全文检索）。构建逻辑见 [buildParsedFile L382-L400](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L382-L400)。

### 2.2 YAML frontmatter 字段与落库映射

解析分两步：先用 `^---\s*\n(.*?)\n---\s*\n(.*)$`（DOTALL）把文件切成 frontmatter 与正文两段，再用 `^([a-zA-Z_][a-zA-Z0-9_]*)\s*:\s*(.*)$` 逐行取 key/value（[parseFrontmatter L402-L424](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L402-L424)）。

| frontmatter key | `ParsedPackage` 字段 | 落库列 | 缺省处理 |
|-----------------|---------------------|--------|---------|
| `name` | `name` | `ai_td_skill.name` | 缺失 → 用 ZIP 顶层目录名兜底；仍为空则抛异常 |
| `description` | `description` | `description` | 缺失 → 落 `""` |
| `version` | `version` | `version` | 缺失 → `"1.0.0"` |
| `author` | `author` | `author` | 缺失 → 上传者用户名（[processUpload L125-L127](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L125-L127)） |
| `tags` | `tags` | `tags` | 原样字符串（逗号分隔，不做拆分） |
| `overview` | `overview` | `overview` | 缺失 → 回退为 `description` |
| `example` | `example` | `example` | 缺失 → null |
| `system_prompt` | `systemPrompt` | `system_prompt` | 缺失 → null |

`catalog` 不来自 frontmatter，而是从正文的 `#` / `##` 标题**自动提炼**（[buildCatalogFromMarkdown L436-L457](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L436-L457)）：每个标题生成 `{"title": 标题文本, "description": ""}`，序列化为 JSON 数组；序列化失败兜底 `"[]"`。

其余默认值在 [buildSkillFromPackage L460-L477](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L460-L477) 一次设完：`isPublic=1` / `isDeleted=0` / `feishuEnabled=0` / `downloads=0`——**ZIP 上传的技能没有"私有/草稿"概念，一上传就是公开的**。注意这里是**直接调 `skillMapper.insertSkill`**（[processUpload L128](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L128)），绕过了 `SkillService.createSkill` 的状态兜底，因此 `status` 为 null——这一点有风险，详见第七节第 13 条。

### 2.3 `@技能名` 显式唤起全链路

```
① 前端/悬浮球
     POST /ai-tdc/chat  body: { message, skill?"@xxx" }
     校验：ChatRequest.skill  @Pattern("^$|^@?[A-Za-z0-9_\-]{1,100}$")   ← 防注入
② ChatApplicationService.resolveSkillMention(request)
     优先取 request.skill()；为空则从消息末尾正则提取
     正则： (?:^|\s)@([A-Za-z0-9_\-]+)\s*$
③ → ChatExecutionRequest.skill
④ ChatRuntimeExecutor.buildMessages(...)
     ├─ SystemMessage(通用 system prompt + 页面上下文/方法论)
     ├─ SystemMessage(历史摘要)
     ├─ 历史 user/assistant 消息
     ├─ buildSkillContext(userId, skill) → 命中则 add(new SystemMessage(ctx))
     └─ UserMessage(用户输入)
⑤ buildSkillContext：
     未传 / 未安装 → 返回 null（不注入，不报错）
     命中 → recordSkillUse(skillId) 使用统计 +1
          注入内容 = 强指令 + "--- 技能说明开始 ---" + SKILL.md content + "--- 技能说明结束 ---"
                    + 可选 "技能使用示例：{example}"
```

注入文案原文（[ChatRuntimeExecutor L188-L199](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L188-L199)）：

> 用户显式调用了技能「{name}」，你必须严格按照该技能（SKILL.md）的能力与步骤来执行当前任务，不再按默认通用流程回答。

注意它是**独立的 SystemMessage**（不是拼进通用 prompt，也不是拼进 UserMessage），位置在历史消息之后、当前用户消息之前。

### 2.4 搜索：`pg_trgm` 让全模糊搜索走索引

`searchPublic` 用 `ILIKE CONCAT('%', ?, '%')` 三字段 OR 匹配，同时依赖 trigram GIN 索引：`name ILIKE ... ESCAPE '\'`（[SkillMapper.xml L81-L95](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L81-L95)）。

安全侧：`%` `_` `\` 由 `escapeLikePattern` 转义，**顺序必须先转义反斜杠再转义通配符**（[SkillService L107-L115](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L107-L115)），否则用户输入的 `\` 会把后续转义字符二次解释。

空关键词时退化为"下载量 Top10"（[searchPublic L91-L98](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L91-L98)）。

### 2.5 草稿状态机

```
        ┌──────────── publish ────────────► published
draft ──┤
        └──────────── reject ─────────────► rejected
```

三条 SQL 层约束（[SkillMapper.xml L161-L168](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L161-L168)）：`WHERE id = ? AND status = 'draft' AND is_deleted = 0`——即使并发重复点击，"已流转"的第二次操作也影响 0 行，`publishDraft` 返回 false，Controller 回"草稿不存在或状态已流转"。

---

## 三、核心类与关键方法

| 类.方法 | 位置（文件:行号） | 职责 |
|---------|------------------|------|
| `SkillService.listPublicSkills` | [SkillService.java:39-41](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L39-L41) | 技能市场列表（三重过滤：`is_public=1 AND is_deleted=0 AND status='published'`） |
| `SkillService.installSkill` | [L47-58](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L47-L58) | 先查安装记录防重，再插记录 + `incrementDownloads` |
| `SkillService.uninstallSkill` | [L117-126](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L117-L126) | `@Transactional` 内删除安装记录 + `decrementDownloads` |
| `SkillService.resolveInstalledSkillByName` | [L73-89](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L73-L89) | `@技能名` 解析：兼容可选 `@` 前缀、名称大小写不敏感、**仅在已安装集合内匹配** |
| `SkillService.escapeLikePattern` | [L107-115](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L107-L115) | 转义 `\` `%` `_`（顺序敏感） |
| `SkillService.createSkill` | [L128-144](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L128-L144) | 设置默认值；`status == null` 时兜底为 `published`（见第七节风险） |
| `SkillService.publishDraft` / `rejectDraft` | [L159-166](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L159-L166) | 状态流转，返回值 = 影响行数是否 >0 |
| `SkillService.recordSkillUse` | [L169-171](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L169-L171) | `@技能` 命中计数回流 |
| `SkillService.toSkillDto` / `toFileDto` | [L217-256](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L217-L256) | 实体 → snake_case Map；tags 拆分、catalog JSON 解析（解析失败返回空列表不抛异常） |
| `SkillPackageService.processUpload` | [SkillPackageService.java:111-163](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L111-L163) | 完整上传事务：解析 → 查重 → 建 Skill → 批量插文件 → 回填包信息 |
| `SkillPackageService.doParse` | [L237-251](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L237-L251) | 四段式编排（解压 → 定位入口 → 解析 frontmatter） |
| `SkillPackageService.unzipEntries` | [L264-302](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L264-L302) | 遍历条目、跳目录、三项安全校验、标记 `isEntry` |
| `SkillPackageService.readEntryContent` | [L307-318](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L307-L318) | 流式读单条目，超 1MB 立即中断（不等读完） |
| `SkillPackageService.parseFrontmatterToPackage` | [L356-379](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L356-L379) | 一次性组装 `ParsedPackage` 全部字段；缺 name 用根目录名兜底 |
| `SkillPackageService.buildSkillPackageDownload` | [L189-213](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L189-L213) | 用 `ZipOutputStream` 重新打包，文件名 `{name}-v{version}.zip` |
| `SkillTools.findSkills` | [SkillTools.java:28-53](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SkillTools.java#L28-L53) | 搜索 + 末尾追加"使用说明：找到后调用 installSkill 传入技能ID" |
| `SkillTools.installSkill` | [L55-72](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SkillTools.java#L55-L72) | userId 取自 `AuthContextHolder`；三态中文文案（请先登录 / 技能不存在 / 已安装过） |
| `ChatRuntimeExecutor.buildSkillContext` | [ChatRuntimeExecutor.java:176-200](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/runtime/chat/ChatRuntimeExecutor.java#L176-L200) | 技能上下文组装与注入 |
| `ChatApplicationService.resolveSkillMention` | [ChatApplicationService.java:263-277](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/chat/ChatApplicationService.java#L263-L277) | 字段优先、消息末尾正则兜底 |

### 3.1 `SkillTools` 为什么读 `AuthContextHolder`

`SkillTools` 是 **MCP 工具**，运行在 `ToolCallbackEventWrapper` 的 ForkJoinPool 执行线程上，拿不到 `SecurityContextHolder`（那是 HTTP 请求线程的）。因此它读的是包装器在执行线程内重新注入的 `AuthContextHolder.getUserId()`（[SkillTools L58](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SkillTools.java#L58)）。对照 `SkillController.install` 走的是 `currentUserService.getCurrentUserId()` ——两条路径的认证来源必须保持一致，改动时不能只改一处。

### 3.2 `ParsedFile` / `ParsedPackage` 不是内部类

两个 ZIP 解析中转对象放在 `com.aitdc.service.support.dto`（[ParsedFile.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/support/dto/ParsedFile.java#L11-L23)、[ParsedPackage.java](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/support/dto/ParsedPackage.java#L14-L37)），字段用 public 直访以匹配"临时数据装载"流程。这与项目 L0 第 27 条"禁止类中类"一致——`SkillPackageService` 里没有任何 `static class`。

### 3.3 `SkillController` 的校验与两条上传路径

类上带 `@Validated`，入参校验全部走注解（[SkillController L38-L41](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/skill/SkillController.java#L38-L41)）：

| 参数 | 校验 | 位置 |
|------|------|------|
| 路径 `id` | `@Positive @PathVariable Long id` | 详情/安装/卸载/删除/文件/下载 |
| `search.keyword` | `@Size(max = 100)`，可选 | [L67-L69](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/skill/SkillController.java#L67-L69) |
| `file` | `@NotNull(message = "file不能为空") MultipartFile` | 两个上传接口 |
| `SkillDTO` | `@Valid @RequestBody` | 手工创建 |

未登录的处理是**逐接口显式判空**（`currentUserService.getCurrentUserId()`），而非全局拦截：安装/卸载/创建/上传返回 `code=401`，`/installed` 则**返回空列表不报错**（[L164-L172](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/skill/SkillController.java#L164-L172)），保证悬浮球在未登录态也能正常渲染。

两条上传路径的分工：

| 接口 | 服务方法 | 事务 | 用途 |
|------|---------|------|------|
| `POST /upload-by-package` | [processUpload L111-L163](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L111-L163) | `@Transactional` | 解析 + 唯一性校验 + 入库 + 回填包信息 |
| `POST /parse-package` | [parseSkillPackage L97-L101](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L97-L101) | 无 | 只解析元信息不入库，供前端上传前预览确认 |

两者共用同一套解析与安全校验（`validateZipFile` + `doParse`），差异只在后半段是否落库。异常被 Controller 分别映射成 `400`（`IllegalArgumentException`，业务/校验类）与 `500`（`IOException` / 其他）。

---

## 四、数据模型与表结构

### 4.1 `ai_td_skill`（技能元数据）

| 列 | 类型 | 说明 |
|----|------|------|
| `id` | BIGSERIAL PK | |
| `name` | VARCHAR(255) NOT NULL **UNIQUE** | 技能名唯一约束（自省草稿查重依赖它） |
| `description` / `overview` / `content` / `example` | TEXT | 描述、简介、Markdown 正文、使用示例 |
| `author` / `tags` | VARCHAR | 作者、逗号分隔标签 |
| `downloads` | INTEGER DEFAULT 0 | 安装次数 |
| `system_prompt` | TEXT | 技能独立提示词 |
| `catalog` | TEXT | 目录 JSON 数组 |
| `is_public` / `is_deleted` / `feishu_enabled` | SMALLINT | 三重过滤位 |
| `version` / `size_bytes` / `file_count` / `skill_type` | — | 压缩包升级新增（[skill_file_upgrade.sql L9-L17](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/skill_file_upgrade.sql#L9-L17)） |
| `status` | VARCHAR(20) DEFAULT 'published' | `draft` / `published` / `rejected`（[reflection_upgrade.sql L13-L19](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/reflection_upgrade.sql#L13-L19)） |
| `use_count` | INTEGER DEFAULT 0 | `@技能` 调用次数 |
| `owner_id` / `created_at` / `updated_at` | — | 归属与审计 |

索引：`idx_skill_is_public (is_public, is_deleted, downloads DESC)`、`idx_skill_status (status, is_deleted, created_at DESC)`、三个 GIN trigram 索引。

### 4.2 `ai_td_skill_file`（压缩包内文件）

| 列 | 说明 |
|----|------|
| `skill_id` | 外键 → `ai_td_skill(id)` ON DELETE CASCADE |
| `relative_path` / `file_name` / `file_ext` | 路径、文件名、扩展名 |
| `content` | BYTEA 原始字节（下载还原用） |
| `content_text` | TEXT 纯文本（检索用） |
| `file_size` / `is_entry` | 大小、是否 SKILL.md 入口 |

索引：`idx_skill_file_skill_id (skill_id)`、`idx_skill_file_entry (skill_id, is_entry)`。

### 4.3 `ai_td_skill_install`（安装记录）

`skill_id` + `user_id` 有 **UNIQUE 约束**——这是防重复安装的最后一道兜底（Service 层先查后插，并发下靠唯一索引兜住）。

### 4.4 关键 SQL 一览

| SQL | 位置 | 要点 |
|-----|------|------|
| `selectAllPublic` | [SkillMapper.xml L39-L46](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L39-L46) | 三重过滤；`ORDER BY downloads DESC, id ASC`（id 作稳定分页 tiebreaker） |
| `searchPublic` | [L81-L95](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L81-L95) | `ILIKE ... ESCAPE '\'`，`LIMIT 20` |
| `decrementDownloads` | [L63-L69](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L63-L69) | `GREATEST(downloads - 1, 0)` 防负 |
| `updateStatus` | [L161-L168](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L161-L168) | `WHERE ... AND status = 'draft'` 状态机兜底 |
| `selectInstalledByUserId` | [SkillInstallMapper.xml L63-L74](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillInstallMapper.xml#L63-L74) | `INNER JOIN ai_td_skill` 回填完整技能信息 |
| `softDeleteSkill` | [SkillMapper.xml L108-L115](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L108-L115) | `WHERE id=? AND owner_id=?` 自带越权防护 |

### 4.5 迁移脚本

| 脚本 | 内容 |
|------|------|
| [skill_tables.sql](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/skill_tables.sql#L12-L66) | 建 `ai_td_skill` + `ai_td_skill_install`，含 5 条种子数据 |
| [skill_file_upgrade.sql](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/skill_file_upgrade.sql#L20-L34) | 新增 `ai_td_skill_file` + 4 个包信息列 |
| [reflection_upgrade.sql](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/reflection_upgrade.sql#L13-L19) | 新增 `status` / `use_count` 列与 `idx_skill_status` |
| [V20260817__skill_trgm_gin_index.sql](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/db/migration/V20260817__skill_trgm_gin_index.sql#L12-L18) | `CREATE EXTENSION pg_trgm` + 3 个 GIN trigram 索引 |

### 4.6 表关系、索引与删除语义

```
ai_td_skill (1) ──< ai_td_skill_file     ON DELETE CASCADE
ai_td_skill (1) ──< ai_td_skill_install  REFERENCES，无 CASCADE + UNIQUE(skill_id, user_id)
```

| 索引 | 支撑的查询 |
|------|-----------|
| `idx_skill_is_public (is_public, is_deleted, downloads DESC)` | 技能市场列表（三重过滤 + 下载量排序） |
| `idx_skill_status (status, is_deleted, created_at DESC)` | 草稿列表（按状态 + 时间倒序） |
| `idx_skill_install_user_id (user_id, installed_at DESC)` | "我的已安装" + `@技能名` 匹配的输入来源 |
| `idx_skill_file_skill_id` / `idx_skill_file_entry` | 文件列表 / 定位 `SKILL.md` 入口 |
| 3 个 `gin_trgm_ops` | `ILIKE '%kw%'` 检索 |

**删除语义有个坑**：`ai_td_skill_file` 挂了 `ON DELETE CASCADE`，但业务删除走的是逻辑删除（`is_deleted=1`），物理行永远不会被删除，因此**级联永不触发**；`ai_td_skill_install` 连 CASCADE 都没有。技能"删掉"后文件内容（含 bytea 大对象）仍留在库里，只是查询过滤掉了（见第七节第 7 条）。

`skill_tables.sql` 末尾还带了 5 条种子技能（`algorithmic-art` / `chart-visualization` / `web-design-guidelines` / `emil-design-eng` / `netease-weekly-export`），其中 `netease-weekly-export` 的 `feishu_enabled=1`，是唯一一条演示飞书推送链路的样例（[skill_tables.sql L178-L212](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/skill_tables.sql#L178-L212)）。

---

## 五、接口清单

[SkillController](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/skill/SkillController.java#L41-L53) 基础路径 `/ai-tdc/skills`，共 13 个接口：

| # | 方法 | 路径 | 说明 |
|---|------|------|------|
| 1 | GET | `/` | 公开技能列表 |
| 2 | GET | `/search?keyword=` | 关键词搜索（≤100 字符） |
| 3 | GET | `/leaderboard` | 下载榜 Top10 |
| 4 | GET | `/{id}` | 技能详情 |
| 5 | GET | `/installed` | 我的已安装（未登录返回空列表，不报错） |
| 6 | POST | `/{id}/install` | 安装 |
| 7 | POST | `/{id}/uninstall` | 卸载 |
| 8 | POST | `/` | 手工创建（`@Valid SkillDTO`） |
| 9 | DELETE | `/{id}` | 逻辑删除（`code=403 无权删除` 分支） |
| 10 | POST | `/upload-by-package` | ZIP 上传并入库 |
| 11 | POST | `/parse-package` | ZIP 预解析（不入库，供前端预览） |
| 12 | GET | `/{id}/files` | 文件列表（不含二进制） |
| 13 | GET | `/{id}/download` | 下载重新打包的 ZIP |

草稿审核三接口在 [ReflectionController `/ai-tdc/reflection`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/reflection/ReflectionController.java#L74-L97)：`GET /skill-drafts`、`POST /skill-drafts/{id}/publish`、`POST /skill-drafts/{id}/reject`。

**响应结构取舍**：`SkillController` 全部返回手工组装的 `{code, data}` / `{code, message}`，而非项目通用的 `PageInfo<T>`。原因是技能市场的列表是"小集合 + 前端自行分页"，且错误分支（401/400/403/500）需要带回业务 message。代价是与其他列表接口的响应风格不统一。

**下载文件名双写**（[L265-L272](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/controller/skill/SkillController.java#L265-L272)）：同时给出 `filename="..."` 与 RFC 5987 的 `filename*=UTF-8''...`，兼容不支持 UTF-8 文件名的旧客户端。

---

## 六、值得学习的技术点

**★ 1. `pg_trgm` + GIN trigram 索引解决"全模糊搜索"规范冲突**
数据库规范第 5 节明确"禁止左模糊/全模糊搜索，走搜索引擎"。项目没有引入 ES，而是启用 PostgreSQL 的 `pg_trgm` 扩展，在 `name/description/tags` 上建 `gin (col gin_trgm_ops)` 索引，使 `ILIKE '%kw%'` 能走索引扫描（[V20260817 迁移脚本注释 L1-L8](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/db/migration/V20260817__skill_trgm_gin_index.sql#L1-L18)）。Skill 表数据量小、检索维度少，这是对"禁止全模糊"的等价替代方案——**权衡正确，但只适用于小表**，不能当作通用解法推广到大表。

**★ 2. 转义顺序：先 `\` 再 `%` `_`**
`escapeLikePattern` 必须先转义反斜杠，否则用户输入的 `\` 会把后续生成的 `\%` 里的反斜杠再吃掉一层，通配符转义失效。这类"转义字符自身也要转义"的顺序问题极易写错，代码注释已显式标注顺序原因。

**★ 3. 流式读取时立即判超限**
`readEntryContent` 每读 4KB 就检查 `baos.size() > MAX_SINGLE_FILE_SIZE` 并立即抛异常，而不是"读完再判断"。对一个 50MB 的恶意单文件条目，前者只吃掉 1MB 内存，后者要先完整解压。这是 ZIP bomb 防护的有效姿势。

**★ 4. ZIP 四重限制的分工**
压缩包大小（解压前）、总大小（累计）、文件数（计数）、单文件（边读边判）——四个阈值卡在四个不同阶段，任何一个都不能互相替代。单独的"总大小 50MB"挡不住 100 个 1MB 的小文件轰炸。

**★ 5. 状态机下沉到 SQL 的 `WHERE` 子句**
`updateStatus` 把 `status = 'draft'` 写进 `WHERE`，而不是"先查再判再改"。并发下不需要锁：第二次操作影响 0 行，Service 直接返回 false。相比乐观锁版本号，这是零成本的正确性。

**★ 6. `decrementDownloads` 用 `GREATEST(..., 0)` 防负**
卸载比安装多调一次时下载数不会变成负数，避免榜单出现 `-1` 这种脏数据。

**★ 7. `@技能名` 正则要求的 `(?:^|\s)` 与 `$` 锚定**
正则 `(?:^|\s)@([A-Za-z0-9_\-]+)\s*$` 只匹配**消息末尾**的技能提及，且要求 `@` 前是行首或空白。这避免了把邮箱（`a@b.com`）、代码引用（`@Override`）误识别成技能名。同时 `ChatRequest.skill` 字段还有 `@Pattern` 白名单校验，双重防注入。

**★ 8. 独立 SystemMessage 而非拼接**
技能说明作为**独立的** `SystemMessage` 插入，而不是拼进通用 system prompt。好处是：模型能清晰区分"通用人设"与"当前任务的技能约束"，且技能内容可以带自己的 `--- 技能说明开始/结束 ---` 边界标记，避免长 Markdown 正文与 prompt 其他段落混在一起。

**★ 9. `content` 与 `content_text` 双存**
BYTEA 保证下载时字节级还原（脚本文件不能有编码损耗），TEXT 让全文检索/预览不必解析二进制。存储成本换取了"下载正确性"与"检索便利性"两者兼得。

**★ 10. 未安装时静默不注入**
`buildSkillContext` 未命中返回 null，不抛异常、不提示"技能不存在"。这让用户误打一个 `@xxx` 只会正常走通用流程，而不是把整轮对话打断成错误。

**★ 11. 解析流程的四段分层落地**
`doParse` 只做编排（解压 → 定位入口 → 解析 frontmatter），每个阶段独立成方法，方法名只描述"做什么"（`unzipEntries` / `locateEntryFile` / `parseFrontmatterToPackage`），不出现 `ByZip`/`ByStep` 这类实现细节后缀。这完全对齐项目 `architecture.md` 的四段分层要求，附带好处是"哪一步出错"在异常文案里一眼可辨——"压缩包内无文件"/"压缩包根目录下未找到 SKILL.md 入口文件"/"SKILL.md frontmatter 缺少 name 字段"。

**★ 12. Controller 只包装、不干活**
ZIP 打包逻辑已从 `SkillController.download` 下沉到 [buildSkillPackageDownload L189-L213](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L189-L213)，Controller 只剩 `ResponseEntity` 包装与 `URLEncoder` 编码；`create` 的字段组装也下沉到 `createSkillFromDto`。下沉的直接收益：打包逻辑可被单测覆盖，Controller 保持"参数校验 + 透传"的轻量形态。

---

## 七、已知问题 / 技术债 / 注意事项

1. **`createSkill` 的 status 兜底是绕过审核的潜在入口**（[L133-L136](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L133-L136)）：`if (s.getStatus() == null) s.setStatus(STATUS_PUBLISHED)`。结合 `POST /ai-tdc/skills`（`createSkillFromDto` 也不设置 status），意味着**任何登录用户手工创建的技能都直接是 `published`**，跳过 `draft → 人工审核` 流程，立刻出现在技能市场的 `selectAllPublic` 结果里。草稿状态机目前只约束 AI 自省生成的技能，对人工创建链路没有生效。若要收紧，应在 `createSkillFromDto` 显式设 `STATUS_DRAFT`，或对人工创建加权限门槛。

2. **`SkillInstallMapper.xml` 的 `skillResultMap` 缺 `status` / `use_count` 映射**：`selectInstalledByUserId` 的 SELECT 列表包含 `s.status, s.use_count`，但该 resultMap（[L7-L29](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillInstallMapper.xml#L7-L29)）只映射到 `skillType` 为止，没有 `status` / `useCount` 两项。项目未启用 `mapUnderscoreToCamelCase`（L0 第 20 条），因此 `status`（同名字段）可能靠 MyBatis 自动映射命中，而 `use_count → useCount` 很可能映射不上，导致 `/installed` 返回的 `use_count` 为 null。建议与 `SkillMapper.xml` 的 `skillResultMap` 对齐补齐这两行。

3. **两个 Mapper 各自定义了一份 Skill 的 resultMap**：`SkillMapper.xml` 和 `SkillInstallMapper.xml` 都定义了 `type="com.aitdc.model.Skill"` 的映射，字段几乎重复（后者还漏了两项）。按项目"一表一 Mapper"规范这是允许的（分别是 `ai_td_skill` 与 `ai_td_skill_install` 各自的文件），但字段同步维护成本高，加字段时需要改两处——本次 `status/use_count` 的遗漏就是这种维护成本的直接后果。

4. **`installSkill` 未加 `@Transactional`**：先 `selectInstallBySkillIdAndUserId` 判重、再 `insertInstall`、最后 `incrementDownloads`，三步无事务包裹。并发双击可能两次都通过判重，靠 `ai_td_skill_install` 的 UNIQUE 约束兜底（第二次 insert 抛异常），但此时 `incrementDownloads` 可能已被调用。对照 `uninstallSkill` 有 `@Transactional`，两者不对称。

5. **YAML frontmatter 解析器只支持扁平 `key: value`**（[parseFrontmatter L403-L424](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L402-L424)）：不处理嵌套结构、不支持列表、不支持多行 `|`/`>` 折叠。若技能包 frontmatter 写了 `tags: [a, b]` 这类 YAML 数组，会被当作字符串 `"[a, b]"` 原样存入。上传规范需要在文档里明确"扁平 key: value"。

6. **`parseSkillPackage`（预解析）不校验同名校重**：预览接口只解析不入库，用户可能预览成功后再上传才拿到"已存在同名 Skill"的 400。体验上是两次往返。

7. **删除技能不会清理 `ai_td_skill_file`**：`ai_td_skill` 是逻辑删除（`is_deleted=1`），文件表只在物理外键上挂了 `ON DELETE CASCADE`——逻辑删除不会触发级联。文件记录的清理依赖定时任务或人工，代码里没有看到对应逻辑。

8. **`catalog` 由 Markdown 标题自动生成，`description` 恒为空**（[buildCatalogFromMarkdown L436-L457](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L436-L457)）：只提取 `#` / `##` 标题作为 `title`，`description` 字段一律填空字符串。前端若依赖 catalog 的 description 展示摘要，会得到空值。

9. **`searchPublic` 硬编码 `LIMIT 20`**，不支持分页参数。技能规模上来后需要改成 `LIMIT/OFFSET` 并补 count 同口径查询。

10. **`SkillTools.findSkills` 的搜索结果字段用 `s.getTags()` 原始字符串**（[L43](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/mcp/tool/SkillTools.java#L43)），未做 `parseTags` 拆分，与 `SkillController` 返回的 `tags` 数组格式不一致。模型侧看到的是逗号串，前端侧看到的是数组。

11. **扩展名白名单没有真正生效**：`ALLOWED_EXTS` 只被 [buildParsedFile L392-L398](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillPackageService.java#L392-L398) 引用，且两个分支做的事**完全相同**（都执行 `new String(content, UTF_8)`）——即"白名单内文本类"与"白名单内脚本类"处理一致，而白名单之外的文件（如 `.exe` / `.php`）既不拒绝、也不报错，只是 `textContent` 留空后照样落库、照样打进下载包。类注释把它列为安全措施，但 `unzipEntries` 里没有对应的拒绝分支。若确需拦截，应在 `unzipEntries` 中补 `if (!ALLOWED_EXTS.contains(ext)) throw`；否则应把注释里的"安全措施"表述降级为"文本化判定"。那段 `if / else if` 目前是纯粹的死代码，可直接简化为一行。

12. **`parseFrontmatter` 对 key 大小写敏感且不识别 `SKILL.md` 可选字段之外的内容**：正则 `^([a-zA-Z_][a-zA-Z0-9_]*)\s*:\s*(.*)$` 要求行首无缩进、key 以字母或下划线开头，因此 `- name: xxx`（YAML 列表项）、缩进续行、`tags: [a, b]` 都会被静默忽略或按字面串存入（与第七节第 5 条同源）。同时 `NAME` / `Name` 这类大写写法不会被识别为 `name`，而 `YAML_KV_PATTERN` 并未做 `toLowerCase()` 归一。

13. **⚠️ ZIP 上传路径的 `status` 可能触发非空约束失败（建议实测）**：`reflection_upgrade.sql` 把列定义为 `status VARCHAR(20) NOT NULL DEFAULT 'published'`（[L13](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/sql/reflection_upgrade.sql#L13-L14)），而 `insertSkill` 的 SQL **显式列出并写入 `#{status}`**（[SkillMapper.xml L97-L106](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/resources/mapper/SkillMapper.xml#L97-L106)）。PostgreSQL 的 `DEFAULT` 只在"列被省略"时生效，显式写 NULL 会直接报 `null value in column "status" violates not-null constraint`。而 ZIP 上传链路（`processUpload` → `buildSkillFromPackage`）**从不设置 `status`**，也不经过 `SkillService.createSkill` 的兜底（[createSkill L128-L144](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/service/SkillService.java#L128-L144) 才有 `status == null → published`），因此按当前代码 + 当前 DDL 推断，`POST /ai-tdc/skills/upload-by-package` 会在插入时失败并返回 500。修复只需在 `buildSkillFromPackage` 里补 `skill.setStatus(Skill.STATUS_PUBLISHED)`（或让 `insertSkill` 不发 `status` 列）。**注意这与第 1 条是同一个字段的两个方向：手工创建有兜底（过宽松），ZIP 上传没有兜底（可能直接报错）。**

14. **Spring AI 已升级 2.0.1，工具执行链路新增"工具名容错"（2026-09 变更）**：`ToolCallingManager` Bean 装配为 [`ToolNameTolerantToolCallingManager`](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ToolNameTolerantToolCallingManager.java)（[`ChatClientConfig#toolCallingManager` L45-L55](file:///e:/workSpace/trae-solo/refact/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/ai/ChatClientConfig.java#L45-L55)，主/备模型共用）。模型偶发把 camelCase 工具名幻觉成 snake_case（如把 `installSkill` 写成 `install_skill`）时，执行前按"忽略大小写与 `_`/`-` 分隔符"归一化匹配注册名并改写为注册名再执行，`SkillTools` 的 `findSkills`/`installSkill` 不再因名字幻觉抛 `No ToolCallback found` 导致整轮流失败；未命中的真幻觉名仍走原报错路径并触发备用模型降级。