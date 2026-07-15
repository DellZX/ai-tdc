import { useState, useEffect, useCallback, type ReactNode } from 'react'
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
  Alert,
  Spin,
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
  ReloadOutlined,
} from '@ant-design/icons'
import { sendFeishuNotification } from '../../services/feishu'
import {
  listSkills,
  listInstalledSkills,
  installSkill,
  type SkillItem,
} from '../../services/skill'
import './skills.css'

const { Title, Text, Paragraph } = Typography
const { TabPane } = Tabs
const { Search } = Input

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
  installed,
  onInstall,
  onOpen,
}: {
  skill: SkillItem
  installed: boolean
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
          type={installed ? 'default' : 'primary'}
          size="small"
          icon={installed ? <StarOutlined /> : <DownloadOutlined />}
          onClick={() => onInstall(skill)}
          className="press"
          disabled={installed}
        >
          {installed ? '已安装' : '安装'}
        </Button>
        {/* <Text className="skill-click-hint"><BookOutlined /> 点击卡片查看详情</Text> */}
      </div>
    </Card>
  )
}

function SkillsPage() {
  const [skills, setSkills] = useState<SkillItem[]>([])
  const [installedIds, setInstalledIds] = useState<Set<number>>(new Set())
  const [activeTab, setActiveTab] = useState('community')
  const [searchText, setSearchText] = useState('')
  const [detailSkill, setDetailSkill] = useState<SkillItem | null>(null)
  const [feishuLoading, setFeishuLoading] = useState(false)
  const [installingId, setInstallingId] = useState<number | null>(null)
  const [loading, setLoading] = useState(false)
  const [notice, setNotice] = useState<{ type: 'success' | 'error'; msg: string } | null>(null)

  const showNotice = (type: 'success' | 'error', msg: string) => {
    setNotice({ type, msg })
    setTimeout(() => setNotice(null), 3000)
  }

  /** 加载社区 Skill + 当前用户已安装 Skill */
  const loadSkills = useCallback(async () => {
    setLoading(true)
    try {
      const [all, installed] = await Promise.all([listSkills(), listInstalledSkills()])
      setSkills(all)
      setInstalledIds(new Set(installed.map((s) => s.id)))
    } catch {
      showNotice('error', '加载 Skill 列表失败,请检查后端服务')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadSkills()
  }, [loadSkills])

  /** 安装 Skill:调用后端接口,成功后刷新已安装集合 */
  const handleInstall = async (skill: SkillItem) => {
    if (installedIds.has(skill.id)) return
    setInstallingId(skill.id)
    try {
      const msg = await installSkill(skill.id)
      setInstalledIds((prev) => new Set(prev).add(skill.id))
      // 刷新列表以获取最新下载数
      const all = await listSkills()
      setSkills(all)
      showNotice('success', msg || `已安装 ${skill.name}`)
      if (detailSkill && detailSkill.id === skill.id) {
        const updated = all.find((s) => s.id === skill.id)
        if (updated) setDetailSkill(updated)
      }
    } catch {
      showNotice('error', `安装 ${skill.name} 失败`)
    } finally {
      setInstallingId(null)
    }
  }

  const filteredSkills = skills.filter(
    (s) =>
      s.name.toLowerCase().includes(searchText.toLowerCase()) ||
      s.description.toLowerCase().includes(searchText.toLowerCase()),
  )

  const communitySkills = filteredSkills
  const installedSkills = filteredSkills.filter((s) => installedIds.has(s.id))

  const isInstalled = (id: number) => installedIds.has(id)

  return (
    <div className="skills-page">
      {notice && (
        <Alert
          message={notice.msg}
          type={notice.type}
          showIcon
          closable
          onClose={() => setNotice(null)}
          className="anim-fade-in"
        />
      )}
      <Card className="skills-hero-card anim-fade-in">
        <div className="skills-hero-content">
          <div className="skills-hero-icon">
            <TeamOutlined />
          </div>
          <div>
            <Title level={4} className="skills-hero-title">Skill 社区</Title>
            <Paragraph className="skills-hero-desc">
              发现并安装社区 Skill,也可以上传自己的 Skill 供他人使用。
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
          <Button icon={<ReloadOutlined />} onClick={loadSkills} loading={loading} className="press">
            刷新
          </Button>
          <Button type="primary" icon={<UploadOutlined />} className="press" disabled>
            上传 Skill
          </Button>
        </div>

        <Spin spinning={loading}>
          <Tabs activeKey={activeTab} onChange={setActiveTab} className="skills-tabs">
            <TabPane tab={<span><GlobalOutlined /> 社区 ({communitySkills.length})</span>} key="community">
              <List
                grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
                dataSource={communitySkills}
                renderItem={(skill) => (
                  <List.Item>
                    <SkillCard
                      skill={skill}
                      installed={isInstalled(skill.id)}
                      onInstall={handleInstall}
                      onOpen={setDetailSkill}
                    />
                  </List.Item>
                )}
                locale={{ emptyText: '暂无匹配 Skill' }}
              />
            </TabPane>
            <TabPane tab={<span><StarOutlined /> 已安装 ({installedSkills.length})</span>} key="installed">
              <List
                grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
                dataSource={installedSkills}
                renderItem={(skill) => (
                  <List.Item>
                    <SkillCard
                      skill={skill}
                      installed={true}
                      onInstall={handleInstall}
                      onOpen={setDetailSkill}
                    />
                  </List.Item>
                )}
                locale={{ emptyText: '尚未安装任何 Skill' }}
              />
            </TabPane>
          </Tabs>
        </Spin>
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
                type={isInstalled(detailSkill.id) ? 'default' : 'primary'}
                icon={isInstalled(detailSkill.id) ? <StarOutlined /> : <DownloadOutlined />}
                onClick={() => handleInstall(detailSkill)}
                disabled={isInstalled(detailSkill.id) || installingId === detailSkill.id}
                loading={installingId === detailSkill.id}
                className="press"
              >
                {isInstalled(detailSkill.id) ? '已安装' : '安装'}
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
                        showNotice('success', '已推送到飞书,请查看通知邮箱')
                      } else {
                        showNotice('error', result.message || '推送失败')
                      }
                    } catch {
                      showNotice('error', '飞书推送失败,请检查后端服务是否启动')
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
