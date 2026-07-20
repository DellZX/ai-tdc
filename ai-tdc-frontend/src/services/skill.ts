import request from './request'

export interface SkillCatalogItem {
  title: string
  description: string
}

export interface SkillItem {
  id: number
  name: string
  description: string
  author: string
  downloads: number
  tags: string[]
  isPublic: boolean
  feishuEnabled: boolean
  systemPrompt?: string
  overview: string
  catalog: SkillCatalogItem[]
  content: string
  example?: string
  ownerId?: number
}

export interface CreateSkillParams {
  name: string
  description: string
  tags: string
  systemPrompt: string
  overview: string
  content: string
  example: string
}

interface SkillListResponse {
  code: number
  data: SkillItem[]
}

interface SkillDetailResponse {
  code: number
  data: SkillItem
}

interface SkillInstallResponse {
  code: number
  message: string
}

interface LeaderboardResponse {
  code: number
  data: Array<{ id: number; name: string; author: string; downloads: number; description: string }>
}

export async function listSkills(): Promise<SkillItem[]> {
  const res = await request.get<SkillListResponse>('/skills')
  return res.data.data
}

export async function searchSkills(keyword: string): Promise<SkillItem[]> {
  const res = await request.get<SkillListResponse>('/skills/search', { params: { keyword } })
  return res.data.data
}

export async function getSkillDetail(id: number): Promise<SkillItem> {
  const res = await request.get<SkillDetailResponse>(`/skills/${id}`)
  return res.data.data
}

export async function installSkill(id: number): Promise<string> {
  const res = await request.post<SkillInstallResponse>(`/skills/${id}/install`)
  return res.data.message
}

export async function uninstallSkill(id: number): Promise<string> {
  const res = await request.post<SkillInstallResponse>(`/skills/${id}/uninstall`)
  return res.data.message
}

export async function deleteSkill(id: number): Promise<string> {
  const res = await request.delete<SkillInstallResponse>(`/skills/${id}`)
  return res.data.message
}

export async function createSkill(params: CreateSkillParams): Promise<SkillItem> {
  const res = await request.post<{ code: number; data: SkillItem; message: string }>('/skills', params)
  return res.data.data
}

export async function listInstalledSkills(): Promise<SkillItem[]> {
  const res = await request.get<SkillListResponse>('/skills/installed')
  return res.data.data
}

export async function getSkillLeaderboard(): Promise<LeaderboardResponse['data']> {
  const res = await request.get<LeaderboardResponse>('/skills/leaderboard')
  return res.data.data
}
