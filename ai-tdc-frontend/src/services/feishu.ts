import request from './request'
import type { FeishuNotifyResult } from './feishu.data'

/**
 * 发送飞书通知到默认通知邮箱 (feishu.notify-email)。
 * 用于 Skill 任务结果推送等场景。
 */
export async function sendFeishuNotification(text: string): Promise<FeishuNotifyResult> {
  const res = await request.post<FeishuNotifyResult>('/feishu/notify', { text })
  return {
    ...res.data,
    messageId: res.data.message_id ?? res.data.messageId,
  }
}

/**
 * 发送飞书消息到指定接收者。
 *
 * 注意：请求体统一用 camelCase。后端 SendMessageRequest 字段为
 * receiveIdType/receiveId，运行时按 camelCase 绑定（@JsonNaming 不生效），
 * 传 snake_case 会导致字段为 null 触发校验 400。
 *
 * @param receiveIdType 接收者 ID 类型: open_id / user_id / email
 * @param receiveId     接收者 ID
 * @param text          文本内容
 */
export async function sendFeishuMessage(
  receiveIdType: string,
  receiveId: string,
  text: string,
): Promise<FeishuNotifyResult> {
  const res = await request.post<FeishuNotifyResult>('/feishu/send', {
    receiveIdType,
    receiveId,
    text,
  })
  return {
    ...res.data,
    messageId: res.data.message_id ?? res.data.messageId,
  }
}
