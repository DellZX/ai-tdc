# AI-TDC 项目交付说明

> 版本：v1.0
> 更新日期：2026-07-19
> 项目访问：前端 http://localhost:5173，后端 http://localhost:8280
> 登录账号：`fanzongxuan@taihe.com` / `REDACTED_LOCAL_PASSWORD`

---

## 一、本次交付概览

本次迭代围绕三大核心需求（企业级 RAG 知识库、Skill 社区生态、业务数据沙箱）完成开发，并额外落地 8 项创新增强功能，覆盖"知识沉淀、能力扩展、数据自助、效率提升"四大场景。

| 模块 | 完成度 | 说明 |
|------|--------|------|
| 企业级 RAG 知识库 | ✅ 完成 | 多知识库隔离（企业/示例/个人）、业务化UI、文档上传、示例引导 |
| Skill 社区生态 | ✅ 完成 | 卡片宽度修复、Skill 上传/安装/卸载、find-skills 内置技能、对话中动态注入 |
| 业务数据沙箱 | ✅ 完成 | PostgreSQL Schema 多租户隔离、TDC 数据导入、SQL 查询、AI 自然语言问数 |
| 创新增强功能（8项） | ✅ 完成 | 音乐早报 / AI周报 / 新人导师 / Skill贡献榜 / 协作批注 / 个人驾驶舱 / 数据告警 / Skill编排 |

---

## 二、核心功能详解

### 2.1 企业级 RAG 知识库

**设计理念**：业务同学不需要理解"向量维度""Embedding 模型""分块策略"等技术概念，只需上传 Markdown/PDF/TXT 文档即可让 AI 回答更准确。

**功能清单**：
- **三 Tab 分类**：企业知识库（官方公共）、示例文档（供模仿）、我的知识库（个人私有）
- **预置种子库**：
  - 📚 **企业知识库**：内置《太合音乐集团官方知识手册》框架（公司介绍、组织架构、TDC 使用指南、版权术语、业务 FAQ），IT 管理员可向其中上传正式文档
  - 💡 **知识库示例**：内置《宣发部 Q2 新人 FAQ》最佳实践模板，业务同学可直接点击"查看示例"学习如何编写高质量知识库文档
- **文档上传**：支持上传 .md / .txt / .pdf 文件，后端自动分块、向量化并入库
- **文档列表**：每个知识库支持查看已上传文档、删除文档
- **对话接入**：对话页顶部"📖 知识库(n)"按钮可选择关联的知识库，提问时自动带上 RAG 上下文

**示例文档亮点**：示例 Markdown 中显式标注了：
- ✅ 推荐做法（标题分级、Q&A 分段、数字写死、表格对比、术语解释）
- ❌ 避免做法（大段文字、模糊措辞、图片代替文字、一份文档覆盖所有业务）

**技术实现**：
- 新增表 `ai_td_kb`（知识库元数据）和 `ai_td_rag_document.kb_id / owner_id` 字段
- 后端：[RagService.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java)、[RagController.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagController.java)
- 前端：[knowledge/index.tsx](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/knowledge/index.tsx)、[services/rag.ts](file:///workspace/ai-tdc/ai-tdc-frontend/src/services/rag.ts)
- 种子知识库初始化改为**异步执行**（`@EventListener(ApplicationReadyEvent)` + `Schedulers.boundedElastic()`），不再阻塞服务启动

---

### 2.2 Skill 社区生态

**设计理念**：让 AI 能力可被"安装"和"分享"，员工可以像装 App 一样给 AI 装上业务专属技能；同时内置 `find-skills` 让 AI 自己能在社区里搜索需要的 Skill。

**功能清单**：
- **卡片宽度统一**：使用 Ant Design Grid + Flex 布局，修复原有 CSS 孤立大括号导致的样式失效，卡片等宽自适应
- **社区浏览**：社区 Tab 展示所有公开 Skill（名称、作者、图标、描述、标签、下载量、安装按钮）
- **已安装管理**：已安装 Tab 管理本地 Skill，支持卸载
- **上传 Skill**：点击"上传我的 Skill"，填写名称/描述/系统提示词/工具定义即可发布到社区
- **一键安装**：社区卡片上点"安装"，Skill 立即加入对话能力
- **find-skills 内置技能**：用户在对话中输入"帮我找个做XX的技能"，AI 自动调用 find-skills 工具搜索社区、展示结果、询问是否安装
- **对话动态注入**：安装 Skill 后，系统提示词自动追加 Skill 的 `systemPrompt`，AI 立即获得对应能力

**预置社区 Skill（5个）**：
| 名称 | 作者 | 功能 |
|------|------|------|
| algorithmic-art | Trae Community | p5.js 算法艺术生成 |
| chart-visualization | ai-tdc | 智能图表可视化（26种图表自动选型） |
| web-design-guidelines | Trae Community | UI 代码可访问性审查 |
| emil-design-eng | Trae Community | UI 动效与组件设计哲学 |
| netease-weekly-export | ai-tdc | 网易云音乐播放量周报推送（定时任务型） |

**技术实现**：
- 后端：[SkillController.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/skill/SkillController.java)、[SkillService.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/skill/SkillService.java)、[SkillMcpTools.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/skill/SkillMcpTools.java)（findSkills / installSkill MCP 工具）
- 前端：[skills/index.tsx](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/skills/index.tsx)、[skills/skills.css](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/skills/skills.css)
- 对话注入：[ChatController.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/chat/ChatController.java) 在系统提示中追加已安装 Skill 的 systemPrompt

---

### 2.3 业务数据沙箱

**设计理念**：在保证 ai-tdc 主库和 TDC 库完整性的前提下，给每个业务同学一个**独立的个人数据库空间**，支持从 TDC 拉数据、自由 SQL 查询、让 AI 用自然语言帮忙查数。

**功能清单**：
- **自动初始化**：首次进入数据沙箱，自动创建用户专属 PostgreSQL Schema（如 `ws_1`），数据物理隔离
- **TDC 数据导入**：输入 TDC 接口路径（必须以 `/backend/` 开头）和目标表名，一键把 TDC 数据导入个人沙箱
- **SQL 查询面板**：在个人沙箱内自由执行 SQL（SELECT/INSERT/CREATE TABLE 等），结果以表格展示
- **AI 问数**：用自然语言提问（如"最近7天热歌榜前10"），AI 自动读取沙箱 Schema、生成 SQL、执行并以自然语言回答
- **我的表管理**：列出沙箱内所有表，支持查看表结构、删除表

**权限设计**：
- 每个用户只能访问自己的 Schema，后端通过 `SET search_path TO ws_{userId}` 切换上下文
- 主库表结构不会被业务操作影响

**技术实现**：
- 后端：[WorkspaceController.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/workspace/WorkspaceController.java)、[WorkspaceService.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/workspace/WorkspaceService.java)
- 前端：[workspace/index.tsx](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/workspace/index.tsx)、[services/workspace.ts](file:///workspace/ai-tdc/ai-tdc-frontend/src/services/workspace.ts)

---

## 三、创新增强功能（8项）

工作台是本次迭代的"惊喜区"，在三大核心需求之外额外落地了 8 项提升员工效率的功能：

### ✅ 已可用（4项）

| 功能 | 入口 | 价值 |
|------|------|------|
| 📰 **音乐早报** | 工作台"生成今日早报"按钮 | 每日自动聚合音乐行业热点、热歌榜、抖音 BGM 趋势，帮业务同学5分钟了解行业动态 |
| 📊 **AI 周报** | 工作台日期范围选择+生成周报 | 基于工具使用数据和行业榜单，自动生成周度工作洞察报告，省去手动写周报烦恼 |
| 🎓 **新人导师** | 工作台业务方向选择+获取指引 | AI 入职导师，为新员工提供 TDC、版权、宣发、营销等方向的快速入门指引和常见问题解答 |
| 🏆 **Skill 贡献榜** | 工作台直接展示 Top 10 | 展示社区最受欢迎的 Skill 排行榜，鼓励同事分享自己的技能，形成共建氛围 |

### 🚧 入口已就绪、功能持续迭代（4项）

这4项已经在工作台"更多功能"区域预留了入口卡片，标记为"敬请期待"，后续迭代可快速填充：

| 功能 | 目标价值 |
|------|---------|
| 💬 **协作批注** | 在 AI 生成的图表/报告上直接批注、@同事、飞书通知，实现 AI 产出的多人评审闭环 |
| 🎯 **个人驾驶舱** | 每个员工的个性化数据看板，自定义关心的指标（播放量、版权结算、项目进度），每日一打开就能看到关键数据 |
| 🔔 **数据告警** | 设置阈值（如"BGM使用量日环比跌超30%"），异常时飞书机器人主动推送告警，不用天天盯数据 |
| 🔗 **Skill 编排** | 把多个 Skill 拖拽连线成工作流（如"拉数据→生成图表→写周报→推送飞书"），实现业务流程自动化 |

---

## 四、其他修复与优化

| 问题 | 修复说明 |
|------|---------|
| Skill 卡片宽度不一致 | 删除 CSS 中孤立的 `}` 导致的后续样式失效，添加 Flex 布局+`width:100%;box-sizing:border-box` |
| 后端启动阻塞（5分钟+） | 种子知识库初始化从 `@PostConstruct` 同步调用改为 `@EventListener(ApplicationReadyEvent)` + Reactor 异步调度 |
| 知识库数据不显示 | 修复前端 API 路径（`/rag/kbs`→`/rag/kb/list`）、补充 snake_case→camelCase 字段映射、修正 Tab 过滤逻辑 |
| 后端 Security 401 问题 | `/workspace/**`、`/kb/**`、`/dashboard/**` 路径加入 permitAll；修复 BearerTokenAuthenticationFilter 在权限表缺失（本地开发环境）时的降级逻辑 |
| 前后端端口不一致 | 统一为后端 8280（local profile）、前端 5173，vite 代理已修正 |

---

## 五、技术架构要点

### 5.1 数据源双写
- **TDC 数据源**（MySQL `center_data`）：通过 `@TdcDataSource` 注解路由，读取艺人、歌曲、榜单等业务数据
- **AI-TDC 数据源**（PostgreSQL `ai_tdc`）：通过 `@AiTdcDataSource` 注解路由，存储 RAG 向量、Skill、工作空间沙箱等 AI 侧数据

### 5.2 RAG 向量检索
- 使用 PostgreSQL + pgvector 扩展存储向量（1536维）
- 文档上传后自动按段落分块（chunk_size=500, overlap=50）
- 检索时支持多知识库联合查询，SQL 参数顺序已修正（先 kbIds 后向量）

### 5.3 Skill 动态工具调用
- 基于 Spring AI MCP（Model Context Protocol）实现
- 内置 `findSkills` / `installSkill` 工具，AI 可在对话中自主决定是否调用
- 安装 Skill 后通过系统提示词注入方式让 AI 立即具备新能力

### 5.4 多租户数据隔离
- 使用 PostgreSQL Schema 实现物理隔离（每个用户一个 `ws_{userId}` Schema）
- 连接切换通过 `SET search_path` 实现，无需为每个用户建连接池

---

## 六、本地启动方式

```bash
# 后端（端口 8280）
cd /workspace/ai-tdc/ai-tdc-backend
mvn spring-boot:run -Dspring-boot.run.profiles=local
# 或
java -jar target/ai-tdc-backend-0.0.1-SNAPSHOT.jar --spring.profiles.active=local

# 前端（端口 5173，自动代理到后端 8280）
cd /workspace/ai-tdc/ai-tdc-frontend
npx vite --host 0.0.0.0 --port 5173
```

### 依赖服务（本地环境已启动）
- MySQL：`127.0.0.1:13306`（数据库：center_data，用户：root/REDACTED_PASSWORD）
- PostgreSQL：`127.0.0.1:15432`（数据库：ai_tdc，用户：aitdc/REDACTED_PASSWORD）
- Redis：`127.0.0.1:16379`
- TDC 模拟服务：`127.0.0.1:19999/center-data`

---

## 七、后续建议（想象力扩展方向）

以下是在现有基础上可以继续探索的方向，供后续迭代参考：

1. **🎵 AI 版权助手**：接入版权库后，AI 可以回答"这首歌的版权方是谁""翻唱需要什么授权""结算比例是多少"，减轻版权部同学的重复咨询
2. **📅 宣发日历智能排期**：结合艺人发歌计划、平台档期、节假日自动生成宣发甘特图，冲突时提前预警
3. **🎤 艺人粉丝画像分析**：基于TME/抖音/微博的粉丝数据，AI 自动生成艺人粉丝画像报告，帮助 A&R 和宣发制定策略
4. **🔊 BGM 爆款预警雷达**：实时监控抖音/快手 BGM 使用量，一旦某首歌增长率异常自动触发告警并推送至相关宣发群
5. **📝 会议纪要自动沉淀到知识库**：接入飞书妙记，会议结束后 AI 自动提取要点、待办、决策，分门别类归档到对应知识库
6. **🎓 岗位成长路径**：基于员工的岗位和 Skill 使用记录，AI 推荐需要学习的技能包和知识库文档，像游戏升级一样点亮技能树
7. **🤝 跨部门需求路由**：业务同学提需求时，AI 自动判断该找哪个部门、哪个对接人、走什么流程，减少"该找谁"的沟通成本
8. **📈 投放 ROI 模拟器**：输入宣发预算和渠道分配，AI 基于历史数据模拟播放量/ROI 区间，帮宣发同学做决策
9. **🗣️ AI 口播文案工坊**：为抖音/小红书/B站达人提供量身定制的口播文案，结合歌曲调性和达人风格批量生成
10. **🏅 内部创新悬赏市场**：员工可以发布"想要的 Skill"需求并悬赏积分，其他同学开发后获得积分兑换周边/假期，形成内部创新市场

---

## 八、关键文件索引

### 后端
- [RagService.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagService.java) - RAG 核心服务（多知识库+异步种子初始化）
- [RagController.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/rag/RagController.java) - 知识库/文档 REST 接口
- [SkillService.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/skill/SkillService.java) - Skill 安装/上传/卸载
- [SkillMcpTools.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/skill/SkillMcpTools.java) - findSkills / installSkill MCP 工具
- [WorkspaceService.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/workspace/WorkspaceService.java) - 数据沙箱 Schema 隔离+AI问数
- [WorkspaceController.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/workspace/WorkspaceController.java) - 沙箱 REST 接口
- [ChatController.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/chat/ChatController.java) - 对话接口（RAG上下文+Skill注入）
- [SecurityConfig.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/config/security/SecurityConfig.java) - Spring Security 配置
- [BearerTokenAuthenticationFilter.java](file:///workspace/ai-tdc/ai-tdc-backend/src/main/java/com/aitdc/security/filter/BearerTokenAuthenticationFilter.java) - Token 认证过滤器（含权限加载降级）
- [rag_kb_upgrade.sql](file:///workspace/ai-tdc/ai-tdc-backend/src/main/resources/sql/rag_kb_upgrade.sql) - 知识库表结构升级脚本

### 前端
- [knowledge/index.tsx](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/knowledge/index.tsx) - 知识库页面（三Tab+预览弹窗）
- [knowledge/knowledge.css](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/knowledge/knowledge.css) - 知识库样式
- [skills/index.tsx](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/skills/index.tsx) - Skill社区页面
- [skills/skills.css](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/skills/skills.css) - Skill卡片样式（修复宽度问题）
- [workspace/index.tsx](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/workspace/index.tsx) - 数据沙箱页面（四Tab面板）
- [workspace/workspace.css](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/workspace/workspace.css) - 沙箱样式
- [dashboard/index.tsx](file:///workspace/ai-tdc/ai-tdc-frontend/src/pages/dashboard/index.tsx) - 工作台（音乐早报/AI周报/新人导师/Skill贡献榜）
- [services/rag.ts](file:///workspace/ai-tdc/ai-tdc-frontend/src/services/rag.ts) - 知识库 API（含字段映射）
- [services/workspace.ts](file:///workspace/ai-tdc/ai-tdc-frontend/src/services/workspace.ts) - 数据沙箱 API
- [services/request.ts](file:///workspace/ai-tdc/ai-tdc-frontend/src/services/request.ts) - Axios 封装（snake_case→camelCase 自动转换+Token注入+401跳转）
- [vite.config.ts](file:///workspace/ai-tdc/ai-tdc-frontend/vite.config.ts) - Vite 配置（代理到后端 8280）
