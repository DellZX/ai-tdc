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
  QuestionCircleOutlined,
  GlobalOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons'
import { getMcpTools, getMyApis, type ToolInfo, type MyApiInfo } from '../../services/mcp'
import './capabilities.css'

const { Title, Text, Paragraph } = Typography
const { Panel } = Collapse

const METHOD_COLORS: Record<string, string> = {
  GET: 'green',
  POST: 'blue',
  PUT: 'orange',
  DELETE: 'red',
  PATCH: 'purple',
}

function getApiCategory(pattern: string): string {
  if (pattern.startsWith('/ai-tdc/')) return 'AI-TDC 内部接口'
  if (pattern.startsWith('/center-data/')) return 'Center-Data 业务接口'
  return '其他接口'
}

function CapabilitiesPage() {
  const [tools, setTools] = useState<ToolInfo[]>([])
  const [apis, setApis] = useState<MyApiInfo[]>([])
  const [loading, setLoading] = useState(false)

  const loadData = async () => {
    setLoading(true)
    try {
      const [toolData, apiData] = await Promise.all([
        getMcpTools().catch(() => [] as ToolInfo[]),
        getMyApis().catch(() => [] as MyApiInfo[]),
      ])
      setTools(toolData || [])
      setApis(apiData || [])
    } catch {
      message.error('加载能力列表失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadData()
  }, [])

  const groupedApis = apis.reduce<Record<string, MyApiInfo[]>>((acc, api) => {
    const cat = getApiCategory(api.pattern)
    if (!acc[cat]) acc[cat] = []
    acc[cat].push(api)
    return acc
  }, {})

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
              当前 AI 助手已接入 TDC 业务系统的数据接口。在对话中,AI 会根据你的问题自动判断并调用以下能力。下方展示你当前账号有权限使用的所有后端接口。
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
            <span>AI 工具能力</span>
            <Badge
              count={tools.length}
              style={{ backgroundColor: 'var(--accent)' }}
            />
          </Space>
        }
        extra={
          <Button
            icon={<ReloadOutlined />}
            onClick={loadData}
            loading={loading}
            className="press"
          >
            刷新
          </Button>
        }
      >
        <Spin spinning={loading}>
          {tools.length === 0 ? (
            <Empty description="暂无 AI 工具" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <Space direction="vertical" className="cap-list" size="middle">
              {tools.map((tool, idx) => (
                <Card
                  key={tool.name}
                  size="small"
                  className="cap-card anim-fade-in"
                  style={{ animationDelay: `${idx * 60}ms` }}
                >
                  <div className="cap-card-header">
                    <div className="cap-card-icon"><ThunderboltOutlined /></div>
                    <div className="cap-card-title-area">
                      <Text strong className="cap-card-name">{tool.name}</Text>
                      <Tag className="cap-card-category">AI 工具</Tag>
                    </div>
                  </div>
                  <Paragraph className="cap-card-desc">{tool.description || '暂无说明'}</Paragraph>
                </Card>
              ))}
            </Space>
          )}
        </Spin>
      </Card>

      <Card
        className="cap-list-card anim-fade-in"
        title={
          <Space>
            <GlobalOutlined />
            <span>我的接口能力</span>
            <Badge
              count={apis.length}
              style={{ backgroundColor: 'var(--accent)' }}
            />
          </Space>
        }
      >
        <Spin spinning={loading}>
          {apis.length === 0 ? (
            <Empty description="暂无可用接口权限" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <Space direction="vertical" className="cap-list" size="middle">
              {Object.entries(groupedApis).map(([category, categoryApis]) => (
                <div key={category}>
                  <div className="cap-group-label">{category}</div>
                  {categoryApis.map((api, idx) => (
                    <Card
                      key={api.id}
                      size="small"
                      className="cap-card cap-api-card anim-fade-in"
                      style={{ animationDelay: `${idx * 40}ms` }}
                    >
                      <div className="cap-api-header">
                        <Tag color={METHOD_COLORS[api.method] || 'default'} className="cap-method-tag">
                          {api.method}
                        </Tag>
                        <Text code className="cap-api-pattern">{api.pattern}</Text>
                      </div>
                      {api.description && (
                        <Paragraph className="cap-api-desc">{api.description}</Paragraph>
                      )}
                      <div className="cap-api-ops">
                        {api.operations.map((op) => (
                          <Tag key={op} className="cap-op-tag">{op}</Tag>
                        ))}
                      </div>
                    </Card>
                  ))}
                </div>
              ))}
            </Space>
          )}
        </Spin>
      </Card>

      <Card className="cap-faq-card anim-fade-in" title="快速说明">
        <Collapse ghost className="cap-collapse">
          <Panel header="这些接口是什么?" key="1">
            <Text>
              下方展示的是你当前账号在 center-data 系统中有权限访问的后端接口。这些接口同时也是 AI 助手可以调用的能力——当你在对话中描述需求时,AI 会自动选择合适的接口来获取数据。
            </Text>
          </Panel>
          <Panel header="MCP 是什么?" key="2">
            <Text>
              MCP(Model Context Protocol)是 AI 与外部系统交互的标准协议。上方「AI 工具能力」中注册的 MCP 工具,就是 AI 可以直接调用的 TDC 业务能力。
            </Text>
          </Panel>
          <Panel header="如何让 AI 调用这些接口?" key="3">
            <Text>
              直接在「对话」页面用自然语言描述你的需求即可。例如:「帮我查一下本周抖音热歌榜 Top 10」,AI 会自动识别你的意图并调用对应的接口。
            </Text>
          </Panel>
        </Collapse>
      </Card>
    </div>
  )
}

export default CapabilitiesPage
