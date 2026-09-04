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

/** 自建表列定义 */
export interface ColumnDef {
  name: string
  type: string
  length?: number
  notNull?: boolean
  primaryKey?: boolean
}

/** 数据权限申请记录（list 返回） */
export interface DataPermissionItem {
  id: number
  tableName: string
  purpose?: string
  status: number
  createdAt?: string
  repliedAt?: string
}
