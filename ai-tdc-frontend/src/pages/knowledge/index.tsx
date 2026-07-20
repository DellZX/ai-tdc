import { useState, useEffect, useCallback } from 'react'
import {
  Tabs,
  Card,
  Button,
  Modal,
  Form,
  Input,
  Upload,
  message,
  Popconfirm,
  Tag,
  Empty,
  Spin,
  Drawer,
  List,
  Space,
  Typography,
} from 'antd'
import {
  BookOutlined,
  FileTextOutlined,
  CloudUploadOutlined,
  PlusOutlined,
  DeleteOutlined,
  EyeOutlined,
  InboxOutlined,
  ReloadOutlined,
  FilePdfOutlined,
  FileWordOutlined,
  FileMarkdownOutlined,
  GlobalOutlined,
  StarOutlined,
  UserOutlined,
} from '@ant-design/icons'
import ReactMarkdown from 'react-markdown'
import {
  listKbs,
  createKb,
  deleteKb,
  listKbDocs,
  uploadKbDoc,
  getExamplePreview,
  getRagStatus,
  type KbItem,
  type KbDoc,
  type RagStatus,
} from '../../services/rag'
import './knowledge.css'

const { Title, Paragraph, Text } = Typography
const { TabPane } = Tabs
const { Dragger } = Upload

const EMOJI_OPTIONS = [
  '📚', '📖', '📝', '📊', '📋', '📁', '🗂️', '💼',
  '🏢', '🏭', '⚙️', '🔧', '📈', '📉', '💰', '💡',
  '🎯', '🚀', '⭐', '🌟', '🔥', '💎', '🎓', '📰',
  '📑', '🗓️', '⏰', '🌐', '🔍', '🛠️', '🧩', '🎨',
]

function getFileIcon(filename: string) {
  const ext = filename.split('.').pop()?.toLowerCase()
  if (ext === 'pdf') return <FilePdfOutlined style={{ color: '#ff4d4f' }} />
  if (ext === 'doc' || ext === 'docx') return <FileWordOutlined style={{ color: '#1890ff' }} />
  if (ext === 'md') return <FileMarkdownOutlined style={{ color: '#722ed1' }} />
  return <FileTextOutlined style={{ color: '#faad14' }} />
}

function KbCard({
  kb,
  onOpen,
  onDelete,
  onPreview,
}: {
  kb: KbItem
  onOpen: (kb: KbItem) => void
  onDelete: (kb: KbItem) => void
  onPreview: (kb: KbItem) => void
}) {
  const isExample = kb.name.includes('示例')
  const isPersonal = kb.scope === 'personal'

  let tagLabel = '官方'
  let tagClass = 'official'
  if (isExample) {
    tagLabel = '示例'
    tagClass = 'example'
  } else if (isPersonal) {
    tagLabel = '个人'
    tagClass = 'personal'
  }

  return (
    <Card
      className="kb-card anim-fade-in"
      size="small"
      hoverable
      onClick={() => {
        if (isExample) {
          onPreview(kb)
        } else {
          onOpen(kb)
        }
      }}
    >
      <Tag className={`kb-card-tag ${tagClass}`}>{tagLabel}</Tag>
      <div className="kb-card-header">
        <div className="kb-icon">{kb.icon || '📚'}</div>
        <div className="kb-title-area">
          <Text strong className="kb-name">{kb.name}</Text>
          <Text className="kb-doc-count">
            <FileTextOutlined /> {kb.docCount} 份文档
          </Text>
        </div>
      </div>
      <Paragraph className="kb-desc">{kb.description}</Paragraph>
      <div className="kb-actions" onClick={(e) => e.stopPropagation()}>
        {isExample ? (
          <Button
            type="primary"
            size="small"
            icon={<EyeOutlined />}
            onClick={(e) => { e.stopPropagation(); onPreview(kb) }}
            className="press"
          >
            查看示例
          </Button>
        ) : (
          <>
            <Button
              size="small"
              icon={<EyeOutlined />}
              onClick={(e) => { e.stopPropagation(); onOpen(kb) }}
              className="press"
            >
              查看文档
            </Button>
            <Button
              type="primary"
              size="small"
              icon={<CloudUploadOutlined />}
              onClick={(e) => { e.stopPropagation(); onOpen(kb) }}
              className="press"
            >
              上传文档
            </Button>
          </>
        )}
        {isPersonal && (
          <Popconfirm
            title="确定删除这个知识库？"
            description="删除后知识库及其所有文档将无法恢复。"
            onConfirm={(e) => { e?.stopPropagation(); onDelete(kb) }}
            okText="删除"
            cancelText="取消"
            okButtonProps={{ danger: true }}
          >
            <Button
              size="small"
              danger
              icon={<DeleteOutlined />}
              onClick={(e) => e.stopPropagation()}
              className="press"
            >
              删除
            </Button>
          </Popconfirm>
        )}
      </div>
    </Card>
  )
}

export default function KnowledgePage() {
  const [activeTab, setActiveTab] = useState('enterprise')
  const [status, setStatus] = useState<RagStatus>({ kbCount: 0, documentCount: 0, embeddingDimensions: 0 })
  const [allKbs, setAllKbs] = useState<KbItem[]>([])
  const [loading, setLoading] = useState(false)
  const [detailKb, setDetailKb] = useState<KbItem | null>(null)
  const [detailDocs, setDetailDocs] = useState<KbDoc[]>([])
  const [detailLoading, setDetailLoading] = useState(false)
  const [uploading, setUploading] = useState(false)
  const [createModalOpen, setCreateModalOpen] = useState(false)
  const [previewModalOpen, setPreviewModalOpen] = useState(false)
  const [previewContent, setPreviewContent] = useState('')
  const [previewTitle, setPreviewTitle] = useState('')
  const [previewLoading, setPreviewLoading] = useState(false)
  const [createForm] = Form.useForm()
  const [selectedEmoji, setSelectedEmoji] = useState('📚')

  const fetchStatus = useCallback(async () => {
    try {
      const s = await getRagStatus()
      setStatus(s)
    } catch {
      // silent
    }
  }, [])

  const fetchKbs = useCallback(async () => {
    setLoading(true)
    try {
      const data = await listKbs()
      setAllKbs(data)
    } catch {
      setAllKbs([])
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    fetchStatus()
    fetchKbs()
  }, [fetchStatus, fetchKbs])

  const enterpriseKbs = allKbs.filter((k) => k.scope === 'public' && !k.name.includes('示例'))
  const exampleKbs = allKbs.filter((k) => k.isSeed && k.name.includes('示例'))
  const personalKbs = allKbs.filter((k) => k.scope === 'personal')

  const openDetail = async (kb: KbItem) => {
    setDetailKb(kb)
    setDetailDocs([])
    setDetailLoading(true)
    try {
      const docs = await listKbDocs(kb.id)
      setDetailDocs(docs)
    } catch {
      setDetailDocs([])
    } finally {
      setDetailLoading(false)
    }
  }

  const closeDetail = () => {
    setDetailKb(null)
    setDetailDocs([])
  }

  const handleUpload = async (options: any) => {
    const { file, onSuccess, onError } = options
    if (!detailKb) return
    setUploading(true)
    try {
      await uploadKbDoc(detailKb.id, file)
      message.success(`${file.name} 上传成功`)
      onSuccess?.()
      const docs = await listKbDocs(detailKb.id)
      setDetailDocs(docs)
      fetchStatus()
      fetchKbs()
    } catch (e: any) {
      message.error(`上传失败: ${e.message || '请检查文件格式'}`)
      onError?.(e)
    } finally {
      setUploading(false)
    }
  }

  const handleDelete = async (kb: KbItem) => {
    try {
      await deleteKb(kb.id)
      message.success(`已删除「${kb.name}」`)
      if (detailKb?.id === kb.id) closeDetail()
      fetchKbs()
      fetchStatus()
    } catch {
      message.error('删除失败')
    }
  }

  const handlePreview = async (kb: KbItem) => {
    setPreviewModalOpen(true)
    setPreviewTitle(kb.name)
    setPreviewContent('')
    setPreviewLoading(true)
    try {
      const res = await getExamplePreview()
      setPreviewContent(res.content)
    } catch {
      setPreviewContent('**加载预览内容失败**，请稍后重试。')
    } finally {
      setPreviewLoading(false)
    }
  }

  const handleCreateKb = async () => {
    try {
      const values = await createForm.validateFields()
      await createKb({
        name: values.name,
        description: values.description || '',
        icon: selectedEmoji,
        scope: 'personal',
      })
      message.success('知识库创建成功')
      setCreateModalOpen(false)
      createForm.resetFields()
      setSelectedEmoji('📚')
      fetchKbs()
      fetchStatus()
    } catch {
      // validation or request error
    }
  }

  return (
    <div className="knowledge-page">
      <Card className="knowledge-hero-card anim-fade-in">
        <div className="knowledge-hero-content">
          <div className="knowledge-hero-left">
            <div className="knowledge-hero-icon">
              <BookOutlined />
            </div>
            <div>
              <Title level={4} className="knowledge-hero-title">企业知识库</Title>
              <Paragraph className="knowledge-hero-desc">
                上传业务资料，让 AI 回答更准确。无需关心技术细节，只需上传文档即可。
              </Paragraph>
            </div>
          </div>
          <div className="knowledge-stats-row">
            <div className="knowledge-stat-block">
              <div className="stat-value">{status.kbCount ?? allKbs.length}</div>
              <div className="stat-label">知识库数量</div>
            </div>
            <div className="knowledge-stat-block">
              <div className="stat-value">{status.documentCount}</div>
              <div className="stat-label">文档总数</div>
            </div>
          </div>
        </div>
      </Card>

      <Card className="knowledge-main-card anim-fade-in">
        <div className="knowledge-toolbar">
          <Space>
            <Button
              icon={<ReloadOutlined />}
              onClick={() => { fetchKbs(); fetchStatus() }}
              loading={loading}
              className="press"
            >
              刷新
            </Button>
            {activeTab === 'personal' && (
              <Button
                type="primary"
                icon={<PlusOutlined />}
                onClick={() => setCreateModalOpen(true)}
                className="press"
              >
                新建知识库
              </Button>
            )}
          </Space>
        </div>

        <Spin spinning={loading}>
          <Tabs activeKey={activeTab} onChange={setActiveTab} className="knowledge-tabs">
            <TabPane
              tab={<span><GlobalOutlined /> 企业知识库 ({enterpriseKbs.length})</span>}
              key="enterprise"
            >
              <List
                grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
                dataSource={enterpriseKbs}
                renderItem={(kb) => (
                  <List.Item>
                    <KbCard kb={kb} onOpen={openDetail} onDelete={handleDelete} onPreview={handlePreview} />
                  </List.Item>
                )}
                locale={{ emptyText: <Empty description="暂无企业知识库，管理员可在后台添加" /> }}
              />
            </TabPane>
            <TabPane
              tab={<span><StarOutlined /> 示例文档 ({exampleKbs.length})</span>}
              key="example"
            >
              <List
                grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
                dataSource={exampleKbs}
                renderItem={(kb) => (
                  <List.Item>
                    <KbCard kb={kb} onOpen={openDetail} onDelete={handleDelete} onPreview={handlePreview} />
                  </List.Item>
                )}
                locale={{ emptyText: <Empty description="暂无示例文档" /> }}
              />
            </TabPane>
            <TabPane
              tab={<span><UserOutlined /> 我的知识库 ({personalKbs.length})</span>}
              key="personal"
            >
              <List
                grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
                dataSource={personalKbs}
                renderItem={(kb) => (
                  <List.Item>
                    <KbCard kb={kb} onOpen={openDetail} onDelete={handleDelete} onPreview={handlePreview} />
                  </List.Item>
                )}
                locale={{ emptyText: <Empty description="尚未创建个人知识库，点击右上角「新建知识库」开始" /> }}
              />
            </TabPane>
          </Tabs>
        </Spin>
      </Card>

      <Drawer
        title={detailKb?.name || ''}
        placement="right"
        open={!!detailKb}
        onClose={closeDetail}
        width={640}
        className="kb-detail-drawer"
        destroyOnHidden
      >
        {detailKb && (
          <div className="kb-detail-body">
            <div className="kb-detail-header">
              <div className="kb-detail-icon">{detailKb.icon || '📚'}</div>
              <div className="kb-detail-info">
                <div className="kb-detail-name">{detailKb.name}</div>
                <p className="kb-detail-desc">{detailKb.description || '暂无描述'}</p>
              </div>
            </div>

            <div className="kb-detail-section">
              <Text strong className="kb-detail-section-title">
                <FileTextOutlined /> 文档列表（{detailDocs.length}）
              </Text>
              <Spin spinning={detailLoading}>
                <div className="kb-doc-list">
                  {detailDocs.length === 0 && !detailLoading ? (
                    <Empty description="暂无文档，请上传" />
                  ) : (
                    detailDocs.map((doc) => (
                      <div key={doc.id} className="kb-doc-item">
                        <div className="kb-doc-item-left">
                          <span className="kb-doc-icon">{getFileIcon(doc.filename)}</span>
                          <Text className="kb-doc-name">{doc.filename}</Text>
                        </div>
                        {doc.updatedAt && (
                          <Text className="kb-doc-meta">{doc.updatedAt}</Text>
                        )}
                      </div>
                    ))
                  )}
                </div>
              </Spin>
            </div>

            <div className="kb-detail-section">
              <Text strong className="kb-detail-section-title">
                <CloudUploadOutlined /> 上传文档
              </Text>
              <Dragger
                name="file"
                multiple
                accept=".txt,.md,.pdf,.doc,.docx"
                customRequest={handleUpload}
                showUploadList={false}
                disabled={uploading}
                className="kb-upload-dragger"
              >
                <p className="ant-upload-drag-icon">
                  <InboxOutlined />
                </p>
                <p className="ant-upload-text">
                  {uploading ? '上传中…' : '点击或拖拽文件到此区域上传'}
                </p>
                <p className="ant-upload-hint">
                  支持 TXT / Markdown / PDF / Word 文档（doc/docx），可同时上传多个文件
                </p>
              </Dragger>
            </div>
          </div>
        )}
      </Drawer>

      <Modal
        title="新建知识库"
        open={createModalOpen}
        onOk={handleCreateKb}
        onCancel={() => { setCreateModalOpen(false); createForm.resetFields(); setSelectedEmoji('📚') }}
        okText="创建"
        cancelText="取消"
        destroyOnHidden
      >
        <Form form={createForm} layout="vertical" preserve={false}>
          <Form.Item label="图标">
            <div className="kb-emoji-picker">
              {EMOJI_OPTIONS.map((emoji) => (
                <button
                  key={emoji}
                  type="button"
                  className={`kb-emoji-btn ${selectedEmoji === emoji ? 'selected' : ''}`}
                  onClick={() => setSelectedEmoji(emoji)}
                >
                  {emoji}
                </button>
              ))}
            </div>
          </Form.Item>
          <Form.Item
            name="name"
            label="知识库名称"
            rules={[{ required: true, message: '请输入知识库名称' }]}
          >
            <Input placeholder="例如：产品手册" maxLength={50} />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea
              placeholder="简要描述这个知识库的用途（选填）"
              rows={3}
              maxLength={200}
              showCount
            />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title={previewTitle}
        open={previewModalOpen}
        onCancel={() => setPreviewModalOpen(false)}
        footer={[
          <Button key="close" onClick={() => setPreviewModalOpen(false)} className="press">
            关闭
          </Button>,
        ]}
        width={720}
        destroyOnHidden
      >
        <Spin spinning={previewLoading}>
          <div className="kb-preview-body">
            <ReactMarkdown>{previewContent}</ReactMarkdown>
          </div>
        </Spin>
      </Modal>
    </div>
  )
}
