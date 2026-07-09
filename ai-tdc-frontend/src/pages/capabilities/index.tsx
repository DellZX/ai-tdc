import { useEffect, useState } from 'react'
import {
  Card,
  Tag,
  Typography,
  Space,
  Button,
  Spin,
  Empty,
  Alert,
  Collapse,
  Badge,
  message,
} from 'antd'
import {
  ApiOutlined,
  ReloadOutlined,
  RobotOutlined,
  BarChartOutlined,
  CopyrightOutlined,
  EyeOutlined,
  CustomerServiceOutlined,
  GlobalOutlined,
  ThunderboltOutlined,
  QuestionCircleOutlined,
  LockOutlined,
} from '@ant-design/icons'
import { getMcpTools, type ToolInfo } from '../../services/mcp'
import './capabilities.css'

const { Title, Text, Paragraph } = Typography
const { Panel } = Collapse

const CAPABILITY_META: Record<
  string,
  {
    icon: React.ReactNode
    category: string
    what: string
    example: string
    permission: string
  }
> = {
  queryDouyinData: {
    icon: <GlobalOutlined />,
    category: '数据查询',
    what: '查询抖音(TikTok)音乐传播数据,包括使用量、播放量、传播趋势、热门视频等。',
    example: '帮我查一下最近 7 天周杰伦新歌在抖音的传播数据',
    permission: 'douyin:data:query',
  },
  queryCopyrightData: {
    icon: <CopyrightOutlined />,
    category: '版权数据',
    what: '查询歌曲版权信息、授权状态、版权方、授权范围等。',
    example: '查询《晴天》这首歌的版权归属和授权状态',
    permission: 'copyright:data:query',
  },
  queryTrackMonitor: {
    icon: <EyeOutlined />,
    category: '监控数据',
    what: '查询曲目监控数据,包括版权监控、侵权追踪、使用告警等信息。',
    example: '监控这首歌曲最近有没有侵权使用的情况',
    permission: 'track:monitor:query',
  },
  queryChartData: {
    icon: <BarChartOutlined />,
    category: '榜单数据',
    what: '查询各类音乐排行榜信息,如热歌榜、新歌榜、飙升榜等。',
    example: '查询本周抖音热歌榜 Top 10',
    permission: 'chart:data:query',
  },
  getMusicStatus: {
    icon: <CustomerServiceOutlined />,
    category: 'AI 音乐',
    what: '查询 AI 音乐生成任务的状态和生成的音频 URL。',
    example: '查一下我刚才生成的音乐任务完成了吗',
    permission: 'music:status:query',
  },
  generateMusic: {
    icon: <ThunderboltOutlined />,
    category: 'AI 音乐',
    what: '根据提示词和风格创建 AI 音乐生成任务,返回任务 ID。',
    example: '生成一首轻快的夏日流行歌曲',
    permission: 'music:generate:create',
  },
}

// TODO: 从后端获取当前用户权限列表
const MOCK_USER_PERMISSIONS = [
  'douyin:data:query',
  'copyright:data:query',
  'chart:data:query',
  'music:status:query',
  'music:generate:create',
]

function CapabilitiesPage() {
  const [tools, setTools] = useState<ToolInfo[]>([])
  const [loading, setLoading] = useState(false)
  const [permissions] = useState<string[]>(MOCK_USER_PERMISSIONS)

  const loadTools = async () => {
    setLoading(true)
    try {
      const data = await getMcpTools()
      setTools(data || [])
    } catch {
      message.error('加载能力列表失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadTools()
  }, [])

  const isPermitted = (perm: string) => permissions.includes(perm)

  const permittedCount = tools.filter((t) => {
    const meta = CAPABILITY_META[t.name]
    return meta ? isPermitted(meta.permission) : true
  }).length

  return (
    <div className="capabilities-page">
      <Card className="cap-hero-card anim-fade-in">
        <div className="cap-hero-content">
          <div className="cap-hero-icon">
            <ApiOutlined />
          </div>
          <div>
            <Title level={4} className="cap-hero-title">TDC 能力</Title>
            <Paragraph className="cap-hero-desc">
              当前 AI 助手已接入 TDC 业务系统的数据接口。在对话中,AI 会根据你的问题自动判断并调用以下能力。
            </Paragraph>
          </div>
        </div>
      </Card>

      <Alert
        type="info"
        showIcon
        icon={<QuestionCircleOutlined />}
        message="如何使用这些能力?"
        description="直接在左侧「对话」中用自然语言描述需求,例如:帮我查一下周杰伦新歌在抖音的传播数据。AI 会自动选择合适的能力并返回结果。"
        className="cap-alert anim-fade-in"
      />

      <Card
        className="cap-list-card"
        title={
          <Space>
            <RobotOutlined />
            <span>已接入能力</span>
            <Badge
              count={`${permittedCount}/${tools.length}`}
              style={{ backgroundColor: 'var(--accent)' }}
            />
          </Space>
        }
        extra={
          <Button
            icon={<ReloadOutlined />}
            onClick={loadTools}
            loading={loading}
            className="press"
          >
            刷新
          </Button>
        }
      >
        <Spin spinning={loading}>
          {tools.length === 0 ? (
            <Empty description="暂无可用能力" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <Space direction="vertical" className="cap-list" size="middle">
              {tools.map((tool, idx) => {
                const meta = CAPABILITY_META[tool.name] ?? {
                  icon: <ApiOutlined />,
                  category: '业务接口',
                  what: tool.description || '暂无说明',
                  example: '—',
                  permission: '',
                }
                const permitted = meta.permission ? isPermitted(meta.permission) : true
                return (
                  <Card
                    key={tool.name}
                    size="small"
                    className={`cap-card anim-fade-in ${!permitted ? 'cap-card-disabled' : ''}`}
                    style={{ animationDelay: `${idx * 60}ms` }}
                  >
                    <div className="cap-card-header">
                      <div className="cap-card-icon">{meta.icon}</div>
                      <div className="cap-card-title-area">
                        <Text strong className="cap-card-name">{tool.name}</Text>
                        <Tag className="cap-card-category">{meta.category}</Tag>
                        {!permitted && (
                          <Tag icon={<LockOutlined />} className="cap-perm-tag">
                            无权限
                          </Tag>
                        )}
                      </div>
                    </div>
                    <Paragraph className="cap-card-desc">{meta.what}</Paragraph>
                    {permitted ? (
                      <div className="cap-card-example">
                        <Text type="secondary" className="cap-example-label">示例:</Text>
                        <Text className="cap-example-text">“{meta.example}”</Text>
                      </div>
                    ) : (
                      <div className="cap-card-no-perm">
                        <LockOutlined /> 你暂无此能力权限,请联系管理员开通
                      </div>
                    )}
                  </Card>
                )
              })}
            </Space>
          )}
        </Spin>
      </Card>

      <Card className="cap-faq-card anim-fade-in" title="快速说明">
        <Collapse ghost className="cap-collapse">
          <Panel header="MCP 是什么?" key="1">
            <Text>
              MCP(Model Context Protocol)是 AI 与外部系统交互的标准协议。这里注册的 MCP 工具,就是 AI 可以调用的 TDC 业务能力接口。
            </Text>
          </Panel>
          <Panel header="智能体是什么?" key="2">
            <Text>
              智能体(Agent)是多个 AI 角色的协作工作流。现在已合并到「对话」页面的「智能体」模式中,可选择顺序或监督者工作流。
            </Text>
          </Panel>
          <Panel header="知识库是什么?" key="3">
            <Text>
              知识库让你可以上传自己的文档(txt/md/csv),AI 会基于这些文档的内容回答你的问题,而不是使用通用知识。现在已合并到「对话」页面的「知识库」模式中。
            </Text>
          </Panel>
        </Collapse>
      </Card>
    </div>
  )
}

export default CapabilitiesPage
