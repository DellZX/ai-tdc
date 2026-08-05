export interface QueryResult {
  columns: string[]
  rows: Record<string, unknown>[]
  rowCount: number
  sql?: string
  error?: string
}

export interface WorkspaceInitResponse {
  code: number
  data: {
    schema: string
  }
}

export interface WorkspaceTablesResponse {
  code: number
  data: {
    tables: string[]
  }
}

export interface WorkspaceActionResponse<T> {
  code: number
  message?: string
  data: T
}

export interface WorkspaceImportResult {
  rowCount: number
  columns: string[]
}
