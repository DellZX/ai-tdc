import request from './request'

export interface ToolInfo {
  name: string
  description: string
  input_schema: string
}

export async function getMcpTools(): Promise<ToolInfo[]> {
  const res = await request.get<ToolInfo[]>('/mcp/tools')
  return res.data
}
