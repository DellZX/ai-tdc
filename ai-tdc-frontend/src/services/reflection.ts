import request from './request'
import type {
  ReflectionActionResponse,
  ReflectionReportItem,
  ReflectionReportListResponse,
  SkillDraftItem,
  SkillDraftListResponse,
} from './reflection.data'

/** 查询最近 N 天自省报告（默认 30 天） */
export async function listReflectionReports(limit = 30): Promise<ReflectionReportItem[]> {
  const res = await request.get<ReflectionReportListResponse>('/reflection/reports', {
    params: { limit },
  })
  return res.data.data
}

/** 查询待审核的 AI 自省技能草稿 */
export async function listSkillDrafts(): Promise<SkillDraftItem[]> {
  const res = await request.get<SkillDraftListResponse>('/reflection/skill-drafts')
  return res.data.data
}

/** 发布草稿（draft→published，进入技能市场） */
export async function publishSkillDraft(id: number): Promise<string> {
  const res = await request.post<ReflectionActionResponse>(`/reflection/skill-drafts/${id}/publish`)
  return res.data.message
}

/** 驳回草稿（draft→rejected） */
export async function rejectSkillDraft(id: number): Promise<string> {
  const res = await request.post<ReflectionActionResponse>(`/reflection/skill-drafts/${id}/reject`)
  return res.data.message
}

/** 手动触发自省（回看最近 3 天对话） */
export async function runReflection(): Promise<string> {
  const res = await request.post<ReflectionActionResponse>('/reflection/run')
  return res.data.message
}

/** 手动触发工具覆盖率校验（比对声明与注册，结果推送飞书） */
export async function runCoverageCheck(): Promise<string> {
  const res = await request.post<ReflectionActionResponse>('/reflection/coverage-check')
  return res.data.message
}
