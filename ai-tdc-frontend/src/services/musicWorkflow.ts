import request from './request'
import type { CreateRunParams, WorkflowDefinition, WorkflowRunSnapshot } from './musicWorkflow.data'

/** 获取默认音乐生成流程定义 */
export async function getMusicWorkflowDefinition() {
  const res = await request.get('/music/workflow/definition')
  return res.data as WorkflowDefinition
}

/** 创建一次工作流运行实例 */
export async function createMusicWorkflowRun(params: CreateRunParams) {
  const res = await request.post('/music/workflow/runs', params)
  return res.data as WorkflowRunSnapshot
}

/** 单步执行：推进一个节点 */
export async function stepMusicWorkflow(runId: string) {
  const res = await request.post(`/music/workflow/runs/${runId}/step`)
  return res.data as WorkflowRunSnapshot
}

/** 一键全流程：跑完剩余节点 */
export async function runMusicWorkflow(runId: string) {
  const res = await request.post(`/music/workflow/runs/${runId}/run`)
  return res.data as WorkflowRunSnapshot
}

/** 查询运行快照 */
export async function getMusicWorkflowRun(runId: string) {
  const res = await request.get(`/music/workflow/runs/${runId}`)
  return res.data as WorkflowRunSnapshot
}