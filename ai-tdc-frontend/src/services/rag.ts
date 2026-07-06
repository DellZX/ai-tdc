import request from './request'

export interface RagStatus {
  documentCount: number
  embeddingDimensions: number
}

export async function uploadText(content: string, filename?: string) {
  const res = await request.post('/rag/upload-text', { content, filename })
  return res.data as string
}

export async function uploadFile(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  const res = await request.post('/rag/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
  return res.data as string
}

export async function getRagStatus() {
  const res = await request.get('/rag/status')
  return res.data as RagStatus
}

export async function clearRag() {
  const res = await request.delete('/rag/clear')
  return res.data as string
}

export async function* ragChat(query: string): AsyncGenerator<string> {
  const response = await fetch('/api/rag/chat', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ query }),
  })
  if (!response.ok) throw new Error(`HTTP ${response.status}`)
  const reader = response.body?.getReader()
  if (!reader) return
  const decoder = new TextDecoder()
  let buffer = ''
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() || ''
    for (const line of lines) {
      if (line.startsWith('data:')) {
        const data = line.slice(5)
        if (data === '[DONE]') return
        yield data
      }
    }
  }
}
