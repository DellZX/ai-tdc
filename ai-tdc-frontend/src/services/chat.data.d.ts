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
