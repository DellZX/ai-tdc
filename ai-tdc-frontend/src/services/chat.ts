import { getAuthHeaders } from './request'
import request from './request'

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

/** 后端 ChatHistoryVo 经 snake_case→camelCase 转换后的结构 */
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

const TOOL_CALL_PREFIX = 'tool_call:'

function parseStreamEvent(data: string): StreamEvent {
  if (data.startsWith(TOOL_CALL_PREFIX)) {
    const raw = data.slice(TOOL_CALL_PREFIX.length)
    try {
      const obj = JSON.parse(raw) as Record<string, unknown>
      const toolName = obj.tool_name
      const status = obj.status
      if (typeof toolName === 'string' && typeof status === 'string') {
        const toolCall: ToolCallInfo = {
          toolName,
          status: status as ToolCallStatus,
        }
        if (typeof obj.args === 'string') toolCall.args = obj.args
        if (typeof obj.result === 'string') toolCall.result = obj.result
        return { type: 'tool_call', toolCall }
      }
    } catch {
    }
  }
  return { type: 'text', content: data }
}

export async function* streamMessage(
  message: string,
  conversationId?: string,
  signal?: AbortSignal,
  kbIds?: number[],
): AsyncGenerator<StreamEvent> {
  // send 请求只携带用户当前问题（不再传历史），历史由后端按 session_id 从 DB 取
  const body: Record<string, unknown> = { message }
  if (conversationId) body.conversationId = conversationId
  if (kbIds && kbIds.length > 0) body.kbIds = kbIds

  const response = await fetch('/api/chat/send', {
    method: 'POST',
    headers: {
      ...getAuthHeaders(),
      'Accept': 'text/event-stream',
    },
    body: JSON.stringify(body),
    signal,
  })

  if (!response.ok) {
    throw new Error(`HTTP ${response.status}: ${response.statusText}`)
  }

  const contentType = response.headers.get('content-type') || ''
  const isSse = contentType.includes('text/event-stream')

  const reader = response.body?.getReader()
  if (!reader) return

  const decoder = new TextDecoder()
  let buffer = ''

  // 后端返回的是 chunked 纯文本流(每个 chunk 是一段文本,以 [DONE] 结尾)
  // 同时兼容 SSE 格式(data: xxx\n\n)以对标大厂规范
  while (true) {
    const { done, value } = await reader.read()
    if (done) break

    buffer += decoder.decode(value, { stream: true })

    if (isSse) {
      // SSE 模式:按 data: 前缀解析（Spring 自动加 data: 前缀）
      const lines = buffer.split('\n')
      buffer = lines.pop() || ''
      let eventData: string[] = []
      for (const line of lines) {
        if (line.startsWith('data:')) {
          // slice(5) 去掉 "data:"，再 trim 去掉可能的前导空格
          eventData.push(line.slice(5).trimStart())
        } else if (line === '') {
          if (eventData.length > 0) {
            const data = eventData.join('\n')
            eventData = []
            if (data === '[DONE]') return
            yield parseStreamEvent(data)
          }
        }
      }
    } else {
      // 纯文本流模式:检查 buffer 是否包含 [DONE] 标记
      const doneIdx = buffer.indexOf('[DONE]')
      if (doneIdx >= 0) {
        const text = buffer.slice(0, doneIdx)
        if (text) yield parseStreamEvent(text)
        return
      }
      // 每次 decode 的 chunk 直接作为文本事件 yield(流式显示)
      if (buffer) {
        yield parseStreamEvent(buffer)
        buffer = ''
      }
    }
  }

  // 处理剩余 buffer
  if (buffer) {
    if (buffer === '[DONE]') return
    yield parseStreamEvent(buffer)
  }
}

/**
 * 拉取指定会话的历史消息（从后端 PostgreSQL 取，替代 localStorage）。
 * 对标 OpenAI GET /v1/messages?session_id=xxx。
 */
export async function fetchHistory(sessionId: string, limit = 50): Promise<HistoryMessage[]> {
  const res = await request.get('/chat/history', {
    params: { session_id: sessionId, limit },
  })
  return (res.data ?? []) as HistoryMessage[]
}

/**
 * 列出当前用户的所有会话（用于侧边栏历史列表）。
 * 对标 OpenAI GET /v1/threads。
 */
export async function fetchSessions(limit = 50): Promise<HistoryMessage[]> {
  const res = await request.get('/chat/sessions', {
    params: { limit },
  })
  return (res.data ?? []) as HistoryMessage[]
}

/**
 * 清空指定会话的历史记录。
 */
export async function clearSession(sessionId: string): Promise<void> {
  await request.delete(`/chat/sessions/${encodeURIComponent(sessionId)}`)
}
