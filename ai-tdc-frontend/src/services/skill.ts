import request from './request'

/** Skill 目录项 */
export interface SkillCatalogItem {
  title: string
  description: string
}

/** Skill 技能对象（后端 snake_case 经拦截器转为 camelCase） */
export interface SkillItem {
  id: number
  name: string
  description: string
  author: string
  downloads: number
  tags: string[]
  isPublic: boolean
  feishuEnabled: boolean
  overview: string
  catalog: SkillCatalogItem[]
  content: string
  example?: string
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

/** 获取所有公开 Skill */
export async function listSkills(): Promise<SkillItem[]> {
  const res = await request.get<SkillListResponse>('/skills')
  return res.data.data
}

/** 获取 Skill 详情 */
export async function getSkillDetail(id: number): Promise<SkillItem> {
  const res = await request.get<SkillDetailResponse>(`/skills/${id}`)
  return res.data.data
}

/** 安装 Skill（为当前登录用户） */
export async function installSkill(id: number): Promise<string> {
  const res = await request.post<SkillInstallResponse>(`/skills/${id}/install`)
  return res.data.message
}

/** 获取当前用户已安装的 Skill 列表 */
export async function listInstalledSkills(): Promise<SkillItem[]> {
  const res = await request.get<SkillListResponse>('/skills/installed')
  return res.data.data
}
