import type { ToolCallInfo, ToolCallStatus } from '../../services/chat.data'

export type ChatMode = 'chat'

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

export interface ModeOption {
  key: ChatMode
  label: string
}

export const STREAMING_TYPING = { effect: 'typing', step: 5, interval: 30 } as const

export const SKILLS: SkillOption[] = [
  { key: 'plan', label: '规划', desc: '优先规划任务执行方向' },
  { key: 'spec', label: '规范', desc: '根据需求细化规范与任务' },
  { key: 'brainstorming', label: '头脑风暴', desc: '协作式设计与需求分析' },
  { key: 'web-design-guidelines', label: 'UI 规范检查', desc: '按 Vercel 规范检查 UI' },
  { key: 'chart-visualization', label: '图表生成', desc: '自动选择图表并生成可视化' },
]

/**
 * 可选模型列表（兜底）：页面加载时优先从后端 /chat/models 动态拉取
 * （后端从百炼按厂商筛选最新模型，DeepSeek/通义千问/智谱GLM/Kimi/MiniMax 各 1-2 个），
 * 拉取失败或为空时回退到本列表（与后端内置兜底保持一致）。
 * - 默认选中 DeepSeek-v4.1-flash（费用低、效果稳定）。
 * - "深度思考"不是模型，而是对话框上的独立开关，通过请求的 thinking 参数控制
 *   （deepseek/qwen 系模型均生效，见后端 attemptStream）。
 * - 所有模型统一走百炼主客户端（同一 base-url/key），失败自动降级到备用 qwen3.8-flash。
 */
export const CHAT_MODELS: { label: string; value: string }[] = [
  { label: 'DeepSeek-v4.1-flash（默认）', value: 'deepseek-v4.1-flash' },
  { label: 'DeepSeek-v4-pro', value: 'deepseek-v4-pro' },
  { label: 'Qwen-3.8-max', value: 'qwen3.8-max' },
  { label: 'Qwen-3.8-flash', value: 'qwen3.8-flash' },
  { label: 'GLM-5.3', value: 'glm-5.3' },
  { label: 'GLM-5.2', value: 'glm-5.2' },
  { label: 'Kimi-k3', value: 'kimi-k3' },
  { label: 'Kimi-k2.6', value: 'kimi-k2.6' },
  { label: 'MiniMax-M3', value: 'MiniMax/MiniMax-M3' },
  { label: 'MiniMax-M2.7', value: 'MiniMax/MiniMax-M2.7' },
]

export const AI_AVATAR = '/logo-small-red.png'

/**
 * 新建对话页的建议词（能力引导）：当后端能力列表为空或拉取失败时作为兜底展示，
 * 也是建议词池的基础。每条必须对应当前账号在 center-data 中真实可调用的能力，
 * 严禁凭空捏造能力、严禁引导调用公司无版权的艺人（如"周杰伦"），本司可用"许嵩"。
 * 逐条对应真实工具：
 *  - 许嵩抖音视频传播统计 → /center-data/backend/douyin/monitor/statistics（抖音监控-统计）
 *  - 抖音飙升歌曲           → /center-data/backend/dmh-track-data/soaring-songs（歌曲数据飙升歌曲）
 *  - 微博热搜               → /center-data/backend/trend-hotspot/weibo/hot（微博热搜）
 *  - 太合榜单热歌排行       → /center-data/backend/music/charts/taihe/detail/list（太合榜单详情-歌曲列表）
 */
export const WELCOME_SUGGESTIONS: string[] = [
  '帮我查一下许嵩在抖音的视频传播统计',
  '看看最近抖音上哪些歌曲飙升最快',
  '查一下今天微博热搜有什么',
  '看看太合榜单本周的热歌排行',
]

export const TOOL_STATUS_META: Record<ToolCallStatus, ToolStatusMeta> = {
  running: { color: 'processing', label: '调用中' },
  success: { color: 'success', label: '已完成' },
  error: { color: 'error', label: '失败' },
}
