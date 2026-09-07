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

export interface RagDocContent {
  filename: string
  content: string
  chunkCount: number
}

export interface CreateKbRequest {
  name: string
  description?: string
  scope?: string
  icon?: string
}

/**
 * 知识库原始响应(snake_case,后端 Jackson 序列化)。
 * 前端拦截器已统一转 camelCase,但此处保留两套字段名以兼容历史响应。
 */
export interface KbItemRaw {
  id: number
  name: string
  description?: string
  scope?: string
  owner_id?: number
  ownerId?: number
  icon?: string
  is_seed?: boolean | number
  isSeed?: boolean | number
  doc_count?: number
  docCount?: number
  created_at?: string
  createdAt?: string
}

/**
 * 知识库文档原始响应。
 */
export interface RagDocumentRaw {
  id?: number
  filename?: string
  name?: string
  size?: number
  updated_at?: string
  updatedAt?: string
  chunk_count?: number
  chunkCount?: number
  total_chars?: number
  totalChars?: number
}

/**
 * 后端统一响应外层包装。
 */
export interface RagApiResponse<T> {
  code: number
  data: T
  message?: string
}

/**
 * 文档内容原始响应。
 */
export interface RagDocContentRaw {
  filename?: string
  content?: string
  chunk_count?: number
  chunkCount?: number
}

/**
 * RAG 状态原始响应。
 */
export interface RagStatusRaw {
  document_count?: number
  documentCount?: number
  embedding_dimensions?: number
  embeddingDimensions?: number
  kb_count?: number
  kbCount?: number
}

/**
 * 示例预览原始响应。
 */
export interface RagExamplePreviewRaw {
  content?: string
  filename?: string
}

/**
 * RAG 对话请求体。
 * 注意：请求体统一用 camelCase（后端运行时按 camelCase 绑定）。
 * 后端 RagChatRequest 当前仅绑定 query，kbIds 暂不影响检索，仅作字段命名统一预留。
 */
export interface RagChatRequestBody {
  query: string
  kbIds?: number[]
}
