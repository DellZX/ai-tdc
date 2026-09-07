import request from './request'
import type { CreateScheduledTaskPayload, ScheduledTaskItem } from './scheduler.data'

/** 查询当前用户的定时任务列表 */
export async function listTasks(): Promise<ScheduledTaskItem[]> {
  const res = await request.get<ScheduledTaskItem[]>('/scheduler/tasks')
  return res.data
}

/** 新建定时任务（crawl_save） */
// 注意：请求体用 camelCase。后端实际运行时忽略 @JsonNaming(SnakeCaseStrategy)，按 Java 字段名(camelCase)绑定，
// 若传 snake_case 会导致 targetUrl/targetDatasetId 为 null（已实测验证）。
export async function createTask(payload: CreateScheduledTaskPayload): Promise<ScheduledTaskItem> {
  const res = await request.post<ScheduledTaskItem>('/scheduler/tasks', {
    name: payload.name,
    cron: payload.cron,
    targetUrl: payload.targetUrl,
    targetDatasetId: payload.targetDatasetId,
    remark: payload.remark,
  })
  return res.data
}

/** 启用指定定时任务 */
export async function enableTask(id: number): Promise<void> {
  await request.post(`/scheduler/tasks/${id}/enable`)
}

/** 停用指定定时任务 */
export async function disableTask(id: number): Promise<void> {
  await request.post(`/scheduler/tasks/${id}/disable`)
}

/** 删除指定定时任务（逻辑删除） */
export async function deleteTask(id: number): Promise<void> {
  await request.delete(`/scheduler/tasks/${id}`)
}