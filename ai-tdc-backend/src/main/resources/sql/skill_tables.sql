-- ============================================================================
-- AI-TDC Skill 技能市场建表脚本
-- 数据库: ai_tdc (PostgreSQL)
-- 包含: ai_td_skill (技能元数据)、ai_td_skill_install (用户安装记录)
-- 创建者: ai-tdc
-- 创建日期: 2026-07-15
-- ============================================================================

-- ============================================================================
-- Skill 技能元数据表
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_skill (
    id             BIGSERIAL PRIMARY KEY,
    name           VARCHAR(255) NOT NULL UNIQUE,
    description    TEXT,
    author         VARCHAR(255),
    downloads      INTEGER NOT NULL DEFAULT 0,
    tags           VARCHAR(500),
    is_public      SMALLINT NOT NULL DEFAULT 1,
    feishu_enabled SMALLINT NOT NULL DEFAULT 0,
    overview       TEXT,
    catalog        TEXT,
    content        TEXT,
    example        TEXT,
    is_deleted     SMALLINT NOT NULL DEFAULT 0,
    created_at     TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_skill_is_public ON ai_td_skill (is_public, is_deleted, downloads DESC);

COMMENT ON TABLE ai_td_skill IS 'Skill 技能市场元数据表';
COMMENT ON COLUMN ai_td_skill.id IS '主键ID';
COMMENT ON COLUMN ai_td_skill.name IS '技能名称（唯一）';
COMMENT ON COLUMN ai_td_skill.description IS '技能简短描述';
COMMENT ON COLUMN ai_td_skill.author IS '作者';
COMMENT ON COLUMN ai_td_skill.downloads IS '下载/安装次数';
COMMENT ON COLUMN ai_td_skill.tags IS '标签（逗号分隔）';
COMMENT ON COLUMN ai_td_skill.is_public IS '是否公开：1公开/0私有';
COMMENT ON COLUMN ai_td_skill.feishu_enabled IS '是否启用飞书推送：1启用/0不启用';
COMMENT ON COLUMN ai_td_skill.overview IS '技能简介';
COMMENT ON COLUMN ai_td_skill.catalog IS '目录（JSON数组）';
COMMENT ON COLUMN ai_td_skill.content IS '文档内容（Markdown）';
COMMENT ON COLUMN ai_td_skill.example IS '使用示例';
COMMENT ON COLUMN ai_td_skill.is_deleted IS '逻辑删除：0未删除/1已删除';
COMMENT ON COLUMN ai_td_skill.created_at IS '创建时间';
COMMENT ON COLUMN ai_td_skill.updated_at IS '更新时间';

-- ============================================================================
-- Skill 安装记录表
-- ============================================================================
CREATE TABLE IF NOT EXISTS ai_td_skill_install (
    id          BIGSERIAL PRIMARY KEY,
    skill_id    BIGINT NOT NULL REFERENCES ai_td_skill(id),
    user_id     INTEGER NOT NULL,
    installed_at TIMESTAMP NOT NULL DEFAULT NOW(),
    UNIQUE (skill_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_skill_install_user_id ON ai_td_skill_install (user_id, installed_at DESC);

COMMENT ON TABLE ai_td_skill_install IS 'Skill 用户安装记录表';
COMMENT ON COLUMN ai_td_skill_install.id IS '主键ID';
COMMENT ON COLUMN ai_td_skill_install.skill_id IS '技能ID';
COMMENT ON COLUMN ai_td_skill_install.user_id IS '用户ID';
COMMENT ON COLUMN ai_td_skill_install.installed_at IS '安装时间';

-- ============================================================================
-- 种子数据：5 个初始 Skill
-- ============================================================================
INSERT INTO ai_td_skill (name, description, author, downloads, tags, is_public, feishu_enabled, overview, catalog, content, example) VALUES
(
    'algorithmic-art',
    '基于 p5.js 的算法艺术生成器，通过种子随机数与可交互参数生成原创流场、粒子系统等作品。',
    'Trae Community',
    0,
    '艺术,生成',
    1,
    0,
    '基于 p5.js 的算法艺术生成器。通过种子随机数与可交互参数,生成原创流场、粒子系统等算法艺术作品,避免抄袭已有艺术家风格。',
    '[{"title":"安装","description":"一键安装到当前工作区"},{"title":"参数配置","description":"种子、颜色、粒子数量等可调参数"},{"title":"导出","description":"导出为 PNG/SVG 图片"}]',
    '# algorithmic-art

用 **p5.js** 创建算法艺术、流场和粒子系统。

## 能力

- 流场动画
- 粒子系统
- 种子随机数可复现

## 使用示例

```
帮我生成一个以暖色为主的流场作品,粒子数量 3000
```

> 提示:使用种子可复现同一作品。',
    '帮我生成一个以暖色为主的流场作品,粒子数量 3000'
),
(
    'chart-visualization',
    '智能图表可视化 Skill，根据数据特征从 26 种图表中自动选择最合适的类型并生成图片。',
    'ai-tdc',
    0,
    '数据,图表',
    1,
    0,
    '智能图表可视化 Skill。根据数据特征从 26 种图表中自动选择最合适的类型,提取参数并生成图片。',
    '[{"title":"图表选择","description":"从 26 种图表类型中智能匹配"},{"title":"参数提取","description":"根据数据自动提取图表参数"},{"title":"图片生成","description":"使用 JavaScript 脚本生成图片"}]',
    '# chart-visualization

根据数据自动选择最合适的图表类型并生成可视化图片。

## 支持的图表

柱状图、折线图、饼图、散点图、热力图、雷达图等共 26 种。

## 使用示例

```
把这份销售数据按月份画一张柱状图
```',
    '把这份销售数据按月份画一张柱状图'
),
(
    'web-design-guidelines',
    'Web Interface Guidelines 合规审查工具，审查 UI 代码的可访问性与设计一致性。',
    'Trae Community',
    0,
    'UI,规范',
    1,
    0,
    'Web Interface Guidelines 合规审查工具。审查 UI 代码的可访问性、设计一致性,并给出改进建议。',
    '[{"title":"可访问性审查","description":"检查 aria 属性、键盘导航等"},{"title":"设计一致性","description":"检查颜色、字体、间距规范"},{"title":"改进建议","description":"输出可操作的优化清单"}]',
    '# web-design-guidelines

检查 UI 代码是否符合 **Vercel Web Interface Guidelines**。

## 审查范围

- 可访问性 (a11y)
- 设计一致性
- 交互体验

## 使用示例

```
审查一下我的登录页是否符合 Web Interface Guidelines
```',
    '审查一下我的登录页是否符合 Web Interface Guidelines'
),
(
    'emil-design-eng',
    '编码 Emil Kowalski 的 UI 打磨哲学：组件设计、动画决策、让软件感觉出色的隐性细节。',
    'Trae Community',
    0,
    '动效,UI',
    1,
    0,
    '编码 Emil Kowalski 的 UI 打磨哲学:组件设计、动画决策、让软件感觉出色的隐性细节。',
    '[{"title":"动画决策","description":"何时使用动画、使用哪种缓动"},{"title":"组件设计","description":"可复用组件的设计原则"},{"title":"细节打磨","description":"让软件感觉出色的隐性细节"}]',
    '# emil-design-eng

Emil Kowalski 的 UI 动效与细节设计哲学。

## 核心理念

> 优秀的软件感觉是"活"的。

## 使用示例

```
帮我把这个按钮的点击反馈做得更有质感
```',
    '帮我把这个按钮的点击反馈做得更有质感'
),
(
    'netease-weekly-export',
    '定时任务型 Skill，每周一自动拉取网易云音乐播放量数据生成周报并推送到飞书。',
    'ai-tdc',
    0,
    '网易云,定时,飞书',
    1,
    1,
    '定时任务型 Skill。每周一早上 9:00 自动拉取网易云音乐播放量数据,生成周报,并推送到你的飞书。基于调用方可访问的 center-data 接口获取数据。',
    '[{"title":"数据源","description":"center-data 网易云播放量接口 (plat_id=112)"},{"title":"调度","description":"每周一 09:00 自动执行"},{"title":"周报生成","description":"汇总上周播放量 TOP100 与环比"},{"title":"飞书推送","description":"通过飞书机器人推送到指定群/个人"}]',
    '# netease-weekly-export

每周一自动导出**网易云音乐**播放量数据,并推送到飞书。

## 工作流程

1. 周一 09:00 触发
2. 调用 center-data 接口拉取网易云 (plat_id=112) 上周播放量
3. 汇总 TOP100 歌曲 + 环比变化
4. 生成周报卡片
5. 通过飞书机器人推送到你绑定的会话

## 使用示例

```
帮我订阅网易云每周播放量周报,推送到我的飞书
```

## 飞书配置

需要在个人设置中绑定飞书 open_id,推送模板由后端 FeishuService 渲染。

> 提示:本 Skill 需要你拥有 center-data 网易云接口的访问权限。',
    '帮我订阅网易云每周播放量周报,推送到我的飞书'
);
