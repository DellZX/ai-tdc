import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import {
  Avatar,
  Button,
  Drawer,
  Space,
  Tag,
  Typography,
  Empty,
  Alert,
  Checkbox,
  Progress,
  Pagination,
} from 'antd'
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  DatabaseOutlined,
  DownOutlined,
  HistoryOutlined,
  LoadingOutlined,
  MessageOutlined,
  NodeIndexOutlined,
  PlusOutlined,
  ToolOutlined,
  UpOutlined,
  UserOutlined,
  RobotOutlined,
  BulbOutlined,
  DeleteOutlined,
  BookOutlined,
  ReloadOutlined,
} from '@ant-design/icons'
import { Bubble, Sender } from '@ant-design/x'
import {
  streamMessage,
  fetchHistory,
  fetchSessions,
  clearSession,
  fetchContextUsage,
  compactContext,
  fetchChatModels,
} from '../../services/chat'
import { listInstalledSkills } from '../../services/skill'
import type { SkillItem } from '../../services/skill.data'
import type {
  HistoryMessage,
  ToolCallInfo,
  ToolCallStatus,
  ContextUsage,
} from '../../services/chat.data'
import { listKbs } from '../../services/rag'
import type { KbItem } from '../../services/rag.data'
import { getMyTools } from '../../services/mcp'
import { getAuthHeaders } from '../../services/request'
import {
  AI_AVATAR,
  CHAT_MODELS,
  SKILLS,
  WELCOME_SUGGESTIONS,
} from './data'
import type { ChatMessage, ChatMode, Conversation } from './data'
import ChatDebugPanel from './ChatDebugPanel'
import { formatToolName } from './trace-utils'
import ChatMarkdown from '../../components/ChatMarkdown'
import './chat.css'

const { Title, Paragraph } = Typography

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

const TOOL_STATUS_META: Record<
  ToolCallStatus,
  { icon: ReactNode; color: string; label: string }
> = {
  running: { icon: <LoadingOutlined spin />, color: 'processing', label: '调用中' },
  success: { icon: <CheckCircleOutlined />, color: 'success', label: '已完成' },
  error: { icon: <CloseCircleOutlined />, color: 'error', label: '失败' },
}

/**
 * 工具调用链展示：整体一个可展开/收起的块（类似"思考过程"样式），
 * 收起时只显示一行摘要（工具数 + 总体状态），展开后显示每个工具的
 * 调用明细，点击单个工具可再展开参数/结果详情。
 */
function ToolCallChain({ toolCalls }: { toolCalls: ToolCallInfo[] }) {
  // 默认展开工具列表，避免折叠成一行摘要导致用户"看不到调用了哪些工具"
  const [expanded, setExpanded] = useState(true)
  const [activeToolIdx, setActiveToolIdx] = useState<number | null>(null)
  if (!toolCalls || toolCalls.length === 0) return null

  const runningCount = toolCalls.filter((t) => t.status === 'running').length
  const errorCount = toolCalls.filter((t) => t.status === 'error').length
  // 摘要文案：调用中显示进度，全部结束显示结果统计
  const summary = runningCount > 0
    ? `正在调用工具…（${runningCount} 个进行中，共 ${toolCalls.length} 个）`
    : errorCount > 0
      ? `工具调用完成（${toolCalls.length} 个，${errorCount} 个失败）`
      : `已调用 ${toolCalls.length} 个工具`

  return (
    <div className="tool-chain">
      <button
        type="button"
        className="tool-chain-header"
        onClick={() => setExpanded((v) => !v)}
      >
        {runningCount > 0 ? (
          <LoadingOutlined spin className="tool-chain-state-icon running" />
        ) : errorCount > 0 ? (
          <CloseCircleOutlined className="tool-chain-state-icon error" />
        ) : (
          <CheckCircleOutlined className="tool-chain-state-icon success" />
        )}
        <ToolOutlined className="tool-chain-tool-icon" />
        <span className="tool-chain-summary">{summary}</span>
        <span className={`tool-chain-arrow ${expanded ? 'open' : ''}`}>
          {expanded ? <UpOutlined /> : <DownOutlined />}
        </span>
      </button>
      {expanded && (
        <div className="tool-chain-body">
          {toolCalls.map((tc, idx) => {
            const meta = TOOL_STATUS_META[tc.status] ?? TOOL_STATUS_META.running
            const detail = activeToolIdx === idx
            return (
              <div key={`${tc.toolName}-${idx}`} className="tool-chain-item">
                <button
                  type="button"
                  className="tool-chain-item-head"
                  onClick={() => setActiveToolIdx(detail ? null : idx)}
                >
                  <span className={`tool-chain-item-status ${tc.status}`}>
                    {meta.icon}
                  </span>
                  <span className="tool-chain-item-name">{formatToolName(tc.toolName)}</span>
                  <span className="tool-chain-item-label">{meta.label}</span>
                  {(tc.result || tc.args) && (
                    <span className={`tool-chain-item-arrow ${detail ? 'open' : ''}`}>
                      {detail ? <UpOutlined /> : <DownOutlined />}
                    </span>
                  )}
                </button>
                {detail && (
                  <div className="tool-chain-item-detail">
                    {tc.args && (
                      <div className="tool-chain-detail-section">
                        <div className="tool-chain-detail-title">参数</div>
                        <pre className="tool-chain-detail-pre">{tc.args}</pre>
                      </div>
                    )}
                    {tc.result && (
                      <div className="tool-chain-detail-section">
                        <div className="tool-chain-detail-title">结果</div>
                        <pre className="tool-chain-detail-pre">{tc.result}</pre>
                      </div>
                    )}
                  </div>
                )}
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}

/** 文档生成工具名（与后端 DocumentTools 的 @Tool 方法名一致） */
const DOCUMENT_TOOL_NAMES = new Set([
  'generateWordDocument',
  'generateExcelDocument',
  'generatePdfDocument',
])

/** 文件类型展示配置：角标文案与品牌色 */
const FILE_TYPE_META: Record<string, { label: string; color: string }> = {
  docx: { label: 'Word', color: '#2b579a' },
  xlsx: { label: 'Excel', color: '#217346' },
  pdf: { label: 'PDF', color: '#d93025' },
}

/** 从工具调用记录解析出的文档附件信息 */
interface DocumentAttachmentInfo {
  attachmentId: number
  fileName: string
  fileType: string
  downloadUrl: string
}

/**
 * 从工具调用列表提取生成文档的附件信息（流式与历史回放共用同一渲染依据）。
 * 工具结果 JSON 由后端 DocumentTools 产出（attachment_id/file_name/file_type/download_url）。
 */
function extractDocumentAttachments(toolCalls?: ToolCallInfo[]): DocumentAttachmentInfo[] {
  if (!toolCalls) return []
  return toolCalls
    .filter((tc) => DOCUMENT_TOOL_NAMES.has(tc.toolName) && tc.status === 'success' && tc.result)
    .map((tc) => {
      try {
        const parsed = JSON.parse(tc.result as string)
        if (parsed.attachment_id && parsed.download_url) {
          return {
            attachmentId: parsed.attachment_id,
            fileName: parsed.file_name || 'AI文档',
            fileType: parsed.file_type || '',
            downloadUrl: parsed.download_url,
          }
        }
      } catch {
        // 结果不是合法 JSON（如被异常截断）时跳过，不阻断渲染
      }
      return null
    })
    .filter((a): a is DocumentAttachmentInfo => a !== null)
}

/**
 * 文档附件卡片：AI 生成的 Word/Excel/PDF 以卡片形式展示，点击下载。
 * 下载走 fetch 携带 Bearer 头（<a> 标签无法带 Authorization），blob 落地保存。
 */
function DocumentAttachmentCards({ attachments }: { attachments: DocumentAttachmentInfo[] }) {
  const [downloadingId, setDownloadingId] = useState<number | null>(null)
  if (attachments.length === 0) return null

  const handleDownload = async (att: DocumentAttachmentInfo) => {
    setDownloadingId(att.attachmentId)
    try {
      const resp = await fetch(`/api${att.downloadUrl}`, { headers: getAuthHeaders() })
      if (!resp.ok) throw new Error(`下载失败（${resp.status}），请重新生成后再试`)
      const blob = await resp.blob()
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = att.fileName
      document.body.appendChild(link)
      link.click()
      document.body.removeChild(link)
      URL.revokeObjectURL(url)
    } catch (e) {
      window.alert(e instanceof Error ? e.message : '下载失败，请稍后重试')
    } finally {
      setDownloadingId(null)
    }
  }

  return (
    <div className="doc-attachment-cards">
      {attachments.map((att) => {
        const meta = FILE_TYPE_META[att.fileType] ?? { label: '文件', color: '#595959' }
        return (
          <div key={att.attachmentId} className="doc-attachment-card">
            <div className="doc-attachment-icon" style={{ backgroundColor: meta.color }}>
              {meta.label}
            </div>
            <div className="doc-attachment-info">
              <div className="doc-attachment-name" title={att.fileName}>
                {att.fileName}
              </div>
              <div className="doc-attachment-type">{meta.label} 文档 · AI 生成</div>
            </div>
            <Button
              type="primary"
              size="small"
              loading={downloadingId === att.attachmentId}
              onClick={() => handleDownload(att)}
            >
              下载
            </Button>
          </div>
        )
      })}
    </div>
  )
}

/**
 * 轻量下拉选择：纯 CSS 绝对定位实现。
 * 不用 antd Dropdown/Select —— 其弹层依赖 rc-trigger 全局坐标计算，
 * 在浏览器缩放非 100% 时水平定位会错乱到视口外（弹窗"看不见"、位置跳变）。
 */
function ChatDropdown(props: {
  triggerLabel: ReactNode
  triggerClassName: string
  options: { key: string; label: ReactNode; icon?: ReactNode }[]
  value: string
  onChange: (key: string) => void
}) {
  const { triggerLabel, triggerClassName, options, value, onChange } = props
  const [open, setOpen] = useState(false)
  const rootRef = useRef<HTMLDivElement>(null)

  // 点击组件外部时关闭菜单
  useEffect(() => {
    if (!open) return
    const onDocMouseDown = (e: MouseEvent) => {
      if (rootRef.current && !rootRef.current.contains(e.target as Node)) {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', onDocMouseDown)
    return () => document.removeEventListener('mousedown', onDocMouseDown)
  }, [open])

  return (
    <div className="chat-dd" ref={rootRef}>
      <button type="button" className={triggerClassName} onClick={() => setOpen((v) => !v)}>
        {triggerLabel}
      </button>
      {open && (
        <div className="chat-dd-menu">
          {options.map((opt) => (
            <div
              key={opt.key}
              className={`chat-dd-item ${value === opt.key ? 'active' : ''}`}
              onClick={() => {
                onChange(opt.key)
                setOpen(false)
              }}
            >
              {opt.icon}
              <span>{opt.label}</span>
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

/**
 * 知识库下拉面板：相对父容器纯 CSS 定位，绕开 antd Popover 弹层在
 * 浏览器非 100% 缩放下定位飞到屏幕外（left 出现上万负像素）的问题，
 * 同时避免点击按钮引发布局抖动。
 */
function KbDropdown(props: {
  open: boolean
  onOpenChange: (v: boolean) => void
  kbList: KbItem[]
  selectedKbIds: number[]
  onKbChange: (vals: number[]) => void
}) {
  const { open, onOpenChange, kbList, selectedKbIds, onKbChange } = props
  const rootRef = useRef<HTMLDivElement>(null)

  // 点击组件外部时关闭面板
  useEffect(() => {
    if (!open) return
    const onDocMouseDown = (e: MouseEvent) => {
      if (rootRef.current && !rootRef.current.contains(e.target as Node)) {
        onOpenChange(false)
      }
    }
    document.addEventListener('mousedown', onDocMouseDown)
    return () => document.removeEventListener('mousedown', onDocMouseDown)
  }, [open, onOpenChange])

  return (
    <div className="chat-dd chat-kb-dd" ref={rootRef}>
      <button
        type="button"
        title="选择参与回答的知识库，勾选后 AI 将基于文档内容回答"
        className={`chat-mode-btn ${selectedKbIds.length > 0 ? 'active' : ''}`}
        onClick={() => onOpenChange(!open)}
      >
        <BookOutlined />
        <span>
          引用知识库{selectedKbIds.length > 0 ? `(${selectedKbIds.length})` : ''}
        </span>
      </button>
      {open && (
        <div className="chat-dd-menu chat-kb-menu">
          <div className="chat-kb-tip">勾选后，AI 回答将检索这些知识库中的文档并附来源引用</div>
          <Checkbox.Group
            value={selectedKbIds}
            onChange={(vals) => onKbChange(vals as number[])}
          >
            {kbList.map((kb) => (
              <div key={kb.id} className="chat-kb-item">
                <Checkbox value={kb.id}>
                  <Space size={4}>
                    <span>{kb.icon}</span>
                    <span>{kb.name}</span>
                    {kb.isSeed && <Tag color="blue" style={{ margin: 0 }}>企业</Tag>}
                  </Space>
                </Checkbox>
              </div>
            ))}
          </Checkbox.Group>
          {kbList.length === 0 && (
            <div className="chat-kb-empty">暂无知识库</div>
          )}
        </div>
      )}
    </div>
  )
}

const roles = {
  ai: {
    placement: 'start' as const,
    variant: 'filled' as const,
    shape: 'round' as const,
    avatar: <Avatar src={AI_AVATAR} className="chat-avatar-ai" />,
    classNames: { content: 'chat-bubble-ai-content' },
  },
  user: {
    placement: 'end' as const,
    variant: 'filled' as const,
    shape: 'round' as const,
    avatar: <Avatar icon={<UserOutlined />} className="chat-avatar-user" />,
    classNames: { content: 'chat-bubble-user-content' },
  },
}

function ChatPage() {
  // 会话列表：每条 Conversation 的 key 即为后端 session_id（UUID）
  // 消息内容不持久化到 localStorage，切换会话时从后端拉取
  // 首次进入始终选中本地"新对话"欢迎页，不自动跳回历史会话
  const [conversations, setConversations] = useState<Conversation[]>(() => [
    { key: genSessionId(), label: '新对话', messages: [], createdAt: Date.now() },
  ])
  // activeKey 初始指向本地新会话（无历史、无消息 → 显示欢迎页）
  const [activeKey, setActiveKey] = useState<string>(conversations[0].key)
  const [inputValue, setInputValue] = useState('')
  const [isStreaming, setIsStreaming] = useState(false)
  const [mode, setMode] = useState<ChatMode>('chat')
  // 深度思考是对话框上的独立开关（不受模型选择影响）：请求携带 thinking=true，
  // 后端通过 DeepSeek 请求的 thinking 参数（enabled/disabled）控制，不再切换到
  // 独立的 deepseek-reasoner 模型（该模型已随旧 deepseek-chat 于 2026-07-24 停用）
  const [deepThinking, setDeepThinking] = useState(false)
  // 用户选择的模型（默认 DeepSeek-v4.1-flash：费用低、效果稳定，适合日常测试）
  const [model, setModel] = useState<string>('deepseek-v4.1-flash')
  // 模型下拉选项：初始用静态兜底，挂载后从后端动态拉取（百炼按厂商筛选最新模型）
  const [modelOptions, setModelOptions] = useState(CHAT_MODELS)
  const [activeSkill, setActiveSkill] = useState<string | null>(null)
  // 已安装技能（用于输入 @ 时动态唤起技能社区里安装的技能）
  const [installedSkills, setInstalledSkills] = useState<SkillItem[]>([])
  const [historyDrawerOpen, setHistoryDrawerOpen] = useState(false)
  // 历史会话分页状态：Drawer 内按页展示，按需查询，不再一次性全量拉取
  const HISTORY_PAGE_SIZE = 20
  const [historyPage, setHistoryPage] = useState<Conversation[]>([])
  const [historyTotal, setHistoryTotal] = useState(0)
  const [historyPageNum, setHistoryPageNum] = useState(1)
  // loading 值未在渲染中使用，仅保留 setter 驱动请求互斥
  const [, setHistoryPageLoading] = useState(false)
  const [traceDrawerOpen, setTraceDrawerOpen] = useState(false)
  // 上下文管理 Drawer：用量展示 + 手动压缩
  const [contextDrawerOpen, setContextDrawerOpen] = useState(false)
  const [contextUsage, setContextUsage] = useState<ContextUsage | null>(null)
  const [contextLoading, setContextLoading] = useState(false)
  const [compacting, setCompacting] = useState(false)
  // 会话过长软提醒（收到的轮数）；null 表示未触发
  const [conversationTooLongTurn, setConversationTooLongTurn] = useState<number | null>(null)
  const [kbList, setKbList] = useState<KbItem[]>([])
  const [selectedKbIds, setSelectedKbIds] = useState<number[]>([])
  const [kbPopoverOpen, setKbPopoverOpen] = useState(false)
  // 建议词（能力引导）：从用户可用工具的能力示例生成，用于新建对话欢迎页，支持换一批
  const [suggestions, setSuggestions] = useState<string[]>(WELCOME_SUGGESTIONS)
  // 建议词完整池（含静态兜底 + 后端能力示例），换一批时从池内轮转取 3 条
  const suggestionPoolRef = useRef<string[]>([...WELCOME_SUGGESTIONS])
  const suggestionOffsetRef = useRef(0)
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

  // 拉取历史会话指定页（Drawer 打开/翻页时按需查询）
  const loadHistoryPage = useCallback((pageNum: number) => {
    setHistoryPageLoading(true)
    fetchSessions(pageNum, HISTORY_PAGE_SIZE)
      .then((page) => {
        setHistoryPage(
          page.list.map((s) => ({
            key: s.sessionId,
            // 标题保留完整内容，超出宽度由 CSS 省略号截断（hover 有 title 提示）
            label: s.content || '新对话',
            messages: [],
            createdAt: s.createdAt ? new Date(s.createdAt).getTime() : Date.now(),
          })),
        )
        setHistoryTotal(page.total)
        setHistoryPageNum(pageNum)
      })
      .catch(() => {})
      .finally(() => setHistoryPageLoading(false))
  }, [])

  // 打开历史 Drawer 时拉取第一页
  useEffect(() => {
    if (historyDrawerOpen && historyPage.length === 0 && historyTotal === 0) {
      loadHistoryPage(1)
    }
  }, [historyDrawerOpen, historyPage.length, historyTotal, loadHistoryPage])

  useEffect(() => {
    // 只加载知识库列表，不预勾选：由用户主动选择是否引用知识库
    listKbs()
      .then((kbs) => setKbList(kbs))
      .catch(() => {})
  }, [])

  // 动态拉取可选模型列表（后端从百炼按厂商筛选）；失败或为空时保留静态兜底 CHAT_MODELS
  useEffect(() => {
    fetchChatModels()
      .then((models) => {
        if (!models.length) return
        setModelOptions(
          models.map((m) => ({ label: m.label, value: m.modelId })),
        )
      })
      .catch(() => {})
  }, [])

  // 能力引导建议词：首屏固定展示静态校准过的 WELCOME_SUGGESTIONS（每条都对应当前账号
  // 真实可调用的工具），并把后端业务化示例并入建议池供"换一批"轮转。
  useEffect(() => {
    getMyTools()
      .then((tools) => {
        // 后端对部分接口未配置业务示例时返回"帮我查询相关数据"这类泛化词，
        // 直接过滤，避免把无意义引导塞进建议池
        const generic = new Set([
          '帮我查询相关数据',
          '帮我查询数据',
          '帮我查询',
          '帮我查一下相关数据',
          '帮我查一下',
        ])
        const examples = tools
          .map((t) => (t.usageExample || '').trim())
          .filter(
            (e) =>
              e.length > 0 &&
              !e.startsWith('你可以对 AI 说：') &&
              !generic.has(e) &&
              !WELCOME_SUGGESTIONS.includes(e),
          )
        // 昵称池以静态校准词开头，首屏展示全部静态词，动态词排在后面
        suggestionPoolRef.current = [...WELCOME_SUGGESTIONS, ...examples]
        setSuggestions(suggestionPoolRef.current.slice(0, WELCOME_SUGGESTIONS.length))
      })
      .catch(() => {})
  }, [])

  // 换一批建议词：从建议池按偏移量轮转取与首屏一致的数量，避免每次结果重复
  const handleSwapSuggestions = useCallback(() => {
    const pool = suggestionPoolRef.current
    if (pool.length === 0) return
    suggestionOffsetRef.current = (suggestionOffsetRef.current + 1) % pool.length
    const next = pool
      .concat(pool)
      .slice(suggestionOffsetRef.current, suggestionOffsetRef.current + WELCOME_SUGGESTIONS.length)
    setSuggestions(next)
  }, [])

  // 加载已安装技能：聊天输入 @ 时动态展示，选择后按技能执行
  useEffect(() => {
    listInstalledSkills()
      .then((skills) => setInstalledSkills(skills))
      .catch(() => setInstalledSkills([]))
  }, [])

  /** 勾选知识库后随请求下发 kbIds，后端自动走 RAG 检索预设 */
  const handleKbChange = (vals: number[]) => {
    setSelectedKbIds(vals)
  }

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

  /** 打开上下文管理 Drawer 时拉取当前会话用量 */
  const handleOpenContextDrawer = useCallback(() => {
    setContextDrawerOpen(true)
    setContextLoading(true)
    const sid = activeKey
    if (!sid) {
      setContextLoading(false)
      setContextUsage(null)
      return
    }
    fetchContextUsage(sid, model || undefined)
      .then(setContextUsage)
      .catch(() => setContextUsage(null))
      .finally(() => setContextLoading(false))
  }, [activeKey, model])

  /** 手动压缩上下文：成功后刷新用量 */
  const handleCompactContext = useCallback(() => {
    const sid = activeKey
    if (!sid) return
    setCompacting(true)
    compactContext(sid, model || undefined)
      .then(() => fetchContextUsage(sid, model || undefined))
      .then(setContextUsage)
      .catch(() => {})
      .finally(() => setCompacting(false))
  }, [activeKey, model])

  const handleSelectConversation = useCallback((conv: Conversation) => {
    // 分页后历史会话不再全量预载：选中时若不在内存会话列表中则补入
    setConversations((prev) =>
      prev.some((c) => c.key === conv.key) ? prev : [...prev, { ...conv }],
    )
    setActiveKey(conv.key)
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
      // 刷新历史当前页；当前页只剩这一条且不是第一页时回退一页
      const remainInPage = historyPage.filter((c) => c.key !== key).length
      const targetPage = remainInPage === 0 && historyPageNum > 1 ? historyPageNum - 1 : historyPageNum
      loadHistoryPage(targetPage)
    },
    [activeKey, historyPage, historyPageNum, loadHistoryPage],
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

  // 已安装技能中当前正在输入的 @ 前缀（用于动态过滤菜单）
  const atPrefix = (() => {
    if (!inputValue) return ''
    const m = inputValue.match(/(?:^|\s)@([A-Za-z0-9_-]*)$/)
    return m ? m[1].toLowerCase() : ''
  })()

  // 选择 @ 技能：把正在输入的 @xx 替换为 @name，并记为当前要调用的技能
  const handleSelectMention = (name: string) => {
    setInputValue((prev) => {
      const m = prev.match(/(?:^|\s)@[A-Za-z0-9_-]*$/)
      if (m) {
        return prev.slice(0, m.index! + m[0].length - m[0].trimStart().length).replace(/@[A-Za-z0-9_-]*$/, '@' + name + ' ')
      }
      return prev + '@' + name + ' '
    })
    setActiveSkill(name)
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
    } else if (activeSkill) {
      // 用户 @ 选中（或手动输入）的技能：直接作为 skill 传给后端，注入技能上下文
      skill = activeSkill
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
    const displayContent = trimmed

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
      // 勾选了知识库即随请求下发 kbIds（后端自动走 RAG 检索），不再依赖独立模式
      const kbIdsForRequest = selectedKbIds.length > 0 ? selectedKbIds : undefined
      // 用户显式选择的模型随请求下发（空串时不传，走后端默认模型）
      const modelForRequest = model || undefined
      const thinkingForRequest = deepThinking
      for await (const event of streamMessage(
        trimmed, targetKey, controller.signal, kbIdsForRequest, modelForRequest, thinkingForRequest, skill,
      )) {
        if (cancelRef.current) break
        updateMessages(targetKey, (prev) =>
          prev.map((m) => {
            if (m.key !== aiKey) return m
            // 后端明确返回的错误事件：展示友好提示并标记错误态，不中断后续事件处理
            if (event.type === 'error') {
              return {
                ...m,
                content: m.content || event.message,
                loading: false,
                error: true,
              }
            }
            // 会话过长软提醒：仅更新提醒条，不改变正文消息
            if (event.type === 'conversation_too_long') {
              setConversationTooLongTurn(event.turnCount)
              return m
            }
            if (event.type === 'text') {
              return { ...m, content: m.content + event.content, loading: false }
            }
            // 同名工具只合并"还在执行中"的那条：running→success/error 属于同一次调用的两帧；
            // 已完成的同名调用（如先导出的 QQ Excel）不会被后续同名调用覆盖（历史 bug：导出多个 Excel 时只显示最后一个）
            const next = event.toolCall
            const prevCalls = m.toolCalls ?? []
            const runningIdx = prevCalls.findIndex(
              (c) => c.toolName === next.toolName && c.status === 'running',
            )
            const toolCalls =
              runningIdx >= 0
                ? prevCalls.map((c, i) =>
                    i === runningIdx ? { ...c, ...next } : c,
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

  // 会话分叉成功：新会话加入列表并切换（分叉来源为当前会话，label 沿用）
  const handleForked = useCallback((newSessionId: string) => {
    loadedSessionsRef.current.delete(newSessionId)
    setConversations((prev) => {
      if (prev.some((c) => c.key === newSessionId)) return prev
      const source = prev.find((c) => c.key === activeKey)
      const label = source && source.label !== '新对话' ? `${source.label}（分叉）` : '分叉会话'
      return [{ key: newSessionId, label, messages: [], createdAt: Date.now() }, ...prev]
    })
    setActiveKey(newSessionId)
  }, [activeKey])

  const bubbleItems = messages.map((m) => {
    const hasErrorTool = (m.toolCalls ?? []).some((t) => t.status === 'error')
    const errorTool = (m.toolCalls ?? []).find((t) => t.status === 'error')
    let displayContent = m.content
    if (m.role === 'ai' && !displayContent && hasErrorTool) {
      displayContent = `工具调用失败：${errorTool?.result || '未知错误'}`
    }
    // AI 生成文档（Word/Excel/PDF）以附件卡片展示在回复内容下方
    const docAttachments = m.role === 'ai' ? extractDocumentAttachments(m.toolCalls) : []

    return {
      key: m.key,
      role: m.role,
      content: displayContent,
      loading: m.role === 'ai' ? m.loading : undefined,
      // AI 回复用完整 Markdown 渲染（表格/代码高亮/引用等）；用户消息保持纯文本
      messageRender: (content: ReactNode) =>
        m.role === 'ai' ? <ChatMarkdown source={String(content ?? '')} /> : content,
      header:
        m.role === 'ai' && m.toolCalls && m.toolCalls.length > 0 ? (
          <ToolCallChain toolCalls={m.toolCalls} />
        ) : undefined,
      footer: (
        <>
          {docAttachments.length > 0 && <DocumentAttachmentCards attachments={docAttachments} />}
          {m.role === 'ai' && m.error ? (
            <Alert
              type="error"
              showIcon
              message={hasErrorTool ? '工具调用失败' : '请求失败'}
              description={
                hasErrorTool
                  ? errorTool?.result
                  : `${m.content || '模型服务调用失败'}。可在下方「模型」中切换其他模型后重新发送试试。`
              }
              className="chat-error-alert"
            />
          ) : null}
        </>
      ),
    }
  })

  const getWelcomeTitle = () => {
    return '有什么可以帮你?'
  }

  const getWelcomeDesc = () => {
    return '基于 Spring AI 与 TDC 业务能力的智能助手，可查询音乐榜单、抖音传播、版权信息等'
  }

  /** 将较大的 token 数格式化为可读文本（如 38.4K / 1M） */
  const formatTokens = (value: number) => {
    if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`
    if (value >= 1_000) return `${(value / 1_000).toFixed(1)}K`
    return String(value)
  }

  return (
    <div className="chat-page">
      <Drawer
        title="对话历史"
        placement="right"
        open={historyDrawerOpen}
        onClose={() => setHistoryDrawerOpen(false)}
        // 侧边抽屉宽度全局固定为 480，与上下文管理抽屉保持一致
        width={480}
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
          {historyPage.length === 0 ? (
            <Empty
              description="暂无对话"
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              className="chat-history-empty"
            />
          ) : (
            historyPage.map((conv) => (
              <div
                key={conv.key}
                className={`chat-history-item ${conv.key === activeKey ? 'active' : ''} press`}
                onClick={() => handleSelectConversation(conv)}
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
        {/* 底部分页：按需查询历史会话，total 为会话总数 */}
        {historyTotal > HISTORY_PAGE_SIZE && (
          <div className="chat-history-pagination">
            <Pagination
              simple
              size="small"
              current={historyPageNum}
              pageSize={HISTORY_PAGE_SIZE}
              total={historyTotal}
              onChange={(page) => loadHistoryPage(page)}
            />
          </div>
        )}
      </Drawer>

      {/* 事件轨迹调试面板：轨迹查看 / 回放对比 / 会话分叉 */}
      <ChatDebugPanel
        open={traceDrawerOpen}
        onClose={() => setTraceDrawerOpen(false)}
        sessionId={activeKey || null}
        onForked={handleForked}
      />

      {/* 上下文管理 Drawer：展示上下文用量 + 手动压缩按钮 */}
      <Drawer
        title="上下文管理"
        placement="right"
        open={contextDrawerOpen}
        onClose={() => setContextDrawerOpen(false)}
        width={480}
        className="chat-context-drawer"
        rootClassName="chat-context-drawer-root"
      >
        <div className="chat-context-body">
          <div className="chat-context-card">
            <div className="chat-context-label">当前模型窗口用量</div>
            {contextLoading ? (
              <div className="chat-context-loading">
                <LoadingOutlined /> 正在统计上下文…
              </div>
            ) : contextUsage ? (
              <>
                <Progress
                  percent={Math.round(contextUsage.ratio * 100)}
                  status={contextUsage.ratio >= 0.7 ? 'exception' : 'active'}
                  strokeColor={contextUsage.ratio >= 0.7 ? '#fa541c' : undefined}
                />
                <div className="chat-context-metrics">
                  <div>
                    <span className="chat-context-num">{formatTokens(contextUsage.usedTokens)}</span>
                    <span className="chat-context-cap">/ {formatTokens(contextUsage.maxTokens)} tokens</span>
                  </div>
                  <div className="chat-context-sub">
                    已用 {formatTokens(contextUsage.usedTokens)} / 上限 {formatTokens(contextUsage.maxTokens)}，
                    占比 {Math.round(contextUsage.ratio * 100)}%
                  </div>
                  <div className="chat-context-sub">
                    历史消息 {contextUsage.messageCount} 条（用户 {contextUsage.turnCount} 轮）
                  </div>
                  {contextUsage.ratio >= 0.7 && (
                    <div className="chat-context-warn">已接近上下文上限，建议压缩或开启新对话。</div>
                  )}
                </div>
              </>
            ) : (
              <Empty
                description="暂无上下文数据"
                image={Empty.PRESENTED_IMAGE_SIMPLE}
              />
            )}
          </div>

          <Button
            type="primary"
            icon={<DatabaseOutlined />}
            className="chat-compact-btn press"
            block
            loading={compacting}
            onClick={handleCompactContext}
          >
            压缩上下文
          </Button>
          <div className="chat-context-tip">
            将当前会话较早的历史消息自动压缩为摘要，保留最近对话原文，释放上下文空间。
          </div>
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
              {/* 会话超过 50 轮的软提醒：提示用户可开启新对话继续，避免长会话上下文过载 */}
              {conversationTooLongTurn !== null && (
                <Alert
                  type="warning"
                  showIcon
                  closable
                  onClose={() => setConversationTooLongTurn(null)}
                  message={`当前对话已达 ${conversationTooLongTurn} 轮，上下文空间有限`}
                  description={
                    <div className="chat-too-long-actions">
                      <span>建议开启新对话以获得更好的回复质量。</span>
                      <Button
                        size="small"
                        type="primary"
                        onClick={handleNewConversation}
                      >
                        新对话
                      </Button>
                    </div>
                  }
                  className="chat-too-long-alert"
                />
              )}
              <Bubble.List
                items={bubbleItems}
                roles={roles}
                className="chat-bubble-list"
              />
            </div>
          )}
        </div>

        <div className="chat-footer">
          <div className="chat-input-stack anim-fade-in">
            {/* 能力引导建议词：仅在无消息时显示，置于发送区模式栏上方；每条一行、不超对话框宽 */}
            {messages.length === 0 && (
              <div className="chat-suggestion-bar">
                <div className="chat-suggestion-title">
                  <span>试试这样问，我能帮你调用对应能力：</span>
                  <button
                    type="button"
                    className="chat-suggestion-refresh"
                    onClick={handleSwapSuggestions}
                  >
                    <ReloadOutlined /> 换一批
                  </button>
                </div>
                {suggestions.map((s) => (
                  <button
                    key={s}
                    type="button"
                    className="chat-suggestion-row"
                    onClick={() => handleSend(s)}
                    title={s}
                  >
                    {s}
                  </button>
                ))}
              </div>
            )}
            <div className="chat-mode-bar">
              {/* 对话模式（普通对话 / 深度思考 二选一）：合并为一个下拉选择按钮 */}
              <ChatDropdown
                value={deepThinking ? 'thinking' : 'normal'}
                onChange={(key) => {
                  setMode('chat')
                  setDeepThinking(key === 'thinking')
                }}
                options={[
                  { key: 'normal', label: '普通对话', icon: <MessageOutlined /> },
                  { key: 'thinking', label: '深度思考', icon: <BulbOutlined /> },
                ]}
                triggerClassName={`chat-mode-btn ${mode === 'chat' ? 'active' : ''} ${deepThinking ? 'chat-thinking-btn' : ''}`}
                triggerLabel={
                  <>
                    {deepThinking ? <BulbOutlined /> : <MessageOutlined />}
                    <span>{deepThinking ? '深度思考' : '普通对话'}</span>
                    <DownOutlined className="chat-mode-caret" />
                  </>
                }
              />

              {activeSkill && (
                <Tag
                  className="chat-active-skill"
                  closable
                  onClose={() => setActiveSkill(null)}
                >
                  @{activeSkill}
                </Tag>
              )}
              {/* 知识库引用面板：自研相对定位下拉，绕开 antd Popover 在非 100% 缩放下的弹层定位错乱 */}
              <KbDropdown
                open={kbPopoverOpen}
                onOpenChange={setKbPopoverOpen}
                kbList={kbList}
                selectedKbIds={selectedKbIds}
                onKbChange={handleKbChange}
              />
              {/* 模型选择：轻量下拉（antd Dropdown/Select 弹层在非 100% 缩放下定位错乱） */}
              <ChatDropdown
                value={model}
                onChange={setModel}
                options={modelOptions.map((m) => ({
                  key: m.value,
                  label: m.label,
                }))}
                triggerClassName={`chat-mode-btn chat-model-btn ${model ? 'active' : ''}`}
                triggerLabel={
                  <>
                    <RobotOutlined />
                    <span>{modelOptions.find((m) => m.value === model)?.label || 'DeepSeek-v4.1-flash（默认）'}</span>
                    <DownOutlined className="chat-mode-caret" />
                  </>
                }
              />
            </div>

            <div className="chat-input-card">
              {/* 输入 / 时的 skill 提示菜单：纯 CSS 定位（antd Dropdown 弹层在非 100% 缩放下定位错乱） */}
              <div className="chat-skill-dd">
                {inputValue.startsWith('/') && !activeSkill && (
                  <div className="chat-dd-menu">
                    {SKILLS.map((s) => (
                      <div
                        key={s.key}
                        className="chat-dd-item"
                        onClick={() => handleSelectSkill(s.key)}
                      >
                        <div className="skill-menu-item">
                          <div className="skill-menu-title">/{s.key}</div>
                          <div className="skill-menu-desc">{s.desc}</div>
                        </div>
                      </div>
                    ))}
                  </div>
                )}
                {/* 输入 @ 时展示已安装技能社区技能，选择后 @该技能执行 */}
                {inputValue.match(/(?:^|\s)@[A-Za-z0-9_-]*$/) && !activeSkill && installedSkills.length > 0 && (
                  <div className="chat-dd-menu">
                    {installedSkills
                      .filter((s) => s.name.toLowerCase().startsWith(atPrefix))
                      .slice(0, 8)
                      .map((s) => (
                        <div
                          key={s.id}
                          className="chat-dd-item"
                          onClick={() => handleSelectMention(s.name)}
                        >
                          <div className="skill-menu-item">
                            <div className="skill-menu-title">@{s.name}</div>
                            <div className="skill-menu-desc">{s.description || s.name}</div>
                          </div>
                        </div>
                      ))}
                  </div>
                )}
                <Sender
                  value={inputValue}
                  onChange={handleInputChange}
                  loading={isStreaming}
                  onSubmit={handleSend}
                  onCancel={handleCancel}
                  placeholder={
                    '输入问题，输入 / 或 @ 选择技能，Enter 发送'
                  }
                  autoSize={{ minRows: 1, maxRows: 6 }}
                  className="chat-sender"
                />
              </div>
            </div>
            <div className="chat-input-hint">
              {deepThinking
                  ? '深度思考模式：回答更严谨，耗时更长；AI 生成内容可能不准确，请验证重要信息。'
                  : 'AI 生成内容可能不准确，请验证重要信息。'}
            </div>
          </div>
        </div>
      </main>

      {/* 用原生 title 代替 antd Tooltip：Tooltip 弹层的滑入动画会使页面产生视觉抖动 */}
      <div className="chat-fab-group">
        <button
          type="button"
          title="新对话"
          className="chat-fab chat-fab-new"
          onClick={handleNewConversation}
          aria-label="新对话"
        >
          <PlusOutlined />
        </button>
        <button
          type="button"
          title="历史对话"
          className={`chat-fab chat-fab-history ${historyDrawerOpen ? 'active' : ''}`}
          onClick={() => setHistoryDrawerOpen(true)}
          aria-label="历史对话"
        >
          <HistoryOutlined />
        </button>
        <button
          type="button"
          title="上下文管理"
          className={`chat-fab chat-fab-context ${contextDrawerOpen ? 'active' : ''}`}
          onClick={handleOpenContextDrawer}
          aria-label="上下文管理"
        >
          <DatabaseOutlined />
        </button>
        <button
          type="button"
          title="事件轨迹调试"
          className={`chat-fab chat-fab-trace ${traceDrawerOpen ? 'active' : ''}`}
          onClick={() => setTraceDrawerOpen(true)}
          aria-label="事件轨迹调试"
        >
          <NodeIndexOutlined />
        </button>
      </div>
    </div>
  )
}

export default ChatPage
