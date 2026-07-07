import { useMemo, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { Avatar, Space, Tag, Tooltip, Typography } from 'antd'
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  LoadingOutlined,
  RobotOutlined,
  ToolOutlined,
  UserOutlined,
} from '@ant-design/icons'
import { Bubble, Conversations, Sender } from '@ant-design/x'
import { streamMessage } from '../../services/chat'
import type { ToolCallInfo, ToolCallStatus } from '../../services/chat'
import './chat.css'

const { Text, Title } = Typography

interface ChatMessage {
  key: string
  role: 'user' | 'ai'
  content: string
  loading?: boolean
  streaming?: boolean
  /** AI 消息关联的工具调用列表 */
  toolCalls?: ToolCallInfo[]
}

interface Conversation {
  key: string
  label: string
  messages: ChatMessage[]
}

/** 流式输出时的打字机动画配置 */
const STREAMING_TYPING = { effect: 'typing', step: 5, interval: 30 } as const

/** 工具调用状态对应的图标、标签与 Tag 颜色 */
const TOOL_STATUS_META: Record<
  ToolCallStatus,
  { icon: ReactNode; color: string; label: string }
> = {
  running: {
    icon: <LoadingOutlined spin />,
    color: 'processing',
    label: '调用中',
  },
  success: {
    icon: <CheckCircleOutlined />,
    color: 'success',
    label: '完成',
  },
  error: {
    icon: <CloseCircleOutlined />,
    color: 'error',
    label: '失败',
  },
}

/**
 * 工具调用状态卡片。
 * 在 AI 回复气泡的 header 中展示，显示工具名称与调用状态。
 */
function ToolCallCard({ toolCalls }: { toolCalls: ToolCallInfo[] }) {
  return (
    <Space size={4} wrap style={{ marginBottom: 4 }}>
      {toolCalls.map((tc, idx) => {
        const meta = TOOL_STATUS_META[tc.status] ?? TOOL_STATUS_META.running
        const tip = tc.result || tc.args
        const tag = (
          <Tag color={meta.color} bordered={false} style={{ marginInlineEnd: 0 }}>
            <ToolOutlined style={{ marginInlineEnd: 4 }} />
            {tc.toolName}
            <span style={{ marginInline: 4 }}>·</span>
            {meta.icon}
            <span style={{ marginInlineStart: 4 }}>{meta.label}</span>
          </Tag>
        )
        // 有参数/结果时用 Tooltip 展示详情，否则直接渲染 Tag
        return tip ? (
          <Tooltip key={`${tc.toolName}-${idx}`} title={tip}>
            {tag}
          </Tooltip>
        ) : (
          <span key={`${tc.toolName}-${idx}`}>{tag}</span>
        )
      })}
    </Space>
  )
}

/** Bubble.List 角色配置：AI 居左填充态，用户居右阴影态 */
const roles = {
  ai: {
    placement: 'start' as const,
    variant: 'filled' as const,
    shape: 'default' as const,
    avatar: <Avatar icon={<RobotOutlined />} style={{ background: '#1677ff' }} />,
  },
  user: {
    placement: 'end' as const,
    variant: 'shadow' as const,
    shape: 'default' as const,
    avatar: <Avatar icon={<UserOutlined />} style={{ background: '#52c41a' }} />,
  },
}

function ChatPage() {
  const [conversations, setConversations] = useState<Conversation[]>([
    { key: 'conv-1', label: '新对话', messages: [] },
  ])
  const [activeKey, setActiveKey] = useState('conv-1')
  const [inputValue, setInputValue] = useState('')
  const [isStreaming, setIsStreaming] = useState(false)

  const cancelRef = useRef(false)
  const msgIdRef = useRef(0)
  const convIdRef = useRef(1)

  const activeConversation = useMemo(
    () => conversations.find((c) => c.key === activeKey),
    [conversations, activeKey],
  )
  const messages = activeConversation?.messages ?? []

  const genMsgKey = () => `msg-${++msgIdRef.current}`
  const genConvKey = () => `conv-${++convIdRef.current}`

  /** 更新指定对话的消息列表 */
  const updateMessages = (
    convKey: string,
    updater: (msgs: ChatMessage[]) => ChatMessage[],
  ) => {
    setConversations((prev) =>
      prev.map((c) =>
        c.key === convKey ? { ...c, messages: updater(c.messages) } : c,
      ),
    )
  }

  const handleNewConversation = () => {
    // 当前对话为空时直接复用，避免产生大量空对话
    const current = conversations.find((c) => c.key === activeKey)
    if (current && current.messages.length === 0) return
    const newKey = genConvKey()
    setConversations((prev) => [
      { key: newKey, label: '新对话', messages: [] },
      ...prev,
    ])
    setActiveKey(newKey)
  }

  const handleSend = async (message: string) => {
    const trimmed = message.trim()
    if (!trimmed || isStreaming) return

    // 捕获当前对话 key，防止流式过程中切换对话导致消息错位
    const targetKey = activeKey
    const userKey = genMsgKey()
    const aiKey = genMsgKey()
    const isFirstMessage = messages.length === 0

    setInputValue('')
    setIsStreaming(true)

    // 立即追加用户消息与空的 AI 气泡（loading 态）
    updateMessages(targetKey, (prev) => [
      ...prev,
      { key: userKey, role: 'user', content: trimmed },
      { key: aiKey, role: 'ai', content: '', loading: true, streaming: true },
    ])

    // 首条消息时用内容摘要更新对话标签
    if (isFirstMessage) {
      const label = trimmed.length > 20 ? `${trimmed.slice(0, 20)}…` : trimmed
      setConversations((prev) =>
        prev.map((c) => (c.key === targetKey ? { ...c, label } : c)),
      )
    }

    try {
      for await (const event of streamMessage(trimmed)) {
        if (cancelRef.current) break
        updateMessages(targetKey, (prev) =>
          prev.map((m) => {
            if (m.key !== aiKey) return m
            // 文本片段：累加到回复内容
            if (event.type === 'text') {
              return {
                ...m,
                content: m.content + event.content,
                loading: false,
              }
            }
            // 工具调用事件：按 toolName 合并更新（同名视为同一次调用的状态推进）
            const prevCalls = m.toolCalls ?? []
            const next = event.toolCall
            const exists = prevCalls.some((c) => c.toolName === next.toolName)
            const toolCalls = exists
              ? prevCalls.map((c) =>
                  c.toolName === next.toolName ? { ...c, ...next } : c,
                )
              : [...prevCalls, next]
            return { ...m, toolCalls, loading: false }
          }),
        )
      }
    } catch {
      updateMessages(targetKey, (prev) =>
        prev.map((m) =>
          m.key === aiKey
            ? {
                ...m,
                content: m.content || '抱歉，发生错误，请重试。',
                loading: false,
                streaming: false,
              }
            : m,
        ),
      )
    } finally {
      const wasCancelled = cancelRef.current
      cancelRef.current = false
      updateMessages(targetKey, (prev) =>
        prev.map((m) => {
          if (m.key !== aiKey) return m
          const hasToolCalls = (m.toolCalls?.length ?? 0) > 0
          return {
            ...m,
            loading: false,
            streaming: false,
            content:
              m.content ||
              (wasCancelled
                ? '（已取消生成）'
                : hasToolCalls
                  ? ''
                  : '（无响应内容）'),
          }
        }),
      )
      setIsStreaming(false)
    }
  }

  const handleCancel = () => {
    cancelRef.current = true
  }

  // 构建 Bubble.List 数据项
  const bubbleItems = messages.map((m) => ({
    key: m.key,
    role: m.role,
    content: m.content,
    loading: m.role === 'ai' ? m.loading : undefined,
    streaming: m.role === 'ai' ? m.streaming : undefined,
    typing: m.role === 'ai' && m.streaming ? STREAMING_TYPING : undefined,
    // AI 消息存在工具调用时，在气泡正文上方展示工具调用状态卡片
    header:
      m.role === 'ai' && m.toolCalls && m.toolCalls.length > 0 ? (
        <ToolCallCard toolCalls={m.toolCalls} />
      ) : undefined,
  }))

  return (
    <div className="chat-page">
      <aside className="chat-sidebar">
        <div className="chat-sidebar-header">
          <Title level={5} style={{ margin: 0 }}>
            对话列表
          </Title>
        </div>
        <div className="chat-sidebar-body">
          <Conversations
            items={conversations}
            activeKey={activeKey}
            onActiveChange={setActiveKey}
            creation={{ label: '新对话', onClick: handleNewConversation }}
          />
        </div>
      </aside>
      <main className="chat-main">
        <div className="chat-header">
          <Title level={5} style={{ margin: 0 }}>
            AI-TDC 智能助手
          </Title>
          <Text type="secondary">基于大模型的智能对话</Text>
        </div>
        <div className="chat-body">
          {messages.length === 0 ? (
            <div className="chat-welcome">
              <RobotOutlined className="chat-welcome-icon" />
              <Title level={3} style={{ marginBottom: 4 }}>
                你好，有什么可以帮你？
              </Title>
              <Text type="secondary">在下方输入框输入问题开始对话</Text>
            </div>
          ) : (
            <Bubble.List
              items={bubbleItems}
              role={roles}
              autoScroll
              style={{ height: '100%' }}
            />
          )}
        </div>
        <div className="chat-footer">
          <Sender
            value={inputValue}
            onChange={setInputValue}
            loading={isStreaming}
            onSubmit={handleSend}
            onCancel={handleCancel}
            placeholder="输入你的问题，Enter 发送，Shift+Enter 换行"
            autoSize={{ minRows: 2, maxRows: 6 }}
          />
        </div>
      </main>
    </div>
  )
}

export default ChatPage
