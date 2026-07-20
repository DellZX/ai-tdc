import request, { getAuthHeaders } from './request'

export interface KbItem {
  id: number
  name: string
  description: string
  scope: string
  ownerId: number
  icon: string
  isSeed: boolean
  docCount: number
  createdAt?: string
}

export interface KbDoc {
  id: number
  filename: string
  size?: number
  updatedAt?: string
}

export interface RagStatus {
  documentCount: number
  embeddingDimensions: number
  kbCount?: number
}

function mapKb(raw: any): KbItem {
  return {
    id: raw.id,
    name: raw.name,
    description: raw.description || '',
    scope: raw.scope || 'public',
    ownerId: raw.owner_id ?? raw.ownerId ?? 0,
    icon: raw.icon || '📚',
    isSeed: !!raw.is_seed || raw.isSeed === true || raw.isSeed === 1,
    docCount: raw.doc_count ?? raw.docCount ?? 0,
    createdAt: raw.created_at ?? raw.createdAt,
  }
}

export async function listKbs(): Promise<KbItem[]> {
  const res = await request.get<any>('/rag/kb/list')
  const arr = res.data?.data ?? res.data ?? []
  return Array.isArray(arr) ? arr.map(mapKb) : []
}

export async function createKb(data: { name: string; description?: string; scope?: string; icon?: string }) {
  const res = await request.post<any>('/rag/kb/create', data)
  return res.data
}

export async function deleteKb(id: number) {
  const res = await request.delete<any>(`/rag/kb/${id}`)
  return res.data
}

export async function listKbDocs(id: number): Promise<KbDoc[]> {
  const res = await request.get<any>(`/rag/kb/${id}/docs`)
  const arr = res.data?.data ?? res.data ?? []
  return Array.isArray(arr) ? arr.map((d: any) => ({
    id: d.id,
    filename: d.filename || d.name || '',
    size: d.size,
    updatedAt: d.updated_at ?? d.updatedAt,
  })) : []
}

export async function uploadKbDoc(id: number, file: File): Promise<any> {
  const formData = new FormData()
  formData.append('file', file)
  const token = localStorage.getItem('token')
  const res = await fetch(`/api/ai-tdc/rag/kb/${id}/upload`, {
    method: 'POST',
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: formData,
  })
  if (!res.ok) throw new Error(`HTTP ${res.status}`)
  return res.json()
}

export async function getExamplePreview(): Promise<{ content: string; filename: string }> {
  const res = await request.get<any>('/rag/kb/example/preview')
  const d = res.data?.data ?? res.data ?? {}
  return { content: d.content || '', filename: d.filename || 'example.md' }
}

export async function getRagStatus(): Promise<RagStatus> {
  const res = await request.get<any>('/rag/status')
  const d = res.data?.data ?? res.data ?? {}
  return {
    documentCount: d.document_count ?? d.documentCount ?? 0,
    embeddingDimensions: d.embedding_dimensions ?? d.embeddingDimensions ?? 0,
    kbCount: d.kb_count ?? d.kbCount,
  }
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

export async function clearRag() {
  const res = await request.delete('/rag/clear')
  return res.data as string
}

export async function* ragChat(query: string, kbIds?: number[]): AsyncGenerator<string> {
  const body: any = { query }
  if (kbIds && kbIds.length > 0) body.kb_ids = kbIds
  const response = await fetch('/api/ai-tdc/rag/chat', {
    method: 'POST',
    headers: getAuthHeaders(),
    body: JSON.stringify(body),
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
