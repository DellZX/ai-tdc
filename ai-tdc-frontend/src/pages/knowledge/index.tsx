import { useEffect, useState, useCallback } from 'react'
import {
  Card,
  Input,
  Button,
  Typography,
  Space,
  Upload,
  Statistic,
  message,
  Spin,
  Table,
  Tag,
  Tooltip,
  Alert,
} from 'antd'
import {
  InboxOutlined,
  DeleteOutlined,
  CloudUploadOutlined,
  DatabaseOutlined,
  FileTextOutlined,
  ReloadOutlined,
  InfoCircleOutlined,
} from '@ant-design/icons'
import type { ColumnsType } from 'antd/es/table'
import {
  uploadText,
  uploadFile,
  getRagStatus,
  clearRag,
  type RagStatus,
} from '../../services/rag'
import './knowledge.css'

const { TextArea } = Input
const { Title, Text } = Typography
const { Dragger } = Upload

interface DocumentItem {
  id: string
  source: string
  chunkIndex: number
  updatedAt: string
  scope: 'public' | 'personal'
}

export default function KnowledgePage() {
  const [status, setStatus] = useState<RagStatus | null>(null)
  const [textInput, setTextInput] = useState('')
  const [uploading, setUploading] = useState(false)
  const [loading, setLoading] = useState(false)
  const [scope, setScope] = useState<'public' | 'personal'>('personal')

  const fetchStatus = useCallback(async () => {
    setLoading(true)
    try {
      const data = await getRagStatus()
      setStatus(data)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    fetchStatus()
  }, [fetchStatus])

  const handleUploadText = async () => {
    if (!textInput.trim()) {
      message.warning('请输入文本内容')
      return
    }
    setUploading(true)
    try {
      const result = await uploadText(textInput)
      message.success(result)
      setTextInput('')
      fetchStatus()
    } catch {
      message.error('上传失败')
    } finally {
      setUploading(false)
    }
  }

  const handleUploadFile = async (file: File) => {
    setUploading(true)
    try {
      const result = await uploadFile(file)
      message.success(result)
      fetchStatus()
    } catch {
      message.error('文件上传失败')
    } finally {
      setUploading(false)
    }
    return false
  }

  const handleClear = async () => {
    try {
      const result = await clearRag()
      message.success(result)
      fetchStatus()
    } catch {
      message.error('清空失败')
    }
  }

  const columns: ColumnsType<DocumentItem> = [
    { title: '来源', dataIndex: 'source', key: 'source', ellipsis: true },
    {
      title: '范围',
      dataIndex: 'scope',
      key: 'scope',
      width: 100,
      render: (s: string) => (
        <Tag className={s === 'public' ? 'scope-public' : 'scope-personal'}>
          {s === 'public' ? '公用' : '个人'}
        </Tag>
      ),
    },
    { title: '分片', dataIndex: 'chunkIndex', key: 'chunkIndex', width: 80 },
    { title: '更新时间', dataIndex: 'updatedAt', key: 'updatedAt', width: 180 },
  ]

  const documents: DocumentItem[] = [] // TODO: 后端提供列表接口后替换

  return (
    <div className="knowledge-page">
      <Card className="knowledge-hero-card anim-fade-in">
        <div className="knowledge-hero-content">
          <div className="knowledge-hero-icon">
            <DatabaseOutlined />
          </div>
          <div>
            <Title level={4} className="knowledge-hero-title">知识库管理</Title>
            <Text className="knowledge-hero-desc">
              上传文档到向量库,AI 在「对话 → 知识库」模式中可基于文档内容回答。
            </Text>
          </div>
        </div>
      </Card>

      <Alert
        type="info"
        showIcon
        icon={<InfoCircleOutlined />}
        message="什么是向量维度？"
        description={
          <span>
            文本被 Embedding 模型转换为一组数值向量，<b>向量维度</b>即这组向量的长度（如 1536）。
            维度越高，语义表达越精细，检索准确度通常越好，但占用存储和计算资源也更多。
            当前默认使用 OpenAI <code>text-embedding-ada-002</code> 模型（1536 维）。在「对话」中切换到知识库模式提问，AI 会先从向量库检索最相关的文档片段，再基于片段生成回答。
          </span>
        }
        className="knowledge-info-alert"
      />

      <div className="knowledge-grid">
        <Card className="knowledge-upload-card anim-fade-in" title="上传文档">
          <Space direction="vertical" className="knowledge-upload-body" size="large">
            <div className="knowledge-scope-row">
              <Text strong>文档范围</Text>
              <Space>
                <Button
                  type={scope === 'personal' ? 'primary' : 'default'}
                  onClick={() => setScope('personal')}
                  className="press"
                >
                  个人
                </Button>
                <Button
                  type={scope === 'public' ? 'primary' : 'default'}
                  onClick={() => setScope('public')}
                  className="press"
                >
                  公用
                </Button>
              </Space>
            </div>

            <div>
              <Text strong className="knowledge-section-title">
                <CloudUploadOutlined /> 上传文本
              </Text>
              <TextArea
                value={textInput}
                onChange={(e) => setTextInput(e.target.value)}
                rows={5}
                placeholder="粘贴文本内容,将自动分割并嵌入到向量库"
                maxLength={50000}
                className="knowledge-textarea"
              />
              <Button
                type="primary"
                onClick={handleUploadText}
                loading={uploading}
                block
                className="knowledge-upload-btn press"
              >
                上传文本
              </Button>
            </div>

            <div>
              <Text strong className="knowledge-section-title">
                <InboxOutlined /> 上传文件
              </Text>
              <Dragger
                accept=".txt,.md,.csv"
                showUploadList={false}
                beforeUpload={handleUploadFile}
                className="knowledge-dragger"
              >
                <p className="knowledge-drag-icon">
                  <InboxOutlined />
                </p>
                <p className="knowledge-drag-text">点击或拖拽文件上传</p>
                <p className="knowledge-drag-hint">支持 txt / md / csv 格式</p>
              </Dragger>
            </div>
          </Space>
        </Card>

        <Card
          className="knowledge-stats-card anim-fade-in"
          title="统计"
          extra={
            <Button
              icon={<ReloadOutlined />}
              onClick={fetchStatus}
              loading={loading}
              className="press"
            >
              刷新
            </Button>
          }
        >
          <Spin spinning={loading}>
            <div className="knowledge-stats-grid">
              <div className="knowledge-stat-item">
                <FileTextOutlined className="knowledge-stat-icon" />
                <div>
                  <div className="knowledge-stat-value">{status?.documentCount ?? 0}</div>
                  <div className="knowledge-stat-label">文档数</div>
                </div>
              </div>
              <div className="knowledge-stat-item">
                <DatabaseOutlined className="knowledge-stat-icon" />
                <div>
                  <Tooltip title="向量维度 = 文本被 Embedding 后的数值向量长度，决定语义表达精度。1536 是 OpenAI ada-002 的默认值。">
                    <div className="knowledge-stat-value">
                      {status?.embeddingDimensions ?? 1536}
                      <InfoCircleOutlined className="knowledge-stat-info" />
                    </div>
                  </Tooltip>
                  <div className="knowledge-stat-label">向量维度</div>
                </div>
              </div>
            </div>
            <Button
              icon={<DeleteOutlined />}
              onClick={handleClear}
              danger
              block
              className="knowledge-clear-btn press"
            >
              清空知识库
            </Button>
          </Spin>
        </Card>
      </div>

      <Card className="knowledge-list-card anim-fade-in" title="文档列表">
        <Table
          columns={columns}
          dataSource={documents}
          rowKey="id"
          size="small"
          pagination={false}
          locale={{ emptyText: '暂无文档' }}
        />
      </Card>
    </div>
  )
}
