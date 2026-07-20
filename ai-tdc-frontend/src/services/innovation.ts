import request from './request'

export async function getMorningBrief(): Promise<{ date: string; content: string }> {
  const res = await request.get<{ code: number; data: { date: string; content: string } }>('/morning/today')
  return res.data.data
}

export async function generateWeeklyReport(startDate: string, endDate: string): Promise<{ content: string }> {
  const res = await request.post<{ code: number; data: { content: string } }>('/weekly/generate', { startDate, endDate })
  return res.data.data
}

export async function getOnboardingGuide(topic: string): Promise<{ topic: string; topicLabel: string; content: string }> {
  const res = await request.get<{ code: number; data: any }>('/onboarding/guide', { params: { topic } })
  return res.data.data
}
