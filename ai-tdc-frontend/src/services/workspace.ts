import request from './request'

export interface QueryResult {
  columns: string[]
  rows: Record<string, any>[]
  rowCount: number
  sql?: string
  error?: string
}

export async function initWorkspace(): Promise<{ schema: string }> {
  const res = await request.post<{ code: number; data: { schema: string } }>('/workspace/init')
  return res.data.data
}

export async function listTables(): Promise<string[]> {
  const res = await request.get<{ code: number; data: { tables: string[] } }>('/workspace/tables')
  return res.data.data.tables
}

export async function importTdc(tdcUrl: string, tableName: string): Promise<{ rowCount: number; columns: string[] }> {
  const res = await request.post<{ code: number; message?: string; data: any }>('/workspace/import-tdc', { tdcUrl, tableName })
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '导入失败')
  }
  return res.data.data
}

export async function executeQuery(sql: string): Promise<QueryResult> {
  const res = await request.post<{ code: number; message?: string; data: QueryResult }>('/workspace/query', { sql })
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '查询失败')
  }
  return res.data.data
}

export async function aiQuery(question: string): Promise<QueryResult> {
  const res = await request.post<{ code: number; message?: string; data: QueryResult }>('/workspace/ai-query', { question })
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '查询失败')
  }
  return res.data.data
}

export async function deleteTable(tableName: string): Promise<void> {
  await request.delete(`/workspace/tables/${tableName}`)
}
