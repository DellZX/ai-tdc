export interface MusicHistoryItem {
  id: number
  prompt: string
  lyrics?: string
  title?: string
  style?: string
  mode?: string
  taskId?: string
  audioUrl?: string
  status: string
  createdAt: string
  updatedAt: string
}

export interface MusicHistoryResult {
  list: MusicHistoryItem[]
  total: number
  pageNum: number
  pageSize: number
}

export interface MusicGenerateRequest {
  prompt: string
  lyrics?: string
  title?: string
  style?: string
  mode?: string
}
