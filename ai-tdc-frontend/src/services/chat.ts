import { getAuthHeaders } from './request'
import request from './request'
import type {
  CompactResult,
  ContextUsage,
  HistoryMessage,
  SessionForkResult,
  SessionPage,
  StreamEvent,
  ToolCallInfo,
  ToolCallStatus,
  TraceEvent,
  TurnReplayResult,
} from './chat.data'
import { TOOL_CALL_PREFIX, ERROR_PREFIX, CONVERSATION_TOO_LONG_PREFIX } from './chat.constants'

/**
 * 将后端 error 事件的技术性错误信息转换为用户可读的中文提示。
 */
function toFriendlyError(rawMessage: string): string {
  if (rawMessage.includes('insufficient balance')) {
    return 'AI 服务调用失败：模型账户余额不足（402），请联系管理员充值后重试。'
  }
  if (rawMessage.includes('401') || rawMessage.toLowerCase().includes('unauthorized')) {
    return 'AI 服务调用失败：API Key 无效或已过期（401），请检查模型服务配置。'
  }
  if (rawMessage.includes('timeout') || rawMessage.toLowerCase().includes('timed out')) {
    return 'AI 服务调用失败：请求超时，请稍后重试。'
  }
  if (rawMessage.includes('Connection refused') || rawMessage.includes('connect')) {
    return 'AI 服务调用失败：无法连接模型服务，请确认网络或服务状态。'
  }
  return `AI 服务调用失败：${rawMessage}`
}

function parseStreamEvent(data: string): StreamEvent {
  // 会话过长软提醒：data:conversation_too_long:{turnCount}
  // 非阻塞事件，仅触发前端"更换新对话"提醒条，不参与正文展示
  if (data.startsWith(CONVERSATION_TOO_LONG_PREFIX)) {
    const raw = data.slice(CONVERSATION_TOO_LONG_PREFIX.length).trim()
    const turnCount = Number.parseInt(raw, 10)
    return { type: 'conversation_too_long', turnCount: Number.isFinite(turnCount) ? turnCount : 0 }
  }
  // 后端错误事件：data:error:{"error_code":"...","error_message":"..."}
  // 解析后转为友好中文提示，避免把原始 JSON 直接展示给用户
  if (data.startsWith(ERROR_PREFIX)) {
    const raw = data.slice(ERROR_PREFIX.length)
    try {
      const obj = JSON.parse(raw) as Record<string, unknown>
      const errorMessage = typeof obj.error_message === 'string' ? obj.error_message : ''
      return { type: 'error', message: toFriendlyError(errorMessage || raw) }
    } catch {
      return { type: 'error', message: toFriendlyError(raw) }
    }
  }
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
  model?: string,
  thinking?: boolean,
  skill?: string,
): AsyncGenerator<StreamEvent> {
  // send 请求只携带用户当前问题（不再传历史），历史由后端按 session_id 从 DB 取
  const body: Record<string, unknown> = { message }
  if (conversationId) body.conversationId = conversationId
  if (kbIds && kbIds.length > 0) body.kbIds = kbIds
  // 用户选择的模型覆盖（用于调用失败后切换模型重试）
  if (model) body.model = model
  // 深度思考模式：后端路由到 deepseek-reasoner，失败自动降级 deepseek-chat
  if (thinking) body.thinking = true
  // 用户 @ 显式调用的技能：后端解析后注入到系统提示，强制按技能执行
  if (skill) body.skill = skill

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
          // SSE 规范只剥掉 data: 后的"一个"空格，且 Spring 写 data: 时本就不加空格；
          // delta 开头的空格是正文内容（如 "###" + " 关键数值对照" 两个 token），
          // trimStart 会把它误杀，导致流式渲染时标题缺空格而不生效
          const payload = line.slice(5)
          eventData.push(payload.startsWith(' ') ? payload.slice(1) : payload)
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
 * 分页列出当前用户的会话（用于侧边栏历史列表）。
 * 对标 OpenAI GET /v1/threads。
 */
export async function fetchSessions(pageNum = 1, pageSize = 20): Promise<SessionPage> {
  const res = await request.get('/chat/sessions', {
    params: { page_num: pageNum, page_size: pageSize },
  })
  return res.data as SessionPage
}

/**
 * 清空指定会话的历史记录。
 */
export async function clearSession(sessionId: string): Promise<void> {
  await request.delete(`/chat/sessions/${encodeURIComponent(sessionId)}`)
}

/**
 * 查询会话事件轨迹（调试面板用）。
 * 返回该会话所有 turn 的运行事件：turn_started / rag_retrieval / tool_call /
 * assistant_message（内嵌 toolCallRecords 工具调用链）/ turn_finished 等。
 */
export async function fetchTrace(sessionId: string, limit = 200): Promise<TraceEvent[]> {
  const res = await request.get(`/chat/trace/${encodeURIComponent(sessionId)}`, {
    params: { limit },
  })
  return (res.data ?? []) as TraceEvent[]
}

/**
 * 按 turnId 重放某次 turn，返回新旧回答对比。
 * 不写 chat_history、不产生新事件，不污染原会话。
 */
export async function replayTurn(turnId: string, presetOverride?: string): Promise<TurnReplayResult> {
  const res = await request.post('/chat/replay', {
    turnId,
    ...(presetOverride ? { presetOverride } : {}),
  })
  return res.data as TurnReplayResult
}

/**
 * 会话分叉：从源会话复制最新 N 条历史到新会话。
 * 事件流不复制，新会话事件从分叉时刻起独立写入。
 */
export async function forkSession(
  sourceSessionId: string,
  keepCount = 10,
): Promise<SessionForkResult> {
  const res = await request.post('/chat/fork', {
    sourceSessionId,
    keepCount,
  })
  return res.data as SessionForkResult
}

/**
 * 查询会话上下文用量（前端「上下文管理 Drawer」展示）。
 * @param sessionId 会话 id
 * @param model     当前模型名（决定上下文窗口；省略用后端默认）
 */
export async function fetchContextUsage(sessionId: string, model?: string): Promise<ContextUsage> {
  const res = await request.get('/chat/context/usage', {
    params: { session_id: sessionId, ...(model ? { model } : {}) },
  })
  return res.data as ContextUsage
}

/**
 * 手动压缩会话上下文（前端「上下文管理 Drawer」压缩按钮触发）。
 * 忽略 token 预算/条数触发判断，立即把前 N 条历史压成摘要并保留最近原文。
 * @param sessionId 会话 id
 * @param model     当前模型名（决定摘要 LLM；省略用后端默认）
 */
export async function compactContext(sessionId: string, model?: string): Promise<CompactResult> {
  const res = await request.post('/chat/context/compact', null, {
    params: { session_id: sessionId, ...(model ? { model } : {}) },
  })
  return res.data as CompactResult
}

/** 可选对话模型项（后端 ChatModelVo 序列化字段：modelId/label/provider） */
export interface ChatModelOption {
  modelId: string
  label: string
  provider: string
}

/**
 * 拉取可选对话模型列表（后端从百炼动态拉取并按厂商筛选，失败时后端返回内置兜底）。
 * 调用方自行兜底：返回空数组时用前端静态 CHAT_MODELS。
 */
export async function fetchChatModels(): Promise<ChatModelOption[]> {
  const res = await request.get('/chat/models')
  return (res.data ?? []) as ChatModelOption[]
}
