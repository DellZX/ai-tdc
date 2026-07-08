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
import {
  PlayCircleOutlined,
  RobotOutlined,
  ThunderboltOutlined,
  TeamOutlined,
} from '@ant-design/icons'
import {
  getAgents,
  runWorkflow,
  streamDataAnalysis,
  type AgentInfo,
  type WorkflowResult,
} from '../../services/agent'
import './agent.css'

const { TextArea } = Input
const { Title, Paragraph, Text } = Typography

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
    <div className="agent-page">
      <Card className="agent-list-card" title={<Title level={5}>可用智能体</Title>}>
        <Spin spinning={loading}>
          {agents.length === 0 ? (
            <Empty description="暂无可用 Agent" image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <Space direction="vertical" className="agent-list" size="small">
              {agents.map((agent, idx) => (
                <Card
                  key={agent.name}
                  size="small"
                  hoverable
                  className="agent-card anim-fade-in"
                  style={{ animationDelay: `${idx * 60}ms` }}
                  onClick={() => setQuery(`使用${agent.displayName}分析:`)}
                >
                  <div className="agent-card-content">
                    <div className="agent-icon">
                      <RobotOutlined />
                    </div>
                    <div className="agent-meta">
                      <Text strong className="agent-name">{agent.displayName}</Text>
                      <Text className="agent-desc">{agent.description}</Text>
                      <Tag className="agent-tag">{agent.endpoint}</Tag>
                    </div>
                  </div>
                </Card>
              ))}
            </Space>
          )}
        </Spin>
      </Card>

      <Card className="agent-workflow-card" title={<Title level={5}>工作流执行</Title>}>
        <Space direction="vertical" className="agent-workflow-body" size="large">
          <div>
            <Text strong className="field-label">查询内容</Text>
            <TextArea
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              rows={3}
              placeholder="输入你的分析需求,如:查询本周抖音热歌榜数据并分析趋势"
              maxLength={500}
              className="agent-textarea"
            />
          </div>

          <div>
            <Text strong className="field-label">工作流类型</Text>
            <Radio.Group
              value={workflowType}
              onChange={(e) => setWorkflowType(e.target.value)}
              className="agent-radio-group"
            >
              <Radio.Button value="sequential" className="agent-radio-btn">
                <ThunderboltOutlined /> 顺序工作流
              </Radio.Button>
              <Radio.Button value="supervisor" className="agent-radio-btn">
                <TeamOutlined /> 监督者工作流
              </Radio.Button>
            </Radio.Group>
          </div>

          <Space>
            <Button
              type="primary"
              icon={<PlayCircleOutlined />}
              onClick={handleRunWorkflow}
              loading={running}
              className="press"
            >
              执行工作流
            </Button>
            <Button
              onClick={handleStreamAnalysis}
              loading={streaming}
              disabled={streaming}
              className="press"
            >
              流式数据分析
            </Button>
            {streaming && (
              <Button
                danger
                className="press"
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
            <Card size="small" title="流式分析结果" className="result-card anim-fade-in">
              <Paragraph className="streaming-paragraph">
                {streamingText}
                {streaming && <span className="typing-cursor" />}
              </Paragraph>
            </Card>
          )}

          {workflowResult && (
            <Card size="small" title="工作流结果" className="result-card anim-fade-in">
              <Paragraph>
                <Text strong>查询:</Text> {workflowResult.query}
              </Paragraph>
              <Paragraph>
                <Text strong>数据分析结果:</Text>
              </Paragraph>
              <Paragraph className="result-block">
                {workflowResult.analysisResult || '（无）'}
              </Paragraph>
              <Paragraph>
                <Text strong>营销策略结果:</Text>
              </Paragraph>
              <Paragraph className="result-block">
                {workflowResult.strategyResult || '（无）'}
              </Paragraph>
            </Card>
          )}
        </Space>
      </Card>
    </div>
  )
}
