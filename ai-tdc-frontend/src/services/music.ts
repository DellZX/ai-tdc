import request from './request'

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

export async function generateMusic(data: {
  prompt: string
  lyrics?: string
  title?: string
  style?: string
  mode?: string
}) {
  const res = await request.post('/music/generate', data)
  return res.data
}

export async function getMusicStatus(taskId: string) {
  const res = await request.get(`/music/status/${taskId}`)
  return res.data
}

export async function getMusicHistory(pageNum: number, pageSize: number) {
  const res = await request.get('/music/history', {
    params: { page_num: pageNum, page_size: pageSize },
  })
  return res.data as MusicHistoryResult
}
