import { useEffect, useState } from 'react'
import { Card, Table, Tag, Typography, Space, Button, message } from 'antd'
import { ReloadOutlined, ApiOutlined, ToolOutlined } from '@ant-design/icons'
import { getMcpTools, type ToolInfo } from '../../services/mcp'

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
      message.error('Failed to load MCP tools: ' + (err as Error).message)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadTools()
  }, [])

  const columns = [
    {
      title: 'Tool Name',
      dataIndex: 'name',
      key: 'name',
      render: (name: string) => (
        <Space>
          <ToolOutlined />
          <Text strong>{name}</Text>
        </Space>
      ),
    },
    {
      title: 'Description',
      dataIndex: 'description',
      key: 'description',
      ellipsis: true,
    },
    {
      title: 'Input Schema',
      dataIndex: 'input_schema',
      key: 'input_schema',
      width: 200,
      render: (schema: string) => {
        if (!schema) return <Tag>N/A</Tag>
        const schemaStr = schema.toString()
        const truncated = schemaStr.length > 80 ? schemaStr.slice(0, 80) + '...' : schemaStr
        return (
          <Text type="secondary" style={{ fontSize: 12 }} title={schemaStr}>
            {truncated}
          </Text>
        )
      },
    },
  ]

  return (
    <div>
      <Card
        title={
          <Space>
            <ApiOutlined />
            <span>MCP Tools</span>
          </Space>
        }
        extra={
          <Button
            icon={<ReloadOutlined />}
            onClick={loadTools}
            loading={loading}
          >
            Refresh
          </Button>
        }
      >
        <Paragraph type="secondary">
          Tools registered via MCP Server (Streamable HTTP). Spring AI ChatClient auto-invokes these tools during conversations.
        </Paragraph>
        <Table
          columns={columns}
          dataSource={tools}
          rowKey="name"
          loading={loading}
          pagination={false}
          size="middle"
        />
      </Card>

      <Card style={{ marginTop: 16 }}>
        <Title level={4}>MCP Server Info</Title>
        <Space direction="vertical" size="small">
          <Text>
            <Tag color="green">Endpoint</Tag>
            <Text code>/ai-tdc/mcp</Text>
          </Text>
          <Text>
            <Tag color="blue">Protocol</Tag>
            Streamable HTTP (SSE deprecated in Spring AI 2.0)
          </Text>
          <Text>
            <Tag color="purple">Tools</Tag>
            {tools.length} registered
          </Text>
        </Space>
      </Card>
    </div>
  )
}

export default McpPage
