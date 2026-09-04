import { useCallback, useEffect, useState } from 'react'
import { Card, Col, Row, Typography, Button, Spin, Input, Select, Alert, Empty } from 'antd'
import {
  SunOutlined,
  FileTextOutlined,
  CompassOutlined,
  ReloadOutlined,
  ThunderboltOutlined,
  RedoOutlined,
} from '@ant-design/icons'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import {
  getMorningBrief,
  generateWeeklyReport,
  getOnboardingGuide,
} from '../../services/innovation'
import './innovation.css'

const { Title, Paragraph, Text } = Typography

/** 入职指南的主题选项：对应后端 buildOnboardingGuide 的常见 topic */
const ONBOARD_TOPICS = [
  { value: 'ai-tdc', label: 'AI-TDC 总览' },
  { value: 'chat', label: 'AI 对话助手' },
  { value: 'rag', label: '知识库 RAG' },
  { value: 'capabilities', label: 'TDC 能力' },
  { value: 'skills', label: 'Skill 社区' },
  { value: 'workspace', label: '数据沙箱' },
]

/** 统一的 Markdown 渲染组件，复用项目已有 react-markdown + GFM 插件 */
function MarkdownBody({ content }: { content: string }) {
  if (!content || !content.trim()) {
    return <Empty description="暂无内容" image={Empty.PRESENTED_IMAGE_SIMPLE} />
  }
  return <ReactMarkdown remarkPlugins={[remarkGfm]}>{content}</ReactMarkdown>
}

function InnovationPage() {
  const [briefLoading, setBriefLoading] = useState(false)
  const [brief, setBrief] = useState<{ date: string; content: string } | null>(null)
  const [briefError, setBriefError] = useState('')

  const [weeklyLoading, setWeeklyLoading] = useState(false)
  const [weekly, setWeekly] = useState('')
  const [weeklyTopic, setWeeklyTopic] = useState('')
  const [weeklyError, setWeeklyError] = useState('')

  const [guideLoading, setGuideLoading] = useState(false)
  const [guide, setGuide] = useState<{ topic: string; topicLabel: string; content: string } | null>(null)
  const [guideTopic, setGuideTopic] = useState('ai-tdc')
  const [guideError, setGuideError] = useState('')

  // 每日晨报：进入页面自动拉取一次
  const loadBrief = useCallback(async () => {
    setBriefLoading(true)
    setBriefError('')
    try {
      const data = await getMorningBrief()
      setBrief(data)
    } catch (e) {
      setBriefError((e as Error).message || '获取晨报失败')
      setBrief(null)
    } finally {
      setBriefLoading(false)
    }
  }, [])

  useEffect(() => {
    loadBrief()
  }, [loadBrief])

  const handleWeekly = async () => {
    setWeeklyLoading(true)
    setWeeklyError('')
    setWeekly('')
    try {
      const data = await generateWeeklyReport(weeklyTopic.trim())
      setWeekly(data.content)
    } catch (e) {
      setWeeklyError((e as Error).message || '生成周报失败')
      setWeekly('')
    } finally {
      setWeeklyLoading(false)
    }
  }

  const handleGuide = async (topic?: string) => {
    const t = (topic ?? guideTopic).trim() || 'ai-tdc'
    setGuideLoading(true)
    setGuideError('')
    try {
      const data = await getOnboardingGuide(t)
      setGuide(data)
    } catch (e) {
      setGuideError((e as Error).message || '获取入职指南失败')
      setGuide(null)
    } finally {
      setGuideLoading(false)
    }
  }

  return (
    <div className="innovation-page">
      <Title level={4} className="page-title">创新中心</Title>
      <Paragraph type="secondary">
        面向业务同学的场景化助手：每日晨报、一键周报、新人入职指南。
      </Paragraph>

      <Row gutter={[16, 16]}>
        {/* 每日晨报 */}
        <Col xs={24} lg={12}>
          <Card
            title={
              <span><SunOutlined className="card-icon" /> 每日晨报</span>
            }
            extra={
              <Button size="small" icon={<ReloadOutlined />} onClick={loadBrief} loading={briefLoading}>
                刷新
              </Button>
            }
            className="innov-card"
          >
            <Spin spinning={briefLoading}>
              {briefError ? <Alert type="error" message={briefError} showIcon /> : null}
              {!briefError && brief ? (
                <>
                  <Text type="secondary" className="card-sub">{brief.date}</Text>
                  <div className="card-body">
                    <MarkdownBody content={brief.content} />
                  </div>
                </>
              ) : !briefError ? <Empty description="暂无晨报" image={Empty.PRESENTED_IMAGE_SIMPLE} /> : null}
            </Spin>
          </Card>
        </Col>

        {/* 周报生成 */}
        <Col xs={24} lg={12}>
          <Card
            title={<span><FileTextOutlined className="card-icon" /> 周报生成</span>}
            className="innov-card"
          >
            <div className="gen-bar">
              <Input
                placeholder="可选：输入周报主题，留空使用默认"
                value={weeklyTopic}
                onChange={(e) => setWeeklyTopic(e.target.value)}
                onPressEnter={handleWeekly}
                allowClear
                maxLength={100}
                style={{ flex: 1 }}
              />
              <Button
                type="primary"
                icon={<ThunderboltOutlined />}
                onClick={handleWeekly}
                loading={weeklyLoading}
              >
                生成
              </Button>
            </div>
            {weeklyError ? <Alert type="error" message={weeklyError} showIcon style={{ marginTop: 12 }} /> : null}
            {weekly ? (
              <div className="card-body">
                <MarkdownBody content={weekly} />
              </div>
            ) : null}
          </Card>
        </Col>

        {/* 新人入职指南 */}
        <Col xs={24}>
          <Card
            title={<span><CompassOutlined className="card-icon" /> 新人入职指南</span>}
            extra={
              guide ? <Button size="small" icon={<RedoOutlined />} onClick={() => handleGuide()} /> : null
            }
            className="innov-card"
          >
            <div className="gen-bar">
              <Select
                value={guideTopic}
                onChange={(v) => setGuideTopic(v)}
                options={ONBOARD_TOPICS}
                style={{ width: 220 }}
              />
              <Button
                type="primary"
                onClick={() => handleGuide()}
                loading={guideLoading}
              >
                生成指南
              </Button>
            </div>
            {guideError ? <Alert type="error" message={guideError} showIcon style={{ marginTop: 12 }} /> : null}
            {guide ? (
              <>
                <div className="card-sub">
                  <Text strong>{guide.topicLabel || guide.topic}</Text>
                </div>
                <div className="card-body">
                  <MarkdownBody content={guide.content} />
                </div>
              </>
            ) : null}
          </Card>
        </Col>
      </Row>
    </div>
  )
}

export default InnovationPage