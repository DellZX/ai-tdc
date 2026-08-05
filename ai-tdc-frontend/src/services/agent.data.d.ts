export interface AgentInfo {
  name: string
  displayName: string
  description: string
  endpoint: string
}

export interface WorkflowResult {
  query: string
  analysisResult: string
  strategyResult: string
}
