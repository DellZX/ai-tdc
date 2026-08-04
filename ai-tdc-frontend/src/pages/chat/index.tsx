import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import {
  Avatar,
  Button,
  Drawer,
  Dropdown,
  Input,
  Select,
  Space,
  Tag,
  Tooltip,
  Typography,
  Empty,
  Alert,
  Popover,
  Checkbox,
} from 'antd'
import type { MenuProps } from 'antd'
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  CustomerServiceOutlined,
  HistoryOutlined,
  LoadingOutlined,
  MessageOutlined,
  PlusOutlined,
  ToolOutlined,
  UserOutlined,
  TeamOutlined,
  RobotOutlined,
  DeleteOutlined,
  BookOutlined,
} from '@ant-design/icons'
import { Bubble, Sender } from '@ant-design/x'
import { streamMessage, fetchHistory, fetchSessions, clearSession } from '../../services/chat'
import type { ToolCallInfo, ToolCallStatus, HistoryMessage } from '../../services/chat'
import { listKbs, type KbItem } from '../../services/rag'
import './chat.css'

const { Text, Title, Paragraph } = Typography
const { TextArea } = Input

interface ChatMessage {
  key: string
  role: 'user' | 'ai'
  content: string
  loading?: boolean
  streaming?: boolean
  toolCalls?: ToolCallInfo[]
  mode?: ChatMode
  skill?: string
  error?: boolean
}

interface Conversation {
  key: string
  label: string
  messages: ChatMessage[]
  createdAt: number
}

const ACTIVE_KEY_STORAGE = 'aitdc_active_conv'

/** 生成 UUID（作为会话 session_id，与后端一致性更好） */
function genSessionId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID()
  }
  return `s-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

/** 将后端 HistoryMessage 转为前端 ChatMessage（用于历史回放） */
function historyToMessage(h: HistoryMessage): ChatMessage {
  return {
    key: `hist-${h.id}`,
    role: h.role === 'assistant' ? 'ai' : 'user',
    content: h.content || '',
    toolCalls: h.toolCalls,
  }
}

const STREAMING_TYPING = { effect: 'typing', step: 5, interval: 30 } as const

const TOOL_STATUS_META: Record<
  ToolCallStatus,
  { icon: ReactNode; color: string; label: string }
> = {
  running: { icon: <LoadingOutlined spin />, color: 'processing', label: '调用中' },
  success: { icon: <CheckCircleOutlined />, color: 'success', label: '已完成' },
  error: { icon: <CloseCircleOutlined />, color: 'error', label: '失败' },
}

const SKILLS = [
  { key: 'plan', label: '规划', desc: '优先规划任务执行方向' },
  { key: 'spec', label: '规范', desc: '根据需求细化规范与任务' },
  { key: 'brainstorming', label: '头脑风暴', desc: '协作式设计与需求分析' },
  { key: 'web-design-guidelines', label: 'UI 规范检查', desc: '按 Vercel 规范检查 UI' },
  { key: 'chart-visualization', label: '图表生成', desc: '自动选择图表并生成可视化' },
]

const MUSIC_STYLES = [
  { label: '流行 Pop', value: 'pop' },
  { label: '摇滚 Rock', value: 'rock' },
  { label: '电子 Electronic', value: 'electronic' },
  { label: '古典 Classical', value: 'classical' },
  { label: '爵士 Jazz', value: 'jazz' },
  { label: '民谣 Folk', value: 'folk' },
]

type ChatMode = 'chat' | 'rag' | 'agent' | 'music'

const MODES: { key: ChatMode; label: string; icon: ReactNode }[] = [
  { key: 'chat', label: '普通对话', icon: <MessageOutlined /> },
  { key: 'rag', label: '知识库', icon: <RobotOutlined /> },
  { key: 'agent', label: '智能体', icon: <TeamOutlined /> },
  { key: 'music', label: 'AI 音乐', icon: <CustomerServiceOutlined /> },
]

const AI_AVATAR = '/logo-small-red.png'

function ToolCallCard({ toolCalls }: { toolCalls: ToolCallInfo[] }) {
  if (!toolCalls || toolCalls.length === 0) return null
  return (
    <Space size={[6, 4]} wrap className="tool-call-space">
      {toolCalls.map((tc, idx) => {
        const meta = TOOL_STATUS_META[tc.status] ?? TOOL_STATUS_META.running
        const displayName = formatToolName(tc.toolName)
        const tipContent = tc.result || tc.args
        const tag = (
          <Tag color={meta.color} bordered={false} className="tool-call-tag">
            <ToolOutlined className="tool-call-icon" />
            <span className="tool-call-name">{displayName}</span>
            <span className="tool-call-dot">·</span>
            {meta.icon}
            <span className="tool-call-label">{meta.label}</span>
          </Tag>
        )
        return tipContent ? (
          <Tooltip
            key={`${tc.toolName}-${idx}`}
            title={<div className="tool-tip-content">{tipContent}</div>}
            placement="topLeft"
          >
            {tag}
          </Tooltip>
        ) : (
          <span key={`${tc.toolName}-${idx}`}>{tag}</span>
        )
      })}
    </Space>
  )
}

function formatToolName(name: string): string {
  if (!name) return ''
  return name
    .replace(/^tdc_/, '')
    .replace(/_/g, ' ')
    .replace(/\b\w/g, (s) => s.toUpperCase())
}

function loadActiveKey(): string | null {
  try {
    return localStorage.getItem(ACTIVE_KEY_STORAGE)
  } catch {
    return null
  }
}

function saveActiveKey(key: string) {
  try {
    localStorage.setItem(ACTIVE_KEY_STORAGE, key)
  } catch {
    // ignore
  }
}

const roles = {
  ai: {
    placement: 'start' as const,
    variant: 'filled' as const,
    shape: 'default' as const,
    avatar: <Avatar src={AI_AVATAR} className="chat-avatar-ai" />,
    classNames: { content: 'chat-bubble-ai-content' },
  },
  user: {
    placement: 'end' as const,
    variant: 'filled' as const,
    shape: 'default' as const,
    avatar: <Avatar icon={<UserOutlined />} className="chat-avatar-user" />,
    classNames: { content: 'chat-bubble-user-content' },
  },
}

function ChatPage() {
  // 会话列表：每条 Conversation 的 key 即为后端 session_id（UUID）
  // 消息内容不再持久化到 localStorage，切换会话时从后端拉取
  const [conversations, setConversations] = useState<Conversation[]>([
    { key: genSessionId(), label: '新对话', messages: [], createdAt: Date.now() },
  ])
  const [activeKey, setActiveKey] = useState<string>(() => {
    const saved = loadActiveKey()
    return saved || ''
  })
  const [inputValue, setInputValue] = useState('')
  const [isStreaming, setIsStreaming] = useState(false)
  const [mode, setMode] = useState<ChatMode>('chat')
  const [activeSkill, setActiveSkill] = useState<string | null>(null)
  const [agentWorkflow, setAgentWorkflow] = useState<'sequential' | 'supervisor'>('sequential')
  const [musicStyle, setMusicStyle] = useState<string>('pop')
  const [musicLyrics, setMusicLyrics] = useState('')
  const [musicMode, setMusicMode] = useState<'auto' | 'custom'>('auto')
  const [historyDrawerOpen, setHistoryDrawerOpen] = useState(false)
  const [kbList, setKbList] = useState<KbItem[]>([])
  const [selectedKbIds, setSelectedKbIds] = useState<number[]>([])
  const [kbPopoverOpen, setKbPopoverOpen] = useState(false)
  // 会话历史加载状态（切换会话时显示骨架）
  const [historyLoading, setHistoryLoading] = useState(false)

  const cancelRef = useRef(false)
  const abortControllerRef = useRef<AbortController | null>(null)
  const msgIdRef = useRef(Date.now())
  // 已加载过历史的会话 key 集合，避免重复拉取
  const loadedSessionsRef = useRef<Set<string>>(new Set())
  const chatBodyRef = useRef<HTMLDivElement>(null)

  const activeConversation = useMemo(
    () => conversations.find((c) => c.key === activeKey),
    [conversations, activeKey],
  )
  const messages = activeConversation?.messages ?? []

  useEffect(() => {
    const el = chatBodyRef.current
    if (el) {
      el.scrollTo({ top: el.scrollHeight, behavior: isStreaming ? 'auto' : 'smooth' })
    }
  }, [messages, isStreaming])

  // 仅持久化 activeKey，不再持久化消息内容
  useEffect(() => {
    if (activeKey) {
      saveActiveKey(activeKey)
    }
  }, [activeKey])

  // 启动时从后端拉取会话列表
  useEffect(() => {
    fetchSessions(50)
      .then((sessions) => {
        if (sessions.length === 0) {
          // 后端没有历史会话，使用本地默认新会话
          return
        }
        const convs: Conversation[] = sessions.map((s) => ({
          key: s.sessionId,
          label: s.content ? (s.content.length > 20 ? `${s.content.slice(0, 20)}…` : s.content) : '新对话',
          messages: [],
          createdAt: s.createdAt ? new Date(s.createdAt).getTime() : Date.now(),
        }))
        setConversations((prev) => {
          // 合并：后端会话列表 + 本地新会话（仅保留 label 为"新对话"且后端不存在的）
          const localNew = prev.filter(
            (c) =>
              c.label === '新对话' &&
              c.messages.length === 0 &&
              !convs.some((cc) => cc.key === c.key),
          )
          return [...convs, ...localNew]
        })
        // 如果没有 activeKey，选最近的会话
        setActiveKey((cur) => {
          if (cur && convs.some((c) => c.key === cur)) return cur
          return convs[0]?.key || ''
        })
      })
      .catch(() => {})
  }, [])

  useEffect(() => {
    listKbs()
      .then((kbs) => {
        setKbList(kbs)
        const seedKb = kbs.find((k) => k.isSeed)
        if (seedKb) {
          setSelectedKbIds([seedKb.id])
        } else if (kbs.length > 0) {
          setSelectedKbIds([kbs[0].id])
        }
      })
      .catch(() => {})
  }, [])

  // 切换会话时从后端拉取历史消息（避免本地存大量消息）
  useEffect(() => {
    if (!activeKey) return
    if (loadedSessionsRef.current.has(activeKey)) return
    // 本地新会话（未发送过任何消息）无需拉取
    const conv = conversations.find((c) => c.key === activeKey)
    if (conv && conv.messages.length === 0 && conv.label === '新对话') {
      // 可能是后端已有会话但本地还没加载，仍尝试拉取一次
    }
    setHistoryLoading(true)
    fetchHistory(activeKey, 50)
      .then((history) => {
        loadedSessionsRef.current.add(activeKey)
        if (history.length === 0) return
        const msgs = history.map(historyToMessage)
        setConversations((prev) =>
          prev.map((c) => (c.key === activeKey ? { ...c, messages: msgs } : c)),
        )
      })
      .catch(() => {})
      .finally(() => setHistoryLoading(false))
  }, [activeKey])

  const genMsgKey = () => `msg-${++msgIdRef.current}-${Math.random().toString(36).slice(2, 8)}`

  const updateMessages = useCallback(
    (convKey: string, updater: (msgs: ChatMessage[]) => ChatMessage[]) => {
      setConversations((prev) =>
        prev.map((c) => (c.key === convKey ? { ...c, messages: updater(c.messages) } : c)),
      )
    },
    [],
  )

  const handleNewConversation = useCallback(() => {
    // 已存在"本地新建且未发送任何消息"的空新会话则切换过去
    // 必须同时满足:label 是"新对话" + 未曾从后端加载过历史(loadedSessionsRef)
    // 否则会把"本地 messages 为空但后端有历史的老会话"误判为新会话
    const emptyConv = conversations.find(
      (c) =>
        c.label === '新对话' &&
        c.messages.length === 0 &&
        !loadedSessionsRef.current.has(c.key),
    )
    if (emptyConv) {
      if (emptyConv.key !== activeKey) {
        setActiveKey(emptyConv.key)
      }
      setMode('chat')
      setHistoryDrawerOpen(false)
      return
    }
    const newKey = genSessionId()
    const newConv: Conversation = {
      key: newKey,
      label: '新对话',
      messages: [],
      createdAt: Date.now(),
    }
    setConversations((prev) => [newConv, ...prev])
    setActiveKey(newKey)
    setMode('chat')
    setHistoryDrawerOpen(false)
  }, [conversations, activeKey])

  const handleSelectConversation = useCallback((key: string) => {
    setActiveKey(key)
    setHistoryDrawerOpen(false)
  }, [])

  const handleDeleteConversation = useCallback(
    (key: string, e: React.MouseEvent) => {
      e.stopPropagation()
      // 调用后端清空会话历史（DB + Redis）
      clearSession(key).catch(() => {})
      loadedSessionsRef.current.delete(key)
      setConversations((prev) => {
        const filtered = prev.filter((c) => c.key !== key)
        if (filtered.length === 0) {
          const newKey = genSessionId()
          return [
            { key: newKey, label: '新对话', messages: [], createdAt: Date.now() },
          ]
        }
        if (key === activeKey) {
          setActiveKey(filtered[0].key)
        }
        return filtered
      })
    },
    [activeKey],
  )

  const handleInputChange = (value: string) => {
    setInputValue(value)
    const match = value.match(/^\/(\S*)/)
    if (match) {
      const key = match[1]
      const skill = SKILLS.find((s) => s.key === key)
      if (skill && value.startsWith(`/${skill.key} `)) {
        setActiveSkill(skill.key)
      } else if (!skill && key === '') {
        setActiveSkill(null)
      }
    } else {
      setActiveSkill(null)
    }
  }

  const handleSelectSkill = (skillKey: string) => {
    setInputValue(`/${skillKey} `)
    setActiveSkill(skillKey)
  }

  const handleSend = async (messageText: string) => {
    let trimmed = messageText.trim()
    if (!trimmed || isStreaming) return

    let skill: string | undefined
    const skillMatch = trimmed.match(/^\/(\S+)\s+(.*)$/)
    if (skillMatch) {
      skill = skillMatch[1]
      trimmed = skillMatch[2].trim()
      if (!trimmed) return
    }

    // 确保 activeKey 有值（首次发送时若为空则生成新 session_id）
    let targetKey = activeKey
    if (!targetKey) {
      targetKey = genSessionId()
      setActiveKey(targetKey)
      setConversations((prev) => {
        if (prev.some((c) => c.key === targetKey)) return prev
        return [{ key: targetKey, label: '新对话', messages: [], createdAt: Date.now() }, ...prev]
      })
    }

    const userKey = genMsgKey()
    const aiKey = genMsgKey()
    const isFirstMessage = messages.length === 0
    const displayContent = mode === 'music' ? `生成音乐: ${trimmed}` : trimmed

    setInputValue('')
    setActiveSkill(null)
    setIsStreaming(true)
    cancelRef.current = false

    const controller = new AbortController()
    abortControllerRef.current = controller

    updateMessages(targetKey, (prev) => [
      ...prev,
      { key: userKey, role: 'user', content: displayContent, mode, skill },
      {
        key: aiKey,
        role: 'ai',
        content: '',
        loading: true,
        streaming: true,
        toolCalls: [],
        mode,
        skill,
      },
    ])

    if (isFirstMessage) {
      const label = trimmed.length > 20 ? `${trimmed.slice(0, 20)}…` : trimmed
      setConversations((prev) =>
        prev.map((c) => (c.key === targetKey ? { ...c, label } : c)),
      )
    }

    try {
      for await (const event of streamMessage(trimmed, targetKey, controller.signal, selectedKbIds)) {
        if (cancelRef.current) break
        updateMessages(targetKey, (prev) =>
          prev.map((m) => {
            if (m.key !== aiKey) return m
            if (event.type === 'text') {
              return { ...m, content: m.content + event.content, loading: false }
            }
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
      updateMessages(targetKey, (prev) =>
        prev.map((m) => {
          if (m.key !== aiKey) return m
          const hasToolCalls = (m.toolCalls?.length ?? 0) > 0
          const hasErrorTool = (m.toolCalls ?? []).some((t) => t.status === 'error')
          let finalContent = m.content
          if (!finalContent && hasToolCalls && !hasErrorTool) {
            finalContent = '（工具调用完成，无额外文本回复）'
          }
          return {
            ...m,
            loading: false,
            streaming: false,
            content: finalContent,
            error: hasErrorTool ? true : m.error,
          }
        }),
      )
    } catch (err) {
      if ((err as DOMException)?.name === 'AbortError') {
        updateMessages(targetKey, (prev) =>
          prev.map((m) =>
            m.key === aiKey
              ? {
                  ...m,
                  content: m.content || '（已中断）',
                  loading: false,
                  streaming: false,
                }
              : m,
          ),
        )
      } else {
        updateMessages(targetKey, (prev) =>
          prev.map((m) =>
            m.key === aiKey
              ? {
                  ...m,
                  content: m.content || '抱歉，发生错误，请重试。',
                  loading: false,
                  streaming: false,
                  error: true,
                }
              : m,
          ),
        )
      }
    } finally {
      cancelRef.current = false
      abortControllerRef.current = null
      setIsStreaming(false)
    }
  }

  const handleCancel = () => {
    cancelRef.current = true
    if (abortControllerRef.current) {
      abortControllerRef.current.abort()
      abortControllerRef.current = null
    }
  }

  const skillMenuItems: MenuProps['items'] = SKILLS.map((s) => ({
    key: s.key,
    label: (
      <div className="skill-menu-item">
        <div className="skill-menu-title">/{s.key}</div>
        <div className="skill-menu-desc">{s.desc}</div>
      </div>
    ),
    onClick: () => handleSelectSkill(s.key),
  }))

  const sortedConversations = useMemo(
    () => [...conversations].sort((a, b) => b.createdAt - a.createdAt),
    [conversations],
  )

  const bubbleItems = messages.map((m) => {
    const hasErrorTool = (m.toolCalls ?? []).some((t) => t.status === 'error')
    const errorTool = (m.toolCalls ?? []).find((t) => t.status === 'error')
    let displayContent = m.content
    if (m.role === 'ai' && !displayContent && hasErrorTool) {
      displayContent = `工具调用失败：${errorTool?.result || '未知错误'}`
    }

    return {
      key: m.key,
      role: m.role,
      content: displayContent,
      loading: m.role === 'ai' ? m.loading : undefined,
      streaming: m.role === 'ai' ? m.streaming : undefined,
      typing: m.role === 'ai' && m.streaming ? STREAMING_TYPING : undefined,
      header:
        m.role === 'ai' && m.toolCalls && m.toolCalls.length > 0 ? (
          <ToolCallCard toolCalls={m.toolCalls} />
        ) : undefined,
      footer:
        m.role === 'ai' && m.error ? (
          <Alert
            type="error"
            showIcon
            message={hasErrorTool ? '工具调用失败' : '请求失败'}
            description={errorTool?.result}
            className="chat-error-alert"
          />
        ) : undefined,
    }
  })

  const getWelcomeTitle = () => {
    switch (mode) {
      case 'rag':
        return '基于知识库提问'
      case 'agent':
        return '多智能体协作'
      case 'music':
        return 'AI 音乐生成'
      default:
        return '有什么可以帮你?'
    }
  }

  const getWelcomeDesc = () => {
    switch (mode) {
      case 'rag':
        return '在「知识库」菜单上传文档后，在此提问获取基于文档的回答'
      case 'agent':
        return '多个 AI 智能体按顺序或监督者模式协作完成复杂任务'
      case 'music':
        return '输入音乐描述，选择风格，即可生成 AI 音乐'
      default:
        return '基于 Spring AI 与 TDC 业务能力的智能助手，可查询音乐榜单、抖音传播、版权信息等'
    }
  }

  return (
    <div className="chat-page">
      <Drawer
        title="对话历史"
        placement="right"
        open={historyDrawerOpen}
        onClose={() => setHistoryDrawerOpen(false)}
        width={300}
        className="chat-history-drawer"
        rootClassName="chat-history-drawer-root"
      >
        <Button
          type="primary"
          icon={<PlusOutlined />}
          className="chat-new-btn press"
          onClick={handleNewConversation}
          block
        >
          新对话
        </Button>
        <div className="chat-history-label">历史对话</div>
        <div className="chat-history-list">
          {sortedConversations.length === 0 ? (
            <Empty
              description="暂无对话"
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              className="chat-history-empty"
            />
          ) : (
            sortedConversations.map((conv) => (
              <div
                key={conv.key}
                className={`chat-history-item ${conv.key === activeKey ? 'active' : ''} press`}
                onClick={() => handleSelectConversation(conv.key)}
              >
                <span className="chat-history-title" title={conv.label}>
                  {conv.label}
                </span>
                <Button
                  type="text"
                  size="small"
                  icon={<DeleteOutlined />}
                  className="chat-history-delete"
                  onClick={(e) => handleDeleteConversation(conv.key, e)}
                />
              </div>
            ))
          )}
        </div>
      </Drawer>

      <main className="chat-main">
        <div className="chat-body" ref={chatBodyRef}>
          {historyLoading ? (
            <div className="chat-welcome anim-fade-in-scale" style={{ textAlign: 'center' }}>
              <LoadingOutlined style={{ fontSize: 32, color: '#888' }} />
              <Paragraph style={{ marginTop: 16, color: '#888' }}>正在加载对话历史...</Paragraph>
            </div>
          ) : messages.length === 0 ? (
            <div className="chat-welcome anim-fade-in-scale">
              <img src={AI_AVATAR} alt="AI-TDC" className="chat-welcome-avatar" />
              <Title level={3} className="chat-welcome-title">
                {getWelcomeTitle()}
              </Title>
              <Paragraph className="chat-welcome-desc">{getWelcomeDesc()}</Paragraph>
            </div>
          ) : (
            <div className="chat-messages">
              <Bubble.List
                items={bubbleItems}
                role={roles}
                className="chat-bubble-list"
              />
            </div>
          )}
        </div>

        <div className="chat-footer">
          <div className="chat-input-stack anim-fade-in">
            <div className="chat-mode-bar">
              {MODES.map((m) => (
                <button
                  key={m.key}
                  type="button"
                  className={`chat-mode-btn ${mode === m.key ? 'active' : ''} press`}
                  onClick={() => setMode(m.key)}
                >
                  {m.icon}
                  <span>{m.label}</span>
                </button>
              ))}
              {activeSkill && (
                <Tag
                  className="chat-active-skill"
                  closable
                  onClose={() => setActiveSkill(null)}
                >
                  /{activeSkill}
                </Tag>
              )}
              <Popover
                title="选择知识库"
                trigger="click"
                open={kbPopoverOpen}
                onOpenChange={setKbPopoverOpen}
                content={
                  <div style={{ maxWidth: 280, maxHeight: 300, overflowY: 'auto' }}>
                    <Checkbox.Group
                      value={selectedKbIds}
                      onChange={(vals) => setSelectedKbIds(vals as number[])}
                      style={{ display: 'flex', flexDirection: 'column', gap: 8 }}
                    >
                      {kbList.map((kb) => (
                        <Checkbox key={kb.id} value={kb.id}>
                          <Space size={4}>
                            <span>{kb.icon}</span>
                            <span>{kb.name}</span>
                            {kb.isSeed && <Tag color="blue" style={{ margin: 0 }}>企业</Tag>}
                          </Space>
                        </Checkbox>
                      ))}
                    </Checkbox.Group>
                    {kbList.length === 0 && <Text type="secondary">暂无知识库</Text>}
                  </div>
                }
              >
                <button
                  type="button"
                  className={`chat-mode-btn ${selectedKbIds.length > 0 ? 'active' : ''} press`}
                >
                  <BookOutlined />
                  <span>知识库{selectedKbIds.length > 0 ? `(${selectedKbIds.length})` : ''}</span>
                </button>
              </Popover>
            </div>

            {mode === 'agent' && (
              <div className="chat-option-bar anim-fade-in">
                <span className="chat-option-label">工作流:</span>
                <Select
                  value={agentWorkflow}
                  onChange={setAgentWorkflow}
                  options={[
                    { label: '顺序工作流', value: 'sequential' },
                    { label: '监督者工作流', value: 'supervisor' },
                  ]}
                  size="small"
                  className="chat-option-select"
                />
              </div>
            )}

            {mode === 'music' && (
              <div className="chat-option-bar anim-fade-in">
                <span className="chat-option-label">风格:</span>
                <Select
                  value={musicStyle}
                  onChange={setMusicStyle}
                  options={MUSIC_STYLES}
                  size="small"
                  className="chat-option-select"
                />
                <Select
                  value={musicMode}
                  onChange={setMusicMode}
                  options={[
                    { label: 'AI 生成歌词', value: 'auto' },
                    { label: '自定义歌词', value: 'custom' },
                  ]}
                  size="small"
                  className="chat-option-select"
                />
              </div>
            )}

            {mode === 'music' && musicMode === 'custom' && (
              <TextArea
                value={musicLyrics}
                onChange={(e) => setMusicLyrics(e.target.value)}
                placeholder="输入歌词内容(可选)"
                rows={2}
                className="chat-music-lyrics anim-fade-in"
              />
            )}

            <div className="chat-input-card">
              <Dropdown
                menu={{ items: skillMenuItems }}
                open={inputValue.startsWith('/') && !activeSkill}
                placement="topLeft"
                arrow={false}
                getPopupContainer={(node) => node.parentElement || document.body}
              >
                <Sender
                  value={inputValue}
                  onChange={handleInputChange}
                  loading={isStreaming}
                  onSubmit={handleSend}
                  onCancel={handleCancel}
                  placeholder={
                    mode === 'rag'
                      ? '基于知识库提问...'
                      : mode === 'agent'
                        ? '输入分析需求，多智能体将协作处理...'
                        : mode === 'music'
                          ? '描述你想要的音乐，如：一首轻快的夏日流行歌曲'
                          : '输入问题，输入 / 选择 skill，Enter 发送'
                  }
                  autoSize={{ minRows: 1, maxRows: 6 }}
                  className="chat-sender"
                />
              </Dropdown>
            </div>
            <div className="chat-input-hint">
              {mode === 'rag'
                ? '知识库模式基于已上传文档回答'
                : mode === 'agent'
                  ? '智能体会自动调用 TDC 数据工具完成分析'
                  : mode === 'music'
                    ? '基于 MiniMax 音乐大模型生成'
                    : 'AI 生成内容可能不准确，请验证重要信息。'}
            </div>
          </div>
        </div>
      </main>

      <div className="chat-fab-group">
        <Tooltip title="新对话" placement="left">
          <button
            type="button"
            className="chat-fab chat-fab-new press"
            onClick={handleNewConversation}
            aria-label="新对话"
          >
            <PlusOutlined />
          </button>
        </Tooltip>
        <Tooltip title="历史对话" placement="left">
          <button
            type="button"
            className={`chat-fab chat-fab-history press ${historyDrawerOpen ? 'active' : ''}`}
            onClick={() => setHistoryDrawerOpen(true)}
            aria-label="历史对话"
          >
            <HistoryOutlined />
          </button>
        </Tooltip>
      </div>
    </div>
  )
}

export default ChatPage
