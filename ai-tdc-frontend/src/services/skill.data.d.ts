export interface SkillCatalogItem {
  title: string
  description: string
}

export interface SkillFileItem {
  id: number
  skillId: number
  relativePath: string
  fileName: string
  fileExt: string
  fileSize: number
  isEntry: boolean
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
  version?: string
  sizeBytes?: number
  fileCount?: number
  skillType?: string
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

export interface SkillListResponse {
  code: number
  data: SkillItem[]
}

export interface SkillDetailResponse {
  code: number
  data: SkillItem
}

export interface SkillFileListResponse {
  code: number
  data: SkillFileItem[]
}

export interface SkillInstallResponse {
  code: number
  message: string
}

export interface SkillUploadResponse {
  code: number
  message: string
  data: SkillItem
}

export interface SkillLeaderboardItem {
  id: number
  name: string
  author: string
  downloads: number
  description: string
}

export interface LeaderboardResponse {
  code: number
  data: SkillLeaderboardItem[]
}
