/** 高频问题（LLM 自省提炼） */
export interface ReflectionFaq {
  question: string
  count: number
  summary: string
}

/** 自省报告中的技能草稿记录 */
export interface ReflectionSkillDraft {
  skillId: number
  name: string
  description: string
}

/** 工具优化建议（LLM 自省提炼） */
export interface ReflectionToolSuggestion {
  tool: string
  issue: string
  suggestion: string
}

/** 每日自省报告 */
export interface ReflectionReportItem {
  id: number
  reportDate: string
  activeUsers: number
  questionCount: number
  /** JSON 字符串，前端自行解析为 ReflectionFaq[] */
  faqs: string
  /** JSON 字符串，前端自行解析为 ReflectionSkillDraft[] */
  skillDrafts: string
  /** JSON 字符串，前端自行解析为 ReflectionToolSuggestion[] */
  toolSuggestions: string
  feishuSent: boolean
  createdAt: string
}

/** 待审核技能草稿（与技能市场 SkillItem 同构，多 status/useCount） */
export interface SkillDraftItem {
  id: number
  name: string
  description: string
  author: string
  tags: string[]
  content: string
  example?: string
  status: string
  useCount: number
  createdAt: string
}

export interface ReflectionReportListResponse {
  code: number
  data: ReflectionReportItem[]
}

export interface SkillDraftListResponse {
  code: number
  data: SkillDraftItem[]
}

export interface ReflectionActionResponse {
  code: number
  message: string
}
