import { request } from '@umijs/max'

export interface ToolInfo {
  name: string
  description: string
  input_schema: string
}

export async function getMcpTools(): Promise<ToolInfo[]> {
  return request('/ai-tdc/mcp/tools')
}
