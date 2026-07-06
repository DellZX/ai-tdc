import request from './request'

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

export async function getAgents() {
  const res = await request.get('/agent/agents')
  return res.data as AgentInfo[]
}

export async function runWorkflow(data: {
  query: string
  workflowType?: string
}) {
  const res = await request.post('/agent/workflow/run', data)
  return res.data as WorkflowResult
}

export async function* streamDataAnalysis(
  query: string,
  analysisType?: string,
): AsyncGenerator<string> {
  const response = await fetch('/api/agent/data-analysis', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ query, analysis_type: analysisType }),
  })
  if (!response.ok) throw new Error(`HTTP ${response.status}`)
  const reader = response.body?.getReader()
  if (!reader) return
  const decoder = new TextDecoder()
  let buffer = ''
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() || ''
    for (const line of lines) {
      if (line.startsWith('data:')) {
        const data = line.slice(5)
        if (data === '[DONE]') return
        yield data
      }
    }
  }
}
