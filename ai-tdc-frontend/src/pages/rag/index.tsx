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

const { TextArea } = Input
const { Title, Text } = Typography
const { Dragger } = Upload

interface ChatMessage {
  key: string
  role: 'user' | 'ai'
  content: string
}

/**
 * RAG 知识库页面
 */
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
    return false // 阻止 antd 默认上传行为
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
        { key: aiKey, role: 'ai' as const, content: '请求失败，请重试' },
      ])
    } finally {
      setStreaming(false)
      setAiContent('')
      setQuery('')
    }
  }

  return (
    <div style={{ display: 'flex', gap: 16, height: 'calc(100vh - 112px)' }}>
      <Card
        title={<Title level={5}>知识库管理</Title>}
        style={{ width: 380, overflow: 'auto' }}
      >
        <Space direction="vertical" style={{ width: '100%' }} size="middle">
          <Card size="small">
            <Space>
              <Statistic
                title="文档数"
                value={status?.documentCount ?? 0}
                prefix={<DatabaseOutlined />}
              />
              <Statistic
                title="向量维度"
                value={status?.embeddingDimensions ?? 0}
              />
            </Space>
            <Button
              size="small"
              icon={<DeleteOutlined />}
              onClick={handleClear}
              danger
              style={{ marginTop: 8 }}
            >
              清空知识库
            </Button>
          </Card>

          <div>
            <Text strong>上传文本</Text>
            <TextArea
              value={textInput}
              onChange={(e) => setTextInput(e.target.value)}
              rows={5}
              placeholder="粘贴文本内容，将自动分割并嵌入到向量库"
              maxLength={50000}
              style={{ marginTop: 8 }}
            />
            <Button
              type="primary"
              onClick={handleUploadText}
              loading={uploading}
              style={{ marginTop: 8 }}
              block
            >
              上传文本
            </Button>
          </div>

          <div>
            <Text strong>上传文件</Text>
            <Dragger
              accept=".txt,.md,.csv"
              showUploadList={false}
              beforeUpload={handleUploadFile}
              style={{ marginTop: 8 }}
            >
              <p className="ant-upload-drag-icon">
                <InboxOutlined />
              </p>
              <p className="ant-upload-text">点击或拖拽文件上传</p>
              <p className="ant-upload-hint">支持 txt / md / csv 格式</p>
            </Dragger>
          </div>
        </Space>
      </Card>

      <Card
        title={<Title level={5}>知识库问答</Title>}
        style={{ flex: 1, overflow: 'auto', display: 'flex', flexDirection: 'column' }}
        bodyStyle={{ flex: 1, display: 'flex', flexDirection: 'column', padding: 0 }}
      >
        <div style={{ flex: 1, overflow: 'auto', padding: 16 }}>
          {messages.length === 0 && !streaming ? (
            <div style={{ textAlign: 'center', marginTop: 80 }}>
              <Text type="secondary">
                上传文档到知识库后，在此提问获取基于文档的 AI 回答
              </Text>
            </div>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              {messages.map((msg) => (
                <Bubble
                  key={msg.key}
                  placement={msg.role === 'user' ? 'end' : 'start'}
                  content={msg.content}
                  variant={msg.role === 'user' ? 'shadow' : 'filled'}
                  shape="round"
                />
              ))}
              {streaming && (
                <Bubble
                  placement="start"
                  content={aiContent || '思考中...'}
                  streaming={!!aiContent}
                  loading={!aiContent}
                  variant="filled"
                  shape="round"
                />
              )}
            </div>
          )}
        </div>

        <div style={{ padding: 16, borderTop: '1px solid #f0f0f0' }}>
          <Space.Compact style={{ width: '100%' }}>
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
            />
            <Button
              type="primary"
              icon={<SendOutlined />}
              onClick={handleChat}
              loading={streaming}
              disabled={!query.trim()}
            >
              发送
            </Button>
          </Space.Compact>
        </div>
      </Card>
    </div>
  )
}
