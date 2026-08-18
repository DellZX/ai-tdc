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

export async function generateWeeklyReport(startDate: string, endDate: string): Promise<{ content: string }> {
  const res = await request.post<ApiResponse<WeeklyReportData>>('/weekly/generate', { startDate, endDate })
  return res.data.data
}

export async function getOnboardingGuide(topic: string): Promise<{ topic: string; topicLabel: string; content: string }> {
  const res = await request.get<ApiResponse<OnboardingGuideData>>('/onboarding/guide', { params: { topic } })
  return res.data.data
}
