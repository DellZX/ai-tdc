export interface ToolInfo {
  name: string
  description: string
  inputSchema: string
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

/**
 * /mcp/tools 原始响应项:后端可能返回 snake_case 或 camelCase。
 */
export interface McpToolRaw {
  name?: unknown
  description?: unknown
  input_schema?: unknown
  inputSchema?: unknown
}

/**
 * /capabilities/my-tools 原始响应项。
 */
export interface ToolDescriptionRaw {
  toolName?: unknown
  tool_name?: unknown
  description?: unknown
  usageExample?: unknown
  usage_example?: unknown
  method?: unknown
  pattern?: unknown
  category?: unknown
}

/**
 * /capabilities/my-apis 原始响应项(与 MyApiInfo 字段一致)。
 */
export interface MyApiInfoRaw {
  id?: number
  method?: string
  pattern?: string
  description?: string
  operations?: string[]
}
