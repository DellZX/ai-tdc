import { getAuthHeaders } from './request'

/** 单条对话消息。 */
export interface ChatMessage {
  role: 'user' | 'assistant'
  content: string
}

/** 工具调用状态：running-调用中，success-完成，error-失败 */
export type ToolCallStatus = 'running' | 'success' | 'error'

/**
 * 工具调用信息。
 * 用于在 AI 回复前展示工具调用状态卡片。
 */
export interface ToolCallInfo {
  /** 工具名称 */
  toolName: string
  /** 调用状态 */
  status: ToolCallStatus
  /** 工具调用参数（可选，原始字符串） */
  args?: string
  /** 工具调用结果（可选） */
  result?: string
}

/**
 * 流式事件类型。
 * - text: AI 回复文本片段
 * - tool_call: 工具调用状态事件
 */
export type StreamEvent =
  | { type: 'text'; content: string }
  | { type: 'tool_call'; toolCall: ToolCallInfo }

/** 工具调用事件在 SSE data 中的前缀标识 */
const TOOL_CALL_PREFIX = 'tool_call:'

/**
 * 解析单条 SSE data 为流式事件。
 *
 * 约定的 data 格式（向后兼容纯文本流）：
 * - 工具调用事件：以 `tool_call:` 前缀开头，后跟 JSON，
 *   如 `tool_call:{"tool_name":"queryChartData","status":"running"}`
 * - 普通文本：不带前缀，直接作为文本片段返回
 *
 * JSON 字段遵循 snake_case（与后端 Jackson 序列化一致），
 * 此处手动映射为 camelCase（SSE 流不走 axios 拦截器，需单独转换）。
 */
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
      // JSON 解析失败，降级为普通文本
    }
  }
  return { type: 'text', content: data }
}

/**
 * 发送对话消息（SSE 流式）。
 * 使用 fetch + ReadableStream 实时接收 AI 响应片段。
 *
 * @param message 用户消息
 * @param conversationId 可选对话 ID，用于上下文连续
 * @param signal 可选 AbortSignal，用于取消请求
 * @returns 异步生成器，逐个 yield 流式事件（文本片段或工具调用事件）
 */
export async function* streamMessage(
  message: string,
  conversationId?: string,
  signal?: AbortSignal,
): AsyncGenerator<StreamEvent> {
  const body: Record<string, string> = { message }
  if (conversationId) body.conversationId = conversationId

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
