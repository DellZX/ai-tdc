import request from './request'

export interface ToolInfo {
  name: string
  description: string
  input_schema: string
}

export interface MyApiInfo {
  id: number
  method: string
  pattern: string
  description: string
  operations: string[]
}

export async function getMcpTools(): Promise<ToolInfo[]> {
  const res = await request.get<ToolInfo[]>('/mcp/tools')
  return res.data
}

/**
 * 获取当前用户有权限访问的后端接口列表。
 * 后端根据登录人的 authorities 返回其可访问的 center-data 接口。
 */
export async function getMyApis(): Promise<MyApiInfo[]> {
  const res = await request.get<MyApiInfo[]>('/capabilities/my-apis')
  return res.data
}
