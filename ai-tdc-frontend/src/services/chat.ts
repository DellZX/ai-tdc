import { getAuthHeaders } from './request'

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
  const body: Record<string, unknown> = { message }
  if (conversationId) body.conversationId = conversationId
  if (kbIds && kbIds.length > 0) body.kbIds = kbIds

  const response = await fetch('/api/chat/send', {
    method: 'POST',
    headers: getAuthHeaders(),
    body: JSON.stringify(body),
    signal,
  })

  if (!response.ok) {
    throw new Error(`HTTP ${response.status}: ${response.statusText}`)
  }

  const reader = response.body?.getReader()
  if (!reader) return

  const decoder = new TextDecoder()
  let buffer = ''
  let eventData: string[] = []

  while (true) {
    const { done, value } = await reader.read()
    if (done) break

    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() || ''

    for (const line of lines) {
      if (line.startsWith('data:')) {
        eventData.push(line.slice(5))
      } else if (line === '') {
        if (eventData.length > 0) {
          const data = eventData.join('\n')
          eventData = []
          if (data === '[DONE]') return
          yield parseStreamEvent(data)
        }
      }
    }
  }

  if (eventData.length > 0) {
    const data = eventData.join('\n')
    if (data !== '[DONE]') {
      yield parseStreamEvent(data)
    }
  }
}
