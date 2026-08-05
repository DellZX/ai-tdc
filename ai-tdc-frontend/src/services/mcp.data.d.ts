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
