import request from './request'
import type { MusicGenerateRequest, MusicHistoryResult } from './music.data'

export async function generateMusic(data: MusicGenerateRequest) {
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
