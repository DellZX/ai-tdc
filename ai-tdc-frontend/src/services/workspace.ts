import request from './request'
import type {
  QueryResult,
  WorkspaceActionResponse,
  WorkspaceImportResult,
  WorkspaceInitResponse,
  WorkspaceTablesResponse,
} from './workspace.data'

export async function initWorkspace(): Promise<{ schema: string }> {
  const res = await request.post<WorkspaceInitResponse>('/workspace/init')
  return res.data.data
}

export async function listTables(): Promise<string[]> {
  const res = await request.get<WorkspaceTablesResponse>('/workspace/tables')
  return res.data.data.tables
}

export async function importTdc(
  tdcUrl: string,
  tableName: string,
): Promise<WorkspaceImportResult> {
  const res = await request.post<WorkspaceActionResponse<WorkspaceImportResult>>(
    '/workspace/import-tdc',
    { tdcUrl, tableName },
  )
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '导入失败')
  }
  return res.data.data
}

export async function executeQuery(sql: string): Promise<QueryResult> {
  const res = await request.post<WorkspaceActionResponse<QueryResult>>('/workspace/query', { sql })
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '查询失败')
  }
  return res.data.data
}

export async function aiQuery(question: string): Promise<QueryResult> {
  const res = await request.post<WorkspaceActionResponse<QueryResult>>(
    '/workspace/ai-query',
    { question },
  )
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '查询失败')
  }
  return res.data.data
}

export async function deleteTable(tableName: string): Promise<void> {
  // 表名可能含特殊字符(如点号、斜杠),必须 encodeURIComponent 防止路径注入与路由解析异常
  await request.delete(`/workspace/tables/${encodeURIComponent(tableName)}`)
}
