export interface ChatMessage {
  role: 'user' | 'assistant'
  content: string
}

export type ToolCallStatus = 'running' | 'success' | 'error'

export interface ToolCallInfo {
  toolName: string
  status: ToolCallStatus
  args?: string
  result?: string
}

export type StreamEvent =
  | { type: 'text'; content: string }
  | { type: 'tool_call'; toolCall: ToolCallInfo }
  | { type: 'error'; message: string }
  | { type: 'conversation_too_long'; turnCount: number }

export interface HistoryMessage {
  id: number
  sessionId: string
  role: 'user' | 'assistant' | 'system'
  content: string
  toolCalls?: ToolCallInfo[]
  model?: string
  tokens?: number
  createdAt?: string
}

/** 会话事件轨迹中的工具调用记录（assistant_message 事件 payload 内嵌） */
export interface TraceToolCallRecord {
  name?: string
  args?: string
  result?: string
  status?: string
  durationMs?: number
}

/** 会话事件轨迹（GET /chat/trace/{sessionId}） */
export interface TraceEvent {
  id: number
  sessionId: string
  turnId: string
  userId?: number
  eventType: string
  eventPayload?: Record<string, unknown> | null
  createdAt?: string
}

/** Turn 回放对比结果（POST /chat/replay） */
export interface TurnReplayResult {
  originalTurnId: string
  replayTurnId: string
  originalMessage?: string
  originalPreset?: string
  originalAnswer?: string
  replayedAnswer?: string
  replayedAt?: string
  latencyMs?: number
  presetUsed?: string
  identical: boolean
  diffSummary?: string
}

/** 会话分叉结果（POST /chat/fork） */
export interface SessionForkResult {
  sourceSessionId: string
  targetSessionId: string
  forkedCount: number
}

/** 会话上下文用量（GET /chat/context/usage） */
export interface ContextUsage {
  usedTokens: number
  maxTokens: number
  ratio: number
  messageCount: number
  turnCount: number
}

/** 上下文压缩结果（POST /chat/context/compact） */
export interface CompactResult {
  compacted: boolean
  summary: string
  originalSize: number
  compactedSize: number
  remainingSize: number
}
