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
  DownloadOutlined,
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
  getDocContent,
  downloadDoc,
  deleteKbDoc,
} from '../../services/rag'
import type { KbDoc, KbItem, RagStatus } from '../../services/rag.data'
import { EMOJI_OPTIONS } from './data'
import { getErrorMessage } from '../../utils/error'
import type { UploadProps } from 'antd'
import './knowledge.css'

/** antd Upload.customRequest 回调参数类型 */
type UploadRequestOption = Parameters<NonNullable<UploadProps['customRequest']>>[0]

const { Title, Paragraph, Text } = Typography
const { TabPane } = Tabs
const { Dragger } = Upload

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
  // 文档内容预览(查看文档全文)
  const [docPreviewOpen, setDocPreviewOpen] = useState(false)
  const [docPreviewTitle, setDocPreviewTitle] = useState('')
  const [docPreviewContent, setDocPreviewContent] = useState('')
  const [docPreviewLoading, setDocPreviewLoading] = useState(false)
  const [docPreviewMeta, setDocPreviewMeta] = useState<{ chunkCount: number; filename: string } | null>(null)
  const [downloadingFile, setDownloadingFile] = useState<string | null>(null)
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

  const handleUpload = async (options: UploadRequestOption) => {
    const { file, onSuccess, onError } = options
    // file 在自定义上传场景下始终是 RcFile(File 子类),用类型守卫收敛类型
    if (!(file instanceof File)) {
      message.error('上传失败:文件格式不正确')
      return
    }
    if (!detailKb) return
    setUploading(true)
    try {
      await uploadKbDoc(detailKb.id, file)
      message.success(`${file.name} 上传成功`)
      // onSuccess 第一个参数为响应体,这里无返回体,传 undefined
      onSuccess?.(undefined, file)
      const docs = await listKbDocs(detailKb.id)
      setDetailDocs(docs)
      fetchStatus()
      fetchKbs()
    } catch (e: unknown) {
      message.error(`上传失败: ${getErrorMessage(e, '请检查文件格式')}`)
      // onError 期望 Error 类型,这里安全转换
      onError?.(e instanceof Error ? e : new Error(getErrorMessage(e)))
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

  // 查看文档全文:调用后端拼接分块返回
  const handleViewDoc = async (filename: string) => {
    if (!detailKb) return
    setDocPreviewOpen(true)
    setDocPreviewTitle(filename)
    setDocPreviewContent('')
    setDocPreviewLoading(true)
    setDocPreviewMeta(null)
    try {
      const res = await getDocContent(detailKb.id, filename)
      setDocPreviewContent(res.content || '*文档内容为空*')
      setDocPreviewMeta({ chunkCount: res.chunkCount, filename: res.filename })
    } catch (e: unknown) {
      setDocPreviewContent(`**加载文档内容失败**:${getErrorMessage(e, '请稍后重试')}`)
    } finally {
      setDocPreviewLoading(false)
    }
  }

  // 下载文档:触发浏览器下载分块拼接后的文本
  const handleDownloadDoc = async (filename: string) => {
    if (!detailKb) return
    setDownloadingFile(filename)
    try {
      downloadDoc(detailKb.id, filename)
      message.success(`正在下载: ${filename}`)
    } catch (e: unknown) {
      message.error(`下载失败: ${getErrorMessage(e, '请稍后重试')}`)
    } finally {
      setDownloadingFile(null)
    }
  }

  // 删除知识库中的单个文档(按文件名删除所有分块)
  const handleDeleteDoc = async (filename: string) => {
    if (!detailKb) return
    try {
      await deleteKbDoc(detailKb.id, filename)
      message.success(`已删除「${filename}」`)
      // 刷新文档列表与统计
      const docs = await listKbDocs(detailKb.id)
      setDetailDocs(docs)
      fetchStatus()
      fetchKbs()
    } catch {
      message.error('删除失败')
    }
  }

  // 格式化字符数:超过 1000 显示 k
  const formatChars = (n?: number) => {
    if (!n) return ''
    if (n >= 1000) return `${(n / 1000).toFixed(1)}k 字`
    return `${n} 字`
  }

  // 格式化时间:只取日期部分
  const formatDate = (s?: string) => {
    if (!s) return ''
    return s.length > 10 ? s.substring(0, 10) : s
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
                        <div
                          className="kb-doc-item-left kb-doc-clickable"
                          onClick={() => handleViewDoc(doc.filename)}
                          title="点击查看文档全文"
                        >
                          <span className="kb-doc-icon">{getFileIcon(doc.filename)}</span>
                          <div className="kb-doc-info">
                            <Text className="kb-doc-name">{doc.filename}</Text>
                            <div className="kb-doc-submeta">
                              {doc.chunkCount != null && <span>{doc.chunkCount} 分块</span>}
                              {formatChars(doc.totalChars) && <span>· {formatChars(doc.totalChars)}</span>}
                              {formatDate(doc.updatedAt) && <span>· {formatDate(doc.updatedAt)}</span>}
                            </div>
                          </div>
                        </div>
                        <Space size={4} className="kb-doc-actions">
                          <Button
                            type="text"
                            size="small"
                            icon={<EyeOutlined />}
                            onClick={() => handleViewDoc(doc.filename)}
                            title="查看全文"
                          />
                          <Button
                            type="text"
                            size="small"
                            icon={<DownloadOutlined />}
                            onClick={() => handleDownloadDoc(doc.filename)}
                            loading={downloadingFile === doc.filename}
                            title="下载文本"
                          />
                          {detailKb.isSeed ? null : (
                            <Popconfirm
                              title={`删除「${doc.filename}」？`}
                              description="将删除该文件的所有分块,不可恢复。"
                              onConfirm={() => handleDeleteDoc(doc.filename)}
                              okText="删除"
                              cancelText="取消"
                              okButtonProps={{ danger: true }}
                            >
                              <Button
                                type="text"
                                size="small"
                                danger
                                icon={<DeleteOutlined />}
                                title="删除文档"
                              />
                            </Popconfirm>
                          )}
                        </Space>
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

      {/* 文档全文预览:展示该文件所有分块拼接后的完整内容 */}
      <Modal
        title={
          <Space>
            <FileTextOutlined />
            <span>{docPreviewTitle}</span>
            {docPreviewMeta && (
              <Text type="secondary" style={{ fontSize: 12, fontWeight: 'normal' }}>
                ({docPreviewMeta.chunkCount} 个分块)
              </Text>
            )}
          </Space>
        }
        open={docPreviewOpen}
        onCancel={() => setDocPreviewOpen(false)}
        footer={[
          <Button
            key="download"
            icon={<DownloadOutlined />}
            onClick={() => docPreviewMeta && handleDownloadDoc(docPreviewMeta.filename)}
            className="press"
          >
            下载文本
          </Button>,
          <Button key="close" onClick={() => setDocPreviewOpen(false)} className="press">
            关闭
          </Button>,
        ]}
        width={900}
        destroyOnHidden
      >
        <Spin spinning={docPreviewLoading}>
          <div className="kb-doc-preview-body">
            <ReactMarkdown>{docPreviewContent}</ReactMarkdown>
          </div>
        </Spin>
      </Modal>
    </div>
  )
}
