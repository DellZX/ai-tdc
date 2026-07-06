import request from './request'

/** 单条对话消息。 */
export interface ChatMessage {
  role: 'user' | 'assistant'
  content: string
}

/**
 * 发送对话消息（SSE 流式）。
 * 使用 fetch + ReadableStream 实时接收 AI 响应片段。
 *
 * @param message 用户消息
 * @returns 异步生成器，逐个 yield AI 响应文本片段
 */
export async function* streamMessage(message: string): AsyncGenerator<string> {
  const response = await fetch('/api/chat/send', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ message }),
  })

  if (!response.ok) {
    throw new Error(`HTTP ${response.status}: ${response.statusText}`)
  }

  const reader = response.body?.getReader()
  if (!reader) return

  const decoder = new TextDecoder()
  let buffer = ''

  while (true) {
    const { done, value } = await reader.read()
    if (done) break

    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() || ''

    for (const line of lines) {
      if (line.startsWith('data:')) {
        const data = line.slice(5)
        if (data === '[DONE]') return
        yield data
      }
    }
  }
}

/**
 * 获取对话历史（占位，后端接口尚未接入）。
 */
export async function getChatHistory(): Promise<unknown> {
  const res = await request.get('/chat/history')
  return res.data
}
