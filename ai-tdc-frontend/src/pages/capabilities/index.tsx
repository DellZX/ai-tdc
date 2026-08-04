import { useEffect, useMemo, useRef, useState } from 'react'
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
  Input,
  Pagination,
} from 'antd'
import {
  ApiOutlined,
  ReloadOutlined,
  RobotOutlined,
  QuestionCircleOutlined,
  GlobalOutlined,
  ThunderboltOutlined,
  ExperimentOutlined,
  SearchOutlined,
} from '@ant-design/icons'
import { getMcpTools, getMyTools, type ToolInfo, type ToolDescription } from '../../services/mcp'
import './capabilities.css'

const { Title, Text, Paragraph } = Typography
const { Panel } = Collapse

const PAGE_SIZE = 20

const METHOD_COLORS: Record<string, string> = {
  GET: 'green',
  POST: 'blue',
  PUT: 'orange',
  DELETE: 'red',
  PATCH: 'purple',
}

function CapabilitiesPage() {
  const [tools, setTools] = useState<ToolInfo[]>([])
  const [myTools, setMyTools] = useState<ToolDescription[]>([])
  const [loading, setLoading] = useState(false)
  const [searchKeyword, setSearchKeyword] = useState('')
  const [currentPage, setCurrentPage] = useState(1)
  // 入场动画只在首次加载播放一次,刷新数据时不重播,避免与 Spin 旋转动画叠加造成卡顿
  const isFirstLoadRef = useRef(true)

  const loadData = async () => {
    setLoading(true)
    try {
      const [toolData, myToolData] = await Promise.all([
        getMcpTools().catch(() => [] as ToolInfo[]),
        getMyTools().catch(() => [] as ToolDescription[]),
      ])
      setTools(toolData || [])
      setMyTools(myToolData || [])
    } catch {
      // ignore
    } finally {
      setLoading(false)
      isFirstLoadRef.current = false
    }
  }

  useEffect(() => {
    loadData()
  }, [])

  // 搜索过滤：匹配工具名、描述、路径、方法、分类
  const filteredTools = useMemo(() => {
    const kw = searchKeyword.trim().toLowerCase()
    if (!kw) return myTools
    return myTools.filter(
      (t) =>
        t.toolName.toLowerCase().includes(kw) ||
        t.description.toLowerCase().includes(kw) ||
        t.pattern.toLowerCase().includes(kw) ||
        t.method.toLowerCase().includes(kw) ||
        t.category.toLowerCase().includes(kw),
    )
  }, [myTools, searchKeyword])

  // 分页
  const totalPages = Math.ceil(filteredTools.length / PAGE_SIZE)
  const safePage = Math.min(currentPage, Math.max(1, totalPages))
  const pagedTools = useMemo(() => {
    const start = (safePage - 1) * PAGE_SIZE
    return filteredTools.slice(start, start + PAGE_SIZE)
  }, [filteredTools, safePage])

  // 搜索时重置页码
  const handleSearch = (value: string) => {
    setSearchKeyword(value)
    setCurrentPage(1)
  }

  const groupedTools = pagedTools.reduce<Record<string, ToolDescription[]>>((acc, tool) => {
    if (!acc[tool.category]) acc[tool.category] = []
    acc[tool.category].push(tool)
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
              以下是你当前账号有权限使用的所有后端接口，它们同时也是 AI 助手可以调用的工具。在对话中用自然语言描述需求，AI 会自动选择合适的工具并调用对应接口。
            </Paragraph>
          </div>
        </div>
      </Card>

      <Alert
        type="info"
        showIcon
        icon={<QuestionCircleOutlined />}
        message="如何使用这些能力?"
        description="直接在「对话」中用自然语言描述需求。例如：帮我查一下周杰伦新歌在抖音的传播数据。AI 会自动选择合适的工具并调用对应接口。"
        className="cap-alert anim-fade-in"
      />

      <Card
        className="cap-list-card anim-fade-in"
        title={
          <Space>
            <GlobalOutlined />
            <span>我的工具能力</span>
            <Badge
              count={myTools.length}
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
          {myTools.length === 0 ? (
            <Empty description="暂无可用工具权限，请登录或联系管理员" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <>
              <Input
                allowClear
                prefix={<SearchOutlined />}
                placeholder="搜索工具名称、描述、路径或分类..."
                value={searchKeyword}
                onChange={(e) => handleSearch(e.target.value)}
                style={{ marginBottom: 16 }}
              />
              {filteredTools.length === 0 ? (
                <Empty description="没有匹配的工具" image={Empty.PRESENTED_IMAGE_SIMPLE} />
              ) : (
                <>
                  <Space direction="vertical" className="cap-list" size="middle">
                    {Object.entries(groupedTools).map(([category, categoryTools]) => (
                      <div key={category}>
                        <div className="cap-group-label">{category}</div>
                        {categoryTools.map((tool, idx) => (
                          <Card
                            key={tool.toolName}
                            size="small"
                            className={isFirstLoadRef.current ? 'cap-card cap-api-card anim-fade-in' : 'cap-card cap-api-card'}
                            style={isFirstLoadRef.current ? { animationDelay: `${idx * 40}ms` } : undefined}
                          >
                            <div className="cap-api-header">
                              <Tag color={METHOD_COLORS[tool.method] || 'default'} className="cap-method-tag">
                                {tool.method}
                              </Tag>
                              <Text strong className="cap-card-name">{tool.toolName}</Text>
                            </div>
                            <Paragraph className="cap-api-desc">{tool.description}</Paragraph>
                            <div className="cap-card-example">
                              <Text className="cap-example-label">
                                <ExperimentOutlined /> 你可以对 AI 说：
                              </Text>
                              <Text className="cap-example-text">{tool.usageExample}</Text>
                            </div>
                            <div className="cap-api-header" style={{ marginTop: 6 }}>
                              <Text code className="cap-api-pattern">{tool.pattern}</Text>
                            </div>
                          </Card>
                        ))}
                      </div>
                    ))}
                  </Space>
                  {totalPages > 1 && (
                    <div style={{ textAlign: 'center', marginTop: 24 }}>
                      <Pagination
                        current={safePage}
                        pageSize={PAGE_SIZE}
                        total={filteredTools.length}
                        onChange={setCurrentPage}
                        showSizeChanger={false}
                        showTotal={(total, range) =>
                          `${range[0]}-${range[1]} / 共 ${total} 条`
                        }
                      />
                    </div>
                  )}
                </>
              )}
            </>
          )}
        </Spin>
      </Card>

      <Card
        className="cap-list-card anim-fade-in"
        title={
          <Space>
            <RobotOutlined />
            <span>内置 AI 工具</span>
            <Badge
              count={tools.length}
              style={{ backgroundColor: 'var(--accent)' }}
            />
          </Space>
        }
      >
        <Spin spinning={loading}>
          {tools.length === 0 ? (
            <Empty description="暂无内置 AI 工具" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <Space direction="vertical" className="cap-list" size="middle">
              {tools.map((tool, idx) => (
                <Card
                  key={tool.name}
                  size="small"
                  className={isFirstLoadRef.current ? 'cap-card anim-fade-in' : 'cap-card'}
                  style={isFirstLoadRef.current ? { animationDelay: `${idx * 60}ms` } : undefined}
                >
                  <div className="cap-card-header">
                    <div className="cap-card-icon"><ThunderboltOutlined /></div>
                    <div className="cap-card-title-area">
                      <Text strong className="cap-card-name">{tool.name}</Text>
                      <Tag className="cap-card-category">内置工具</Tag>
                    </div>
                  </div>
                  <Paragraph className="cap-card-desc">{tool.description || '暂无说明'}</Paragraph>
                </Card>
              ))}
            </Space>
          )}
        </Spin>
      </Card>

      <Card className="cap-faq-card anim-fade-in" title="快速说明">
        <Collapse ghost className="cap-collapse">
          <Panel header="这些工具是什么?" key="1">
            <Text>
              上方展示的是你当前账号在 center-data 系统中有权限访问的后端接口。这些接口已自动注册为 AI 工具——当你在对话中描述需求时，AI 会自动选择合适的接口来获取数据。
            </Text>
          </Panel>
          <Panel header="AI 如何调用这些接口?" key="2">
            <Text>
              AI 使用 Spring AI 的 function calling 机制。每个接口被包装为 ToolCallback，包含工具名称、描述和参数 Schema。AI 根据你的问题自动选择工具并传入参数，通过 TdcApiClient 转发请求（携带你的 Bearer token），返回结果。
            </Text>
          </Panel>
          <Panel header="如何让 AI 调用这些接口?" key="3">
            <Text>
              直接在「对话」页面用自然语言描述你的需求即可。例如：「帮我查一下本周抖音热歌榜 Top 10」，AI 会自动识别你的意图并调用对应的接口。
            </Text>
          </Panel>
        </Collapse>
      </Card>
    </div>
  )
}

export default CapabilitiesPage
