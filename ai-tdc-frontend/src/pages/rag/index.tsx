import { useState, useRef, useEffect, useCallback } from 'react'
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
} from 'antd'
import {
  InboxOutlined,
  DeleteOutlined,
  SendOutlined,
  DatabaseOutlined,
  FileTextOutlined,
  CloudUploadOutlined,
} from '@ant-design/icons'
import { Bubble } from '@ant-design/x'
import {
  uploadText,
  uploadFile,
  getRagStatus,
  clearRag,
  ragChat,
  type RagStatus,
} from '../../services/rag'
import './rag.css'

const { TextArea } = Input
const { Title, Text } = Typography
const { Dragger } = Upload

interface ChatMessage {
  key: string
  role: 'user' | 'ai'
  content: string
}

export default function RagPage() {
  const [status, setStatus] = useState<RagStatus | null>(null)
  const [textInput, setTextInput] = useState('')
  const [uploading, setUploading] = useState(false)
  const [query, setQuery] = useState('')
  const [messages, setMessages] = useState<ChatMessage[]>([])
  const [streaming, setStreaming] = useState(false)
  const [aiContent, setAiContent] = useState('')
  const cancelRef = useRef(false)
  const msgIdRef = useRef(0)

  const fetchStatus = useCallback(async () => {
    try {
      const data = await getRagStatus()
      setStatus(data)
    } catch {
      // 静默处理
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

  const handleChat = async () => {
    if (!query.trim()) return
    const userMsg: ChatMessage = {
      key: String(++msgIdRef.current),
      role: 'user',
      content: query,
    }
    setMessages((prev) => [...prev, userMsg])
    setStreaming(true)
    setAiContent('')
    cancelRef.current = false
    const aiKey = String(++msgIdRef.current)

    try {
      let content = ''
      for await (const chunk of ragChat(query)) {
        if (cancelRef.current) break
        content += chunk
        setAiContent(content)
      }
      setMessages((prev) => [
        ...prev,
        { key: aiKey, role: 'ai' as const, content: content || '（无回复）' },
      ])
    } catch {
      setMessages((prev) => [
        ...prev,
        { key: aiKey, role: 'ai' as const, content: '请求失败,请重试' },
      ])
    } finally {
      setStreaming(false)
      setAiContent('')
      setQuery('')
    }
  }

  return (
    <div className="rag-page">
      <Card className="rag-sidebar" title={<Title level={5}>知识库</Title>}>
        <Space direction="vertical" className="rag-sidebar-body" size="large">
          <div className="rag-stats anim-fade-in">
            <div className="rag-stat-item">
              <DatabaseOutlined className="rag-stat-icon" />
              <div>
                <div className="rag-stat-value">{status?.documentCount ?? 0}</div>
                <div className="rag-stat-label">文档数</div>
              </div>
            </div>
            <div className="rag-stat-item">
              <FileTextOutlined className="rag-stat-icon" />
              <div>
                <div className="rag-stat-value">{status?.embeddingDimensions ?? 1536}</div>
                <div className="rag-stat-label">向量维度</div>
              </div>
            </div>
            <Button
              size="small"
              icon={<DeleteOutlined />}
              onClick={handleClear}
              danger
              block
              className="rag-clear-btn press"
            >
              清空知识库
            </Button>
          </div>

          <div className="rag-section anim-fade-in" style={{ animationDelay: '80ms' }}>
            <Text strong className="rag-section-title">
              <CloudUploadOutlined /> 上传文本
            </Text>
            <TextArea
              value={textInput}
              onChange={(e) => setTextInput(e.target.value)}
              rows={5}
              placeholder="粘贴文本内容,将自动分割并嵌入到向量库"
              maxLength={50000}
              className="rag-textarea"
            />
            <Button
              type="primary"
              onClick={handleUploadText}
              loading={uploading}
              block
              className="rag-upload-btn press"
            >
              上传文本
            </Button>
          </div>

          <div className="rag-section anim-fade-in" style={{ animationDelay: '160ms' }}>
            <Text strong className="rag-section-title">
              <InboxOutlined /> 上传文件
            </Text>
            <Dragger
              accept=".txt,.md,.csv"
              showUploadList={false}
              beforeUpload={handleUploadFile}
              className="rag-dragger"
            >
              <p className="rag-drag-icon">
                <InboxOutlined />
              </p>
              <p className="rag-drag-text">点击或拖拽文件上传</p>
              <p className="rag-drag-hint">支持 txt / md / csv 格式</p>
            </Dragger>
          </div>
        </Space>
      </Card>

      <Card className="rag-chat-card" title={<Title level={5}>知识库问答</Title>}>
        <div className="rag-chat-body">
          {messages.length === 0 && !streaming ? (
            <div className="rag-welcome anim-fade-in-scale">
              <div className="rag-welcome-glow" />
              <div className="rag-welcome-icon">
                <FileTextOutlined />
              </div>
              <Title level={4} className="rag-welcome-title">基于文档提问</Title>
              <Text className="rag-welcome-desc">
                上传文档到 PostgreSQL + pgvector 向量库后,在此提问获取基于文档的 AI 回答
              </Text>
            </div>
          ) : (
            <div className="rag-messages">
              <Bubble.List
                items={messages.map((msg) => ({
                  key: msg.key,
                  role: msg.role,
                  content: msg.content,
                  placement: msg.role === 'user' ? ('end' as const) : ('start' as const),
                  variant: msg.role === 'user' ? ('shadow' as const) : ('filled' as const),
                  shape: 'round' as const,
                }))}
                autoScroll
                className="rag-bubble-list"
              />
              {streaming && (
                <div className="rag-streaming-bubble">
                  <Bubble
                    placement="start"
                    content={aiContent || '思考中...'}
                    streaming={!!aiContent}
                    loading={!aiContent}
                    variant="filled"
                    shape="round"
                  />
                </div>
              )}
            </div>
          )}
        </div>

        <div className="rag-chat-footer">
          <div className="rag-input-card anim-slide-right">
            <Space.Compact className="rag-input-compact">
              <TextArea
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="基于知识库提问..."
                autoSize={{ minRows: 1, maxRows: 4 }}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault()
                    handleChat()
                  }
                }}
                disabled={streaming}
                className="rag-query-input"
              />
              <Button
                type="primary"
                icon={<SendOutlined />}
                onClick={handleChat}
                loading={streaming}
                disabled={!query.trim()}
                className="rag-send-btn press"
              >
                发送
              </Button>
            </Space.Compact>
          </div>
        </div>
      </Card>
    </div>
  )
}
