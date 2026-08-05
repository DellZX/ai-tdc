import request from './request'
import type { MyApiInfo, ToolDescription, ToolInfo } from './mcp.data'

export async function getMcpTools(): Promise<ToolInfo[]> {
  const res = await request.get<Array<Record<string, unknown>>>('/mcp/tools')
  return res.data.map((item) => ({
    name: String(item.name ?? ''),
    description: String(item.description ?? ''),
    inputSchema: String(item.input_schema ?? item.inputSchema ?? ''),
  }))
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
  const res = await request.get<Array<Record<string, unknown>>>('/capabilities/my-tools')
  return res.data.map((item) => ({
    toolName: String(item.toolName ?? item.tool_name ?? ''),
    description: String(item.description ?? ''),
    usageExample: String(item.usageExample ?? item.usage_example ?? ''),
    method: String(item.method ?? ''),
    pattern: String(item.pattern ?? ''),
    category: String(item.category ?? ''),
  }))
}
