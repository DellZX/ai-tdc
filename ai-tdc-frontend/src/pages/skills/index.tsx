import { useState, type ReactNode } from 'react'
import {
  Card,
  Input,
  Button,
  Typography,
  Space,
  Tag,
  Avatar,
  Tabs,
  List,
  Drawer,
  Tooltip,
  message,
} from 'antd'
import {
  SearchOutlined,
  DownloadOutlined,
  UploadOutlined,
  GlobalOutlined,
  UserOutlined,
  StarOutlined,
  TeamOutlined,
  BookOutlined,
  ExperimentOutlined,
  BellOutlined,
} from '@ant-design/icons'
import { sendFeishuNotification } from '../../services/feishu'
import './skills.css'

const { Title, Text, Paragraph } = Typography
const { TabPane } = Tabs
const { Search } = Input

interface SkillCatalogItem {
  title: string
  description: string
}

interface SkillItem {
  id: string
  name: string
  description: string
  author: string
  downloads: number
  tags: string[]
  isPublic: boolean
  installed?: boolean
  isExample?: boolean
  overview: string
  catalog: SkillCatalogItem[]
  content: string
  example?: string
  feishuEnabled?: boolean
}

// 说明：以下为示例数据（isExample=true），用于展示 Skill 详情页的形态。
// 真实 Skill 数据后续将通过后端接口提供。
const MOCK_SKILLS: SkillItem[] = [
  {
    id: '1',
    name: 'algorithmic-art',
    description: '用 p5.js 创建算法艺术、流场和粒子系统。',
    author: 'community',
    downloads: 1280,
    tags: ['艺术', '生成'],
    isPublic: true,
    isExample: true,
    overview:
      '基于 p5.js 的算法艺术生成器。通过种子随机数与可交互参数,生成原创流场、粒子系统等算法艺术作品,避免抄袭已有艺术家风格。',
    catalog: [
      { title: '安装', description: '一键安装到当前工作区' },
      { title: '参数配置', description: '种子、颜色、粒子数量等可调参数' },
      { title: '导出', description: '导出为 PNG/SVG 图片' },
    ],
    content: `# algorithmic-art

用 **p5.js** 创建算法艺术、流场和粒子系统。

## 能力

- 流场动画
- 粒子系统
- 种子随机数可复现

## 使用示例

\`\`\`
帮我生成一个以暖色为主的流场作品,粒子数量 3000
\`\`\`

> 提示:使用种子可复现同一作品。`,
    example: '帮我生成一个以暖色为主的流场作品,粒子数量 3000',
  },
  {
    id: '2',
    name: 'chart-visualization',
    description: '根据数据自动选择最合适的图表类型并生成可视化图片。',
    author: 'aitdc',
    downloads: 3420,
    tags: ['数据', '图表'],
    isPublic: true,
    installed: true,
    isExample: true,
    overview:
      '智能图表可视化 Skill。根据数据特征从 26 种图表中自动选择最合适的类型,提取参数并生成图片。',
    catalog: [
      { title: '图表选择', description: '从 26 种图表类型中智能匹配' },
      { title: '参数提取', description: '根据数据自动提取图表参数' },
      { title: '图片生成', description: '使用 JavaScript 脚本生成图片' },
    ],
    content: `# chart-visualization

根据数据自动选择最合适的图表类型并生成可视化图片。

## 支持的图表

柱状图、折线图、饼图、散点图、热力图、雷达图等共 26 种。

## 使用示例

\`\`\`
把这份销售数据按月份画一张柱状图
\`\`\``,
    example: '把这份销售数据按月份画一张柱状图',
  },
  {
    id: '3',
    name: 'web-design-guidelines',
    description: '检查 UI 代码是否符合 Vercel Web Interface Guidelines。',
    author: 'vercel-labs',
    downloads: 890,
    tags: ['UI', '规范'],
    isPublic: true,
    installed: true,
    isExample: true,
    overview:
      'Web Interface Guidelines 合规审查工具。审查 UI 代码的可访问性、设计一致性,并给出改进建议。',
    catalog: [
      { title: '可访问性审查', description: '检查 aria 属性、键盘导航等' },
      { title: '设计一致性', description: '检查颜色、字体、间距规范' },
      { title: '改进建议', description: '输出可操作的优化清单' },
    ],
    content: `# web-design-guidelines

检查 UI 代码是否符合 **Vercel Web Interface Guidelines**。

## 审查范围

- 可访问性 (a11y)
- 设计一致性
- 交互体验

## 使用示例

\`\`\`
审查一下我的登录页是否符合 Web Interface Guidelines
\`\`\``,
    example: '审查一下我的登录页是否符合 Web Interface Guidelines',
  },
  {
    id: '4',
    name: 'emil-design-eng',
    description: 'Emil Kowalski 的 UI 动效与细节设计哲学。',
    author: 'emilkowalski',
    downloads: 2100,
    tags: ['动效', 'UI'],
    isPublic: true,
    installed: true,
    isExample: true,
    overview:
      '编码 Emil Kowalski 的 UI 打磨哲学:组件设计、动画决策、让软件感觉出色的隐性细节。',
    catalog: [
      { title: '动画决策', description: '何时使用动画、使用哪种缓动' },
      { title: '组件设计', description: '可复用组件的设计原则' },
      { title: '细节打磨', description: '让软件感觉出色的隐性细节' },
    ],
    content: `# emil-design-eng

Emil Kowalski 的 UI 动效与细节设计哲学。

## 核心理念

> 优秀的软件感觉是"活"的。

## 使用示例

\`\`\`
帮我把这个按钮的点击反馈做得更有质感
\`\`\``,
    example: '帮我把这个按钮的点击反馈做得更有质感',
  },
  {
    id: '5',
    name: 'netease-weekly-export',
    description: '每周一自动导出网易云音乐播放量数据,并推送到飞书。',
    author: 'aitdc',
    downloads: 156,
    tags: ['网易云', '定时', '飞书'],
    isPublic: true,
    isExample: true,
    feishuEnabled: true,
    overview:
      '定时任务型 Skill。每周一早上 9:00 自动拉取网易云音乐播放量数据,生成周报,并推送到你的飞书。基于调用方可访问的 center-data 接口获取数据。',
    catalog: [
      { title: '数据源', description: 'center-data 网易云播放量接口 (plat_id=112)' },
      { title: '调度', description: '每周一 09:00 自动执行' },
      { title: '周报生成', description: '汇总上周播放量 TOP100 与环比' },
      { title: '飞书推送', description: '通过飞书机器人推送到指定群/个人' },
    ],
    content: `# netease-weekly-export

每周一自动导出**网易云音乐**播放量数据,并推送到飞书。

## 工作流程

1. 周一 09:00 触发
2. 调用 center-data 接口拉取网易云 (plat_id=112) 上周播放量
3. 汇总 TOP100 歌曲 + 环比变化
4. 生成周报卡片
5. 通过飞书机器人推送到你绑定的会话

## 使用示例

\`\`\`
帮我订阅网易云每周播放量周报,推送到我的飞书
\`\`\`

## 飞书配置

需要在个人设置中绑定飞书 open_id,推送模板由后端 FeishuService 渲染。

> 提示:本 Skill 需要你拥有 center-data 网易云接口的访问权限。`,
    example: '帮我订阅网易云每周播放量周报,推送到我的飞书',
  },
]

/**
 * 极简 markdown 渲染器(单文件内使用,避免引入新依赖)。
 * 支持: # ## 标题、- 列表、**粗体**、`行内代码`、```代码块```、> 引用、段落。
 */
function MiniMarkdown({ source }: { source: string }) {
  const lines = source.split('\n')
  const blocks: ReactNode[] = []
  let i = 0
  let key = 0

  while (i < lines.length) {
    const line = lines[i]

    // 代码块
    if (line.trim().startsWith('```')) {
      const codeLines: string[] = []
      i++
      while (i < lines.length && !lines[i].trim().startsWith('```')) {
        codeLines.push(lines[i])
        i++
      }
      i++ // 跳过结束的 ```
      blocks.push(
        <pre className="md-code-block" key={key++}>
          <code>{codeLines.join('\n')}</code>
        </pre>,
      )
      continue
    }

    // 空行
    if (line.trim() === '') {
      i++
      continue
    }

    // 标题
    if (line.startsWith('# ')) {
      blocks.push(
        <h3 className="md-h1" key={key++}>
          {renderInline(line.slice(2))}
        </h3>,
      )
      i++
      continue
    }
    if (line.startsWith('## ')) {
      blocks.push(
        <h4 className="md-h2" key={key++}>
          {renderInline(line.slice(3))}
        </h4>,
      )
      i++
      continue
    }

    // 引用
    if (line.startsWith('> ')) {
      blocks.push(
        <blockquote className="md-quote" key={key++}>
          {renderInline(line.slice(2))}
        </blockquote>,
      )
      i++
      continue
    }

    // 列表项(连续合并)
    if (line.startsWith('- ')) {
      const items: ReactNode[] = []
      while (i < lines.length && lines[i].startsWith('- ')) {
        items.push(
          <li key={items.length}>{renderInline(lines[i].slice(2))}</li>,
        )
        i++
      }
      blocks.push(<ul className="md-ul" key={key++}>{items}</ul>)
      continue
    }

    // 有序列表
    const orderedMatch = line.match(/^(\d+)\.\s(.*)/)
    if (orderedMatch) {
      const items: ReactNode[] = []
      while (i < lines.length) {
        const m = lines[i].match(/^(\d+)\.\s(.*)/)
        if (!m) break
        items.push(<li key={items.length}>{renderInline(m[2])}</li>)
        i++
      }
      blocks.push(<ol className="md-ol" key={key++}>{items}</ol>)
      continue
    }

    // 段落
    blocks.push(
      <p className="md-p" key={key++}>
        {renderInline(line)}
      </p>,
    )
    i++
  }

  return <div className="md-body">{blocks}</div>
}

/** 渲染行内 **粗体** 和 `代码` */
function renderInline(text: string): ReactNode[] {
  const nodes: ReactNode[] = []
  const regex = /(\*\*[^*]+\*\*|`[^`]+`)/g
  let lastIndex = 0
  let match: RegExpExecArray | null
  let key = 0
  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      nodes.push(text.slice(lastIndex, match.index))
    }
    const token = match[0]
    if (token.startsWith('**')) {
      nodes.push(<strong key={key++}>{token.slice(2, -2)}</strong>)
    } else if (token.startsWith('`')) {
      nodes.push(<code className="md-inline-code" key={key++}>{token.slice(1, -1)}</code>)
    }
    lastIndex = match.index + token.length
  }
  if (lastIndex < text.length) {
    nodes.push(text.slice(lastIndex))
  }
  return nodes
}

function SkillCard({
  skill,
  onInstall,
  onOpen,
}: {
  skill: SkillItem
  onInstall: (s: SkillItem) => void
  onOpen: (s: SkillItem) => void
}) {
  return (
    <Card
      className="skill-card anim-fade-in"
      size="small"
      hoverable
      onClick={() => onOpen(skill)}
    >
      <div className="skill-card-header">
        <Avatar icon={<GlobalOutlined />} className="skill-avatar" />
        <div className="skill-title-area">
          <Space size={6}>
            <Text strong className="skill-name">{skill.name}</Text>
            {skill.feishuEnabled && (
              <Tooltip title="支持飞书推送">
                <BellOutlined className="skill-feishu-icon" />
              </Tooltip>
            )}
          </Space>
          <Space size={4}>
            <Text className="skill-author"><UserOutlined /> {skill.author}</Text>
            <Text className="skill-downloads"><DownloadOutlined /> {skill.downloads}</Text>
          </Space>
        </div>
      </div>
      <Paragraph className="skill-desc">{skill.description}</Paragraph>
      <div className="skill-tags">
        {skill.tags.map((tag) => (
          <Tag key={tag} className="skill-tag">{tag}</Tag>
        ))}
      </div>
      <div className="skill-actions" onClick={(e) => e.stopPropagation()}>
        <Button
          type={skill.installed ? 'default' : 'primary'}
          size="small"
          icon={skill.installed ? <StarOutlined /> : <DownloadOutlined />}
          onClick={() => onInstall(skill)}
          className="press"
          disabled={skill.installed}
        >
          {skill.installed ? '已安装' : '安装'}
        </Button>
        <Button
          type="link"
          size="small"
          icon={<BookOutlined />}
          className="skill-detail-btn"
        >
          查看详情
        </Button>
      </div>
    </Card>
  )
}

function SkillsPage() {
  const [skills, setSkills] = useState<SkillItem[]>(MOCK_SKILLS)
  const [activeTab, setActiveTab] = useState('community')
  const [searchText, setSearchText] = useState('')
  const [detailSkill, setDetailSkill] = useState<SkillItem | null>(null)
  const [feishuLoading, setFeishuLoading] = useState(false)

  const handleInstall = (skill: SkillItem) => {
    setSkills((prev) =>
      prev.map((s) => (s.id === skill.id ? { ...s, installed: true } : s)),
    )
    if (detailSkill && detailSkill.id === skill.id) {
      setDetailSkill({ ...skill, installed: true })
    }
    message.success(`已安装 ${skill.name}`)
  }

  const filteredSkills = skills.filter(
    (s) =>
      s.name.toLowerCase().includes(searchText.toLowerCase()) ||
      s.description.toLowerCase().includes(searchText.toLowerCase()),
  )

  const communitySkills = filteredSkills.filter((s) => s.isPublic)
  const mySkills = filteredSkills.filter((s) => s.author === 'current-user')
  const installedSkills = filteredSkills.filter((s) => s.installed)

  return (
    <div className="skills-page">
      <Card className="skills-hero-card anim-fade-in">
        <div className="skills-hero-content">
          <div className="skills-hero-icon">
            <TeamOutlined />
          </div>
          <div>
            <Title level={4} className="skills-hero-title">Skill 社区</Title>
            <Paragraph className="skills-hero-desc">
              发现并安装社区 Skill,也可以上传自己的 Skill 供他人使用。
              <Tag className="skills-example-tag">以下为示例数据</Tag>
            </Paragraph>
          </div>
        </div>
      </Card>

      <Card className="skills-main-card anim-fade-in">
        <div className="skills-toolbar">
          <Search
            placeholder="搜索 Skill 名称或描述"
            allowClear
            onSearch={setSearchText}
            onChange={(e) => setSearchText(e.target.value)}
            className="skills-search"
            prefix={<SearchOutlined />}
          />
          <Button type="primary" icon={<UploadOutlined />} className="press">
            上传 Skill
          </Button>
        </div>

        <Tabs activeKey={activeTab} onChange={setActiveTab} className="skills-tabs">
          <TabPane tab={<span><GlobalOutlined /> 社区</span>} key="community">
            <List
              grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
              dataSource={communitySkills}
              renderItem={(skill) => (
                <List.Item>
                  <SkillCard skill={skill} onInstall={handleInstall} onOpen={setDetailSkill} />
                </List.Item>
              )}
              locale={{ emptyText: '暂无匹配 Skill' }}
            />
          </TabPane>
          <TabPane tab={<span><StarOutlined /> 已安装</span>} key="installed">
            <List
              grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
              dataSource={installedSkills}
              renderItem={(skill) => (
                <List.Item>
                  <SkillCard skill={skill} onInstall={handleInstall} onOpen={setDetailSkill} />
                </List.Item>
              )}
              locale={{ emptyText: '尚未安装任何 Skill' }}
            />
          </TabPane>
          <TabPane tab={<span><UserOutlined /> 我的</span>} key="mine">
            <List
              grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
              dataSource={mySkills}
              renderItem={(skill) => (
                <List.Item>
                  <SkillCard skill={skill} onInstall={handleInstall} onOpen={setDetailSkill} />
                </List.Item>
              )}
              locale={{ emptyText: '你还没有发布 Skill' }}
            />
          </TabPane>
        </Tabs>
      </Card>

      <Drawer
        title={detailSkill ? detailSkill.name : ''}
        placement="right"
        open={!!detailSkill}
        onClose={() => setDetailSkill(null)}
        width={640}
        className="skill-detail-drawer"
        destroyOnClose
      >
        {detailSkill && (
          <div className="skill-detail-body">
            <div className="skill-detail-meta">
              <Space size={8}>
                <Tag className="skill-detail-author"><UserOutlined /> {detailSkill.author}</Tag>
                <Tag className="skill-detail-downloads"><DownloadOutlined /> {detailSkill.downloads}</Tag>
                {detailSkill.feishuEnabled && (
                  <Tag color="green"><BellOutlined /> 飞书推送</Tag>
                )}
              </Space>
            </div>

            <div className="skill-detail-section">
              <Text strong className="skill-detail-section-title">简介</Text>
              <Paragraph className="skill-detail-overview">{detailSkill.overview}</Paragraph>
            </div>

            <div className="skill-detail-section">
              <Text strong className="skill-detail-section-title">目录</Text>
              <List
                size="small"
                dataSource={detailSkill.catalog}
                renderItem={(item, idx) => (
                  <List.Item className="skill-detail-toc-item">
                    <Space>
                      <Text className="skill-detail-toc-index">{idx + 1}</Text>
                      <div>
                        <Text strong className="skill-detail-toc-title">{item.title}</Text>
                        <div className="skill-detail-toc-desc">{item.description}</div>
                      </div>
                    </Space>
                  </List.Item>
                )}
              />
            </div>

            <div className="skill-detail-section">
              <Text strong className="skill-detail-section-title">文档</Text>
              <MiniMarkdown source={detailSkill.content} />
            </div>

            {detailSkill.example && (
              <div className="skill-detail-section">
                <Text strong className="skill-detail-section-title">
                  <ExperimentOutlined /> 使用示例
                </Text>
                <div className="skill-detail-example">
                  <Text className="skill-detail-example-text">{detailSkill.example}</Text>
                </div>
              </div>
            )}

            <div className="skill-detail-actions">
              <Button
                type={detailSkill.installed ? 'default' : 'primary'}
                icon={detailSkill.installed ? <StarOutlined /> : <DownloadOutlined />}
                onClick={() => handleInstall(detailSkill)}
                disabled={detailSkill.installed}
                className="press"
              >
                {detailSkill.installed ? '已安装' : '安装'}
              </Button>
              {detailSkill.feishuEnabled && (
                <Button
                  icon={<BellOutlined />}
                  loading={feishuLoading}
                  onClick={async () => {
                    setFeishuLoading(true)
                    try {
                      const text = `【AI-TDC Skill 订阅】${detailSkill.name}\n\n${detailSkill.overview}\n\n请在 AI-TDC 平台查看详情并配置定时任务。`
                      const result = await sendFeishuNotification(text)
                      if (result.code === 0) {
                        message.success('已推送到飞书,请查看通知邮箱')
                      } else {
                        message.error(result.message || '推送失败')
                      }
                    } catch {
                      message.error('飞书推送失败,请检查后端服务是否启动')
                    } finally {
                      setFeishuLoading(false)
                    }
                  }}
                  className="press"
                >
                  推送到飞书
                </Button>
              )}
            </div>
          </div>
        )}
      </Drawer>
    </div>
  )
}

export default SkillsPage
