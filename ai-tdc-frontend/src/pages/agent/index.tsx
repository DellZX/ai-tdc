import { useState, useEffect, useRef } from 'react'
import {
  Card,
  Input,
  Radio,
  Button,
  Typography,
  Space,
  Spin,
  Empty,
  Tag,
  message,
} from 'antd'
import { PlayCircleOutlined, RobotOutlined } from '@ant-design/icons'
import {
  getAgents,
  runWorkflow,
  streamDataAnalysis,
  type AgentInfo,
  type WorkflowResult,
} from '../../services/agent'

const { TextArea } = Input
const { Title, Paragraph, Text } = Typography

/**
 * 智能体管理页面
 */
export default function AgentPage() {
  const [agents, setAgents] = useState<AgentInfo[]>([])
  const [loading, setLoading] = useState(false)
  const [query, setQuery] = useState('')
  const [workflowType, setWorkflowType] = useState<'sequential' | 'supervisor'>('sequential')
  const [running, setRunning] = useState(false)
  const [workflowResult, setWorkflowResult] = useState<WorkflowResult | null>(null)
  const [streamingText, setStreamingText] = useState('')
  const [streaming, setStreaming] = useState(false)
  const cancelRef = useRef(false)

  useEffect(() => {
    fetchAgents()
  }, [])

  const fetchAgents = async () => {
    setLoading(true)
    try {
      const data = await getAgents()
      setAgents(data || [])
    } catch {
      message.error('获取 Agent 列表失败')
    } finally {
      setLoading(false)
    }
  }

  const handleRunWorkflow = async () => {
    if (!query.trim()) {
      message.warning('请输入查询内容')
      return
    }
    setRunning(true)
    setWorkflowResult(null)
    try {
      const result = await runWorkflow({ query, workflowType })
      setWorkflowResult(result)
      message.success('工作流执行完成')
    } catch {
      message.error('工作流执行失败')
    } finally {
      setRunning(false)
    }
  }

  const handleStreamAnalysis = async () => {
    if (!query.trim()) {
      message.warning('请输入查询内容')
      return
    }
    setStreaming(true)
    setStreamingText('')
    cancelRef.current = false
    try {
      for await (const chunk of streamDataAnalysis(query)) {
        if (cancelRef.current) break
        setStreamingText((prev) => prev + chunk)
      }
    } catch {
      message.error('流式分析失败')
    } finally {
      setStreaming(false)
    }
  }

  return (
    <div style={{ display: 'flex', gap: 16, height: 'calc(100vh - 112px)' }}>
      <Card
        title={<Title level={5}>可用智能体</Title>}
        style={{ width: 320, overflow: 'auto' }}
      >
        <Spin spinning={loading}>
          {agents.length === 0 ? (
            <Empty description="暂无可用 Agent" />
          ) : (
            <Space direction="vertical" style={{ width: '100%' }}>
              {agents.map((agent) => (
                <Card
                  key={agent.name}
                  size="small"
                  hoverable
                  onClick={() => setQuery(`使用${agent.displayName}分析：`)}
                >
                  <Space>
                    <RobotOutlined style={{ fontSize: 20, color: '#1677ff' }} />
                    <div>
                      <Text strong>{agent.displayName}</Text>
                      <br />
                      <Text type="secondary" style={{ fontSize: 12 }}>
                        {agent.description}
                      </Text>
                      <br />
                      <Tag style={{ fontSize: 11 }}>{agent.endpoint}</Tag>
                    </div>
                  </Space>
                </Card>
              ))}
            </Space>
          )}
        </Spin>
      </Card>

      <Card
        title={<Title level={5}>工作流执行</Title>}
        style={{ flex: 1, overflow: 'auto' }}
      >
        <Space direction="vertical" style={{ width: '100%' }} size="large">
          <div>
            <Text strong>查询内容</Text>
            <TextArea
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              rows={3}
              placeholder="输入你的分析需求，如：查询本周抖音热歌榜数据并分析趋势"
              maxLength={500}
              style={{ marginTop: 8 }}
            />
          </div>

          <div>
            <Text strong>工作流类型</Text>
            <Radio.Group
              value={workflowType}
              onChange={(e) => setWorkflowType(e.target.value)}
              style={{ marginTop: 8 }}
            >
              <Radio value="sequential">顺序工作流（数据分析→营销策略）</Radio>
              <Radio value="supervisor">监督者工作流（动态调度）</Radio>
            </Radio.Group>
          </div>

          <Space>
            <Button
              type="primary"
              icon={<PlayCircleOutlined />}
              onClick={handleRunWorkflow}
              loading={running}
            >
              执行工作流
            </Button>
            <Button
              onClick={handleStreamAnalysis}
              loading={streaming}
              disabled={streaming}
            >
              流式数据分析
            </Button>
            {streaming && (
              <Button
                danger
                onClick={() => {
                  cancelRef.current = true
                  setStreaming(false)
                }}
              >
                停止
              </Button>
            )}
          </Space>

          {streamingText && (
            <Card size="small" title="流式分析结果" style={{ marginTop: 8 }}>
              <Paragraph style={{ whiteSpace: 'pre-wrap' }}>
                {streamingText}
                {streaming && <span className="cursor">▌</span>}
              </Paragraph>
            </Card>
          )}

          {workflowResult && (
            <Card size="small" title="工作流结果" style={{ marginTop: 8 }}>
              <Paragraph>
                <Text strong>查询：</Text> {workflowResult.query}
              </Paragraph>
              <Paragraph>
                <Text strong>数据分析结果：</Text>
              </Paragraph>
              <Paragraph style={{ whiteSpace: 'pre-wrap', marginLeft: 16 }}>
                {workflowResult.analysisResult || '（无）'}
              </Paragraph>
              <Paragraph>
                <Text strong>营销策略结果：</Text>
              </Paragraph>
              <Paragraph style={{ whiteSpace: 'pre-wrap', marginLeft: 16 }}>
                {workflowResult.strategyResult || '（无）'}
              </Paragraph>
            </Card>
          )}
        </Space>
      </Card>
    </div>
  )
}
