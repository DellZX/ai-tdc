import request from './request'
import type {
  McpToolRaw,
  MyApiInfo,
  MyApiInfoRaw,
  ToolDescription,
  ToolDescriptionRaw,
  ToolInfo,
} from './mcp.data'

/** 统一将 unknown 安全转为 string,缺失值返回空串 */
function toStr(value: unknown): string {
  return value == null ? '' : String(value)
}

export async function getMcpTools(): Promise<ToolInfo[]> {
  const res = await request.get<McpToolRaw[]>('/mcp/tools')
  return res.data.map((item) => ({
    name: toStr(item.name),
    description: toStr(item.description),
    // input_schema 与 inputSchema 二选一,优先 snake_case
    inputSchema: toStr(item.input_schema ?? item.inputSchema),
  }))
}

/**
 * 获取当前用户有权限访问的后端接口列表。
 * 后端根据登录人的 authorities 返回其可访问的 center-data 接口。
 */
export async function getMyApis(): Promise<MyApiInfo[]> {
  const res = await request.get<MyApiInfoRaw[]>('/capabilities/my-apis')
  return res.data.map((item) => ({
    id: item.id ?? 0,
    method: toStr(item.method),
    pattern: toStr(item.pattern),
    description: toStr(item.description),
    operations: item.operations ?? [],
  }))
}

/**
 * 获取当前用户的工具能力描述列表。
 * 包含工具名称、描述、使用示例等前端展示信息。
 */
export async function getMyTools(): Promise<ToolDescription[]> {
  const res = await request.get<ToolDescriptionRaw[]>('/capabilities/my-tools')
  return res.data.map((item) => ({
    toolName: toStr(item.toolName ?? item.tool_name),
    description: toStr(item.description),
    usageExample: toStr(item.usageExample ?? item.usage_example),
    method: toStr(item.method),
    pattern: toStr(item.pattern),
    category: toStr(item.category),
  }))
}
