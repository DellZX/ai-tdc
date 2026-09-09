import { useCallback, useEffect, useState } from 'react'
import {
  App,
  Button,
  Card,
  Descriptions,
  Empty,
  Modal,
  Popconfirm,
  Space,
  Spin,
  Tabs,
  Tag,
  Typography,
} from 'antd'
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  CloudUploadOutlined,
  ExperimentOutlined,
  ReloadOutlined,
  SafetyCertificateOutlined,
} from '@ant-design/icons'
import {
  listReflectionReports,
  listSkillDrafts,
  publishSkillDraft,
  rejectSkillDraft,
  runCoverageCheck,
  runReflection,
} from '../../services/reflection'
import type {
  ReflectionFaq,
  ReflectionReportItem,
  ReflectionSkillDraft,
  ReflectionToolSuggestion,
  SkillDraftItem,
} from '../../services/reflection.data'

const { Title, Text, Paragraph } = Typography

/** 安全解析报告里的 JSON 字符串字段（后端原文返回，前端解析展示） */
function parseJsonArray<T>(json: string | undefined): T[] {
  if (!json) return []
  try {
    const parsed = JSON.parse(json)
    return Array.isArray(parsed) ? (parsed as T[]) : []
  } catch {
    return []
  }
}

function ReflectionPage() {
  const { message, modal } = App.useApp()
  const [activeTab, setActiveTab] = useState('reports')

  const [reports, setReports] = useState<ReflectionReportItem[]>([])
  const [reportsLoading, setReportsLoading] = useState(false)
  const [drafts, setDrafts] = useState<SkillDraftItem[]>([])
  const [draftsLoading, setDraftsLoading] = useState(false)
  const [actionLoading, setActionLoading] = useState(false)
  // 当前查看完整内容的草稿
  const [viewingDraft, setViewingDraft] = useState<SkillDraftItem | null>(null)

  const loadReports = useCallback(async () => {
    setReportsLoading(true)
    try {
      setReports(await listReflectionReports())
    } catch (e) {
      message.error((e as Error).message)
    } finally {
      setReportsLoading(false)
    }
  }, [message])

  const loadDrafts = useCallback(async () => {
    setDraftsLoading(true)
    try {
      setDrafts(await listSkillDrafts())
    } catch (e) {
      message.error((e as Error).message)
    } finally {
      setDraftsLoading(false)
    }
  }, [message])

  useEffect(() => {
    loadReports()
    loadDrafts()
  }, [loadReports, loadDrafts])

  /** 发布 / 驳回草稿后刷新列表 */
  const handleDraftAction = async (id: number, action: 'publish' | 'reject') => {
    setActionLoading(true)
    try {
      const msg = action === 'publish' ? await publishSkillDraft(id) : await rejectSkillDraft(id)
      message.success(msg)
      loadDrafts()
    } catch (e) {
      message.error((e as Error).message)
    } finally {
      setActionLoading(false)
    }
  }

  /** 手动触发自省（回看最近 3 天），结果弹窗展示 */
  const handleRunReflection = async () => {
    setActionLoading(true)
    try {
      const result = await runReflection()
      modal.success({ title: '自省完成', content: result })
      loadReports()
      loadDrafts()
    } catch (e) {
      message.error((e as Error).message)
    } finally {
      setActionLoading(false)
    }
  }

  /** 手动触发工具覆盖率校验，结果弹窗展示 */
  const handleCoverageCheck = async () => {
    setActionLoading(true)
    try {
      const result = await runCoverageCheck()
      modal.info({ title: '覆盖率校验结果', content: result })
    } catch (e) {
      message.error((e as Error).message)
    } finally {
      setActionLoading(false)
    }
  }

  /** 单条自省报告详情（FAQ / 草稿 / 工具建议） */
  const renderReportDetail = (report: ReflectionReportItem) => {
    const faqs = parseJsonArray<ReflectionFaq>(report.faqs)
    const drafts = parseJsonArray<ReflectionSkillDraft>(report.skillDrafts)
    const suggestions = parseJsonArray<ReflectionToolSuggestion>(report.toolSuggestions)

    return (
      <Descriptions column={2} size="small" bordered>
        <Descriptions.Item label="报告日期">{report.reportDate}</Descriptions.Item>
        <Descriptions.Item label="活跃用户 / 提问">
          {report.activeUsers} 人 / {report.questionCount} 条
        </Descriptions.Item>
        <Descriptions.Item label="高频问题" span={2}>
          {faqs.length === 0 ? (
            <Text type="secondary">无</Text>
          ) : (
            <Space direction="vertical" size={4} style={{ width: '100%' }}>
              {faqs.map((faq, i) => (
                <div key={i}>
                  <Tag color="blue">{faq.count} 次</Tag>
                  {faq.question}
                  {faq.summary && (
                    <Paragraph type="secondary" style={{ marginBottom: 0, paddingLeft: 4 }}>
                      {faq.summary}
                    </Paragraph>
                  )}
                </div>
              ))}
            </Space>
          )}
        </Descriptions.Item>
        <Descriptions.Item label="新增技能草稿" span={2}>
          {drafts.length === 0 ? (
            <Text type="secondary">无</Text>
          ) : (
            <Space direction="vertical" size={2}>
              {drafts.map((d) => (
                <div key={d.skillId}>
                  <Tag color="purple">draft</Tag>
                  {d.name}：{d.description}
                </div>
              ))}
            </Space>
          )}
        </Descriptions.Item>
        <Descriptions.Item label="工具优化建议" span={2}>
          {suggestions.length === 0 ? (
            <Text type="secondary">无</Text>
          ) : (
            <Space direction="vertical" size={2}>
              {suggestions.map((s, i) => (
                <div key={i}>
                  <Tag color="orange">{s.tool}</Tag>
                  {s.issue} → {s.suggestion}
                </div>
              ))}
            </Space>
          )}
        </Descriptions.Item>
        <Descriptions.Item label="飞书推送" span={2}>
          {report.feishuSent ? <Tag color="green">已推送</Tag> : <Tag>未推送</Tag>}
        </Descriptions.Item>
      </Descriptions>
    )
  }

  const reportsTab = (
    <Spin spinning={reportsLoading}>
      {reports.length === 0 && !reportsLoading ? (
        <Empty description="暂无自省报告，可点击右上角手动自省" />
      ) : (
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          {reports.map((report) => (
            <Card key={report.id} size="small" title={`${report.reportDate} 自省报告`}>
              {renderReportDetail(report)}
            </Card>
          ))}
        </Space>
      )}
    </Spin>
  )

  const draftsTab = (
    <Spin spinning={draftsLoading}>
      {drafts.length === 0 && !draftsLoading ? (
        <Empty description="暂无待审核草稿" />
      ) : (
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          {drafts.map((draft) => (
            <Card
              key={draft.id}
              size="small"
              title={
                <Space>
                  <Tag color="purple">draft</Tag>
                  <Text strong>{draft.name}</Text>
                </Space>
              }
              extra={
                <Space>
                  <Button size="small" onClick={() => setViewingDraft(draft)}>
                    查看全文
                  </Button>
                  <Popconfirm
                    title="确认发布该草稿？"
                    description="发布后进入技能市场，所有用户可见可安装"
                    onConfirm={() => handleDraftAction(draft.id, 'publish')}
                  >
                    <Button
                      size="small"
                      type="primary"
                      icon={<CheckCircleOutlined />}
                      loading={actionLoading}
                    >
                      发布
                    </Button>
                  </Popconfirm>
                  <Popconfirm
                    title="确认驳回该草稿？"
                    onConfirm={() => handleDraftAction(draft.id, 'reject')}
                  >
                    <Button size="small" danger icon={<CloseCircleOutlined />} loading={actionLoading}>
                      驳回
                    </Button>
                  </Popconfirm>
                </Space>
              }
            >
              <Paragraph ellipsis={{ rows: 3 }} style={{ marginBottom: 8 }}>
                {draft.description}
              </Paragraph>
              {draft.tags.length > 0 && (
                <Space size={4} wrap>
                  {draft.tags.map((tag) => (
                    <Tag key={tag}>{tag}</Tag>
                  ))}
                </Space>
              )}
            </Card>
          ))}
        </Space>
      )}
    </Spin>
  )

  return (
    <div>
      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          marginBottom: 16,
        }}
      >
        <Title level={4} style={{ margin: 0 }}>
          每日自省
        </Title>
        <Space>
          <Button icon={<ReloadOutlined />} onClick={() => { loadReports(); loadDrafts() }}>
            刷新
          </Button>
          <Button
            icon={<SafetyCertificateOutlined />}
            onClick={handleCoverageCheck}
            loading={actionLoading}
          >
            工具覆盖率校验
          </Button>
          <Button
            type="primary"
            icon={<ExperimentOutlined />}
            onClick={handleRunReflection}
            loading={actionLoading}
          >
            手动自省
          </Button>
        </Space>
      </div>

      <Card variant="borderless">
        <Tabs
          activeKey={activeTab}
          onChange={setActiveTab}
          items={[
            {
              key: 'reports',
              label: `自省报告（${reports.length}）`,
              children: reportsTab,
            },
            {
              key: 'drafts',
              label: `草稿审核（${drafts.length}）`,
              children: draftsTab,
            },
          ]}
        />
      </Card>

      {/* 草稿全文查看弹窗 */}
      <Modal
        open={viewingDraft !== null}
        title={
          viewingDraft && (
            <Space>
              <CloudUploadOutlined />
              {viewingDraft.name}
            </Space>
          )
        }
        footer={null}
        width={720}
        onCancel={() => setViewingDraft(null)}
      >
        {viewingDraft && (
          <div>
            <Paragraph type="secondary">{viewingDraft.description}</Paragraph>
            <pre
              style={{
                maxHeight: 480,
                overflow: 'auto',
                background: '#f6f8fa',
                padding: 12,
                borderRadius: 8,
                fontSize: 12,
                whiteSpace: 'pre-wrap',
              }}
            >
              {viewingDraft.content || '（无内容）'}
            </pre>
            {viewingDraft.example && (
              <>
                <Text strong>使用示例</Text>
                <pre
                  style={{
                    background: '#f6f8fa',
                    padding: 12,
                    borderRadius: 8,
                    fontSize: 12,
                    whiteSpace: 'pre-wrap',
                  }}
                >
                  {viewingDraft.example}
                </pre>
              </>
            )}
          </div>
        )}
      </Modal>
    </div>
  )
}

export default ReflectionPage
