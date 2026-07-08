import { useEffect, useState } from 'react'
import { Card, Table, Tag, Typography, Space, Button, message } from 'antd'
import { ReloadOutlined, ApiOutlined, ToolOutlined, CodeOutlined } from '@ant-design/icons'
import { getMcpTools, type ToolInfo } from '../../services/mcp'
import './mcp.css'

const { Title, Paragraph, Text } = Typography

function McpPage() {
  const [tools, setTools] = useState<ToolInfo[]>([])
  const [loading, setLoading] = useState(false)

  const loadTools = async () => {
    setLoading(true)
    try {
      const data = await getMcpTools()
      setTools(data || [])
    } catch (err) {
      message.error('加载 MCP 工具失败: ' + (err as Error).message)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadTools()
  }, [])

  const columns = [
    {
      title: '工具名称',
      dataIndex: 'name',
      key: 'name',
      render: (name: string) => (
        <Space>
          <div className="mcp-tool-icon">
            <ToolOutlined />
          </div>
          <Text strong className="mcp-tool-name">{name}</Text>
        </Space>
      ),
    },
    {
      title: '描述',
      dataIndex: 'description',
      key: 'description',
      ellipsis: true,
      render: (text: string) => (
        <Text className="mcp-tool-desc">{text || '-'}</Text>
      ),
    },
    {
      title: '输入 Schema',
      dataIndex: 'input_schema',
      key: 'input_schema',
      width: 240,
      render: (schema: string) => {
        if (!schema) return <Tag className="mcp-na-tag">N/A</Tag>
        const schemaStr = schema.toString()
        const truncated = schemaStr.length > 80 ? schemaStr.slice(0, 80) + '...' : schemaStr
        return (
          <Text className="mcp-schema" title={schemaStr}>
            <CodeOutlined className="mcp-schema-icon" />
            {truncated}
          </Text>
        )
      },
    },
  ]

  return (
    <div className="mcp-page">
      <Card className="mcp-hero-card anim-fade-in">
        <div className="mcp-hero-content">
          <div className="mcp-hero-icon">
            <ApiOutlined />
          </div>
          <div>
            <Title level={4} className="mcp-hero-title">MCP 工具总览</Title>
            <Paragraph className="mcp-hero-desc">
              通过 Spring AI MCP Server 注册的工具,AI 助手在对话过程中会自动判断并调用。
            </Paragraph>
          </div>
        </div>
      </Card>

      <Card
        className="mcp-table-card"
        title={
          <Space>
            <ToolOutlined />
            <span>已注册工具</span>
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
        <Table
          columns={columns}
          dataSource={tools}
          rowKey="name"
          loading={loading}
          pagination={false}
          size="middle"
          className="mcp-table"
        />
      </Card>

      <Card className="mcp-info-card anim-fade-in">
        <div className="mcp-info-grid">
          <div className="mcp-info-item">
            <div className="mcp-info-label">Endpoint</div>
            <div className="mcp-info-value">
              <Tag className="mcp-info-tag mcp-tag-green">/ai-tdc/mcp</Tag>
            </div>
          </div>
          <div className="mcp-info-item">
            <div className="mcp-info-label">Protocol</div>
            <div className="mcp-info-value">
              <Tag className="mcp-info-tag mcp-tag-blue">Streamable HTTP</Tag>
            </div>
          </div>
          <div className="mcp-info-item">
            <div className="mcp-info-label">Registered Tools</div>
            <div className="mcp-info-value">
              <Tag className="mcp-info-tag mcp-tag-purple">{tools.length}</Tag>
            </div>
          </div>
        </div>
      </Card>
    </div>
  )
}

export default McpPage
