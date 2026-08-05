import type { ToolCallInfo, ToolCallStatus } from '../../services/chat.data'

export type ChatMode = 'chat' | 'rag' | 'agent' | 'music'

export interface ChatMessage {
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

export interface Conversation {
  key: string
  label: string
  messages: ChatMessage[]
  createdAt: number
}

export interface ToolStatusMeta {
  color: string
  label: string
}

export interface SkillOption {
  key: string
  label: string
  desc: string
}

export interface MusicStyleOption {
  label: string
  value: string
}

export interface ModeOption {
  key: ChatMode
  label: string
}

export const ACTIVE_KEY_STORAGE = 'aitdc_active_conv'

export const STREAMING_TYPING = { effect: 'typing', step: 5, interval: 30 } as const

export const SKILLS: SkillOption[] = [
  { key: 'plan', label: '规划', desc: '优先规划任务执行方向' },
  { key: 'spec', label: '规范', desc: '根据需求细化规范与任务' },
  { key: 'brainstorming', label: '头脑风暴', desc: '协作式设计与需求分析' },
  { key: 'web-design-guidelines', label: 'UI 规范检查', desc: '按 Vercel 规范检查 UI' },
  { key: 'chart-visualization', label: '图表生成', desc: '自动选择图表并生成可视化' },
]

export const MUSIC_STYLES: MusicStyleOption[] = [
  { label: '流行 Pop', value: 'pop' },
  { label: '摇滚 Rock', value: 'rock' },
  { label: '电子 Electronic', value: 'electronic' },
  { label: '古典 Classical', value: 'classical' },
  { label: '爵士 Jazz', value: 'jazz' },
  { label: '民谣 Folk', value: 'folk' },
]

export const AI_AVATAR = '/logo-small-red.png'

export const TOOL_STATUS_META: Record<ToolCallStatus, ToolStatusMeta> = {
  running: { color: 'processing', label: '调用中' },
  success: { color: 'success', label: '已完成' },
  error: { color: 'error', label: '失败' },
}
