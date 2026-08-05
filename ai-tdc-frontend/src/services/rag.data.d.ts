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
