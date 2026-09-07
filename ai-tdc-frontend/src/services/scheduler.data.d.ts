/**
 * 定时任务相关类型定义。
 * 响应经 request.ts 统一由 snake_case 转为 camelCase，故字段使用 camelCase。
 */

/** 定时任务（列表项 / 创建结果） */
export interface ScheduledTaskItem {
  /** 任务ID */
  id: number
  /** 任务名称 */
  name: string
  /** 任务类型：crawl_save（抓取入库）等 */
  taskType: string
  /** cron 表达式（Spring 6 段） */
  cron: string
  /** 目标抓取 URL */
  targetUrl?: string
  /** 入库目标数据集ID */
  targetDatasetId?: number
  /** 备注 */
  remark?: string
  /** 状态：enabled / disabled */
  status: string
  /** 最近执行时间 */
  lastRunAt?: string
  /** 创建时间 */
  createdAt?: string
}

/** 创建定时任务请求体（POST 体用 camelCase，与后端实际绑定一致） */
export interface CreateScheduledTaskPayload {
  /** 任务名称（必填） */
  name: string
  /** cron 表达式（必填） */
  cron: string
  /** 目标抓取 URL */
  targetUrl?: string
  /** 入库目标数据集ID */
  targetDatasetId?: number
  /** 备注 */
  remark?: string
}