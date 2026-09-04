import request from './request'
import type {
  ColumnDef,
  DataPermissionItem,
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

/**
 * 在用户独立 schema 下创建数据表（表名以 user_ 开头）。
 */
export async function createTable(tableName: string, columns: ColumnDef[]): Promise<void> {
  const res = await request.post<WorkspaceActionResponse<unknown>>('/workspace/tables', {
    tableName,
    columns,
  })
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '建表失败')
  }
}

/**
 * 发起对原表的只读权限申请。
 * @returns status: 0待审批/1已通过/2已拒绝
 */
export async function applyDataPermission(
  tableName: string,
  purpose?: string,
): Promise<number> {
  const res = await request.post<WorkspaceActionResponse<{ status: number }>>(
    '/data-permissions',
    { tableName, purpose },
  )
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '申请失败')
  }
  return res.data.data.status
}

/**
 * 查询当前用户的数据权限申请列表。
 */
export async function listDataPermissions(): Promise<DataPermissionItem[]> {
  const res = await request.get<WorkspaceActionResponse<DataPermissionItem[]>>(
    '/data-permissions',
  )
  return res.data.data ?? []
}

/**
 * 撤销本人的待审批数据权限申请。
 */
export async function cancelDataPermission(id: number): Promise<void> {
  const res = await request.delete<WorkspaceActionResponse<unknown>>(`/data-permissions/${id}`)
  if (res.data.code !== 0) {
    throw new Error(res.data.message || '撤销失败')
  }
}
