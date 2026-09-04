import request from './request'

/** 后端统一响应外层包装 */
interface ApiResponse<T> {
  code: number
  data: T
}

/** 早报响应数据结构 */
interface MorningBriefData {
  date: string
  content: string
}

/** 周报响应数据结构 */
interface WeeklyReportData {
  content: string
}

/** 新人导师响应数据结构 */
interface OnboardingGuideData {
  topic: string
  topicLabel: string
  content: string
}

export async function getMorningBrief(): Promise<{ date: string; content: string }> {
  const res = await request.get<ApiResponse<MorningBriefData>>('/morning/today')
  return res.data.data
}

/** 周报生成：后端 WeeklyReportRequest 仅接受 topic，传入其他字段会触发 Jackson 未知属性 400 */
export async function generateWeeklyReport(topic: string): Promise<{ content: string }> {
  const res = await request.post<ApiResponse<WeeklyReportData>>('/weekly/generate', { topic })
  return res.data.data
}

export async function getOnboardingGuide(topic: string): Promise<{ topic: string; topicLabel: string; content: string }> {
  const res = await request.get<ApiResponse<OnboardingGuideData>>('/onboarding/guide', { params: { topic } })
  return res.data.data
}
