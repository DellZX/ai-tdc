/** AI 音乐工作流相关类型定义 */

export interface WorkflowNode {
  id: string
  type: string
  label: string
  config?: string | null
}

export interface WorkflowEdge {
  id: string
  source: string
  target: string
}

export interface WorkflowDefinition {
  name: string
  nodes: WorkflowNode[]
  edges: WorkflowEdge[]
}

export interface NodeLog {
  nodeId: string
  nodeType: string
  nodeLabel: string
  output?: string | null
  error?: string | null
}

export interface WorkflowRunSnapshot {
  runId?: string
  definition?: WorkflowDefinition
  logs: NodeLog[]
  state?: Record<string, unknown>
  finished?: boolean
  executedCount?: number
  totalNodes?: number
  currentNodeId?: string
}

export interface CreateRunParams {
  runId: string
  prompt: string
  lyrics?: string
  title?: string
  style?: string
  mode: 'auto' | 'custom'
}