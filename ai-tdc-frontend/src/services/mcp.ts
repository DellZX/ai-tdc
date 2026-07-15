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

export interface ToolDescription {
  toolName: string
  description: string
  usageExample: string
  method: string
  pattern: string
  category: string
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

/**
 * 获取当前用户的工具能力描述列表。
 * 包含工具名称、描述、使用示例等前端展示信息。
 */
export async function getMyTools(): Promise<ToolDescription[]> {
  const res = await request.get<ToolDescription[]>('/capabilities/my-tools')
  return res.data
}
