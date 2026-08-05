import request from './request'
import type {
  CreateSkillParams,
  LeaderboardResponse,
  SkillDetailResponse,
  SkillFileItem,
  SkillFileListResponse,
  SkillInstallResponse,
  SkillItem,
  SkillListResponse,
  SkillUploadResponse,
} from './skill.data'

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

/**
 * 上传 Skill ZIP 压缩包,后端解压解析后入库。
 * @param file ZIP 文件
 * @returns 创建后的 Skill 元信息
 */
export async function uploadSkillPackage(file: File): Promise<SkillItem> {
  const formData = new FormData()
  formData.append('file', file)
  const res = await request.post<SkillUploadResponse>('/skills/upload-by-package', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 60000,
  })
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '上传失败')
  }
  return res.data.data
}

/**
 * 预解析 ZIP 压缩包:仅解析元信息不入库,供前端预览。
 */
export async function parseSkillPackage(file: File): Promise<SkillItem> {
  const formData = new FormData()
  formData.append('file', file)
  const res = await request.post<SkillDetailResponse>('/skills/parse-package', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 30000,
  })
  return res.data.data
}

/**
 * 查询 Skill 的文件列表(不含二进制内容)。
 */
export async function listSkillFiles(id: number): Promise<SkillFileItem[]> {
  const res = await request.get<SkillFileListResponse>(`/skills/${id}/files`)
  return res.data.data
}

/**
 * 下载 Skill 压缩包:返回 Blob,由调用方触发浏览器下载。
 */
export async function downloadSkillPackage(id: number, name: string, version?: string): Promise<void> {
  const res = await request.get(`/skills/${id}/download`, {
    responseType: 'blob',
    timeout: 30000,
  })
  // res.data 是 Blob
  const blob = res.data as Blob
  const url = window.URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  const ver = version ? `-v${version}` : ''
  link.download = `${name}${ver}.zip`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  window.URL.revokeObjectURL(url)
}

