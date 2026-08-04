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
  chunkCount?: number
  totalChars?: number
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
  return Array.isArray(arr) ? arr.map((d: any, idx: number) => ({
    id: d.id ?? idx,
    filename: d.filename || d.name || '',
    size: d.size,
    updatedAt: d.updated_at ?? d.updatedAt,
    chunkCount: d.chunk_count ?? d.chunkCount,
    totalChars: d.total_chars ?? d.totalChars,
  })) : []
}

/**
 * 查看文档全文:返回该文件所有分块拼接后的完整文本
 */
export async function getDocContent(kbId: number, filename: string): Promise<{ filename: string; content: string; chunkCount: number }> {
  const res = await request.get<any>(`/rag/kb/${kbId}/doc/content`, {
    params: { filename },
  })
  const d = res.data?.data ?? res.data ?? {}
  return {
    filename: d.filename || filename,
    content: d.content || '',
    chunkCount: d.chunk_count ?? d.chunkCount ?? 0,
  }
}

/**
 * 下载文档:触发浏览器下载(分块拼接后的纯文本/Markdown)
 * PDF/Word 等原始二进制未存储,下载的是提取后的文本
 */
export function downloadDoc(kbId: number, filename: string): void {
  const token = localStorage.getItem('token')
  // 拼接下载 URL,带 filename 查询参数
  const url = `/api/ai-tdc/rag/kb/${kbId}/doc/download?filename=${encodeURIComponent(filename)}`
  // 使用 fetch 携带 token,拿到 blob 后触发下载(避免暴露 token 在 URL)
  fetch(url, {
    method: 'GET',
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  })
    .then((res) => {
      if (!res.ok) throw new Error(`HTTP ${res.status}`)
      return res.blob()
    })
    .then((blob) => {
      // 下载文件名:保留原扩展名(若是 PDF/DOC 等无原文件,改用 .txt 避免误导)
      let downloadName = filename
      const lower = filename.toLowerCase()
      if (lower.endsWith('.pdf') || lower.endsWith('.doc') || lower.endsWith('.docx')) {
        const dotIdx = filename.lastIndexOf('.')
        downloadName = dotIdx > 0 ? filename.substring(0, dotIdx) + '.txt' : filename + '.txt'
      }
      const objectUrl = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = objectUrl
      a.download = downloadName
      document.body.appendChild(a)
      a.click()
      document.body.removeChild(a)
      URL.revokeObjectURL(objectUrl)
    })
    .catch((e) => {
      // 调用方应自行处理错误提示,这里只 throw
      throw e
    })
}

/**
 * 删除知识库中指定文件名的所有分块
 */
export async function deleteKbDoc(kbId: number, filename: string): Promise<any> {
  const res = await request.delete<any>(`/rag/kb/${kbId}/doc`, {
    params: { filename },
  })
  return res.data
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
