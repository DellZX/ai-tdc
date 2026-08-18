/**
 * 统一的错误信息提取工具。
 *
 * 使用场景:在 `catch (e: unknown)` 块中,安全地从 Error / axios error / antd 表单校验
 * 等多种异常形态中提取人类可读的错误消息。
 *
 * 设计目标:
 *  - 全程基于 `unknown` 类型,不引入 `any`,避免破坏严格类型检查。
 *  - 对 axios 风格的 `{ response: { data: { message } } }` 做类型守卫,不依赖 axios 类型。
 *  - 对 antd 表单校验失败(`errorFields`)返回哨兵字符串,让调用方按需判别。
 */

/** antd Form.validateFields 校验失败时的 sentinel 返回值 */
export const FORM_VALIDATION_ERROR = '__FORM_VALIDATION_ERROR__'

/**
 * 从任意 unknown 异常中提取可读错误消息。
 *
 * 优先级:
 *  1. axios 风格 `e.response.data.message` / `e.response.data.msg`
 *  2. antd 表单校验失败特征 `errorFields`
 *  3. 原生 `Error.message`
 *  4. 兜底返回 `fallback`
 */
export function getErrorMessage(e: unknown, fallback = '操作失败'): string {
  if (!e) return fallback

  if (typeof e === 'string') return e

  if (e instanceof Error) return e.message || fallback

  if (typeof e === 'object') {
    // antd 表单校验失败的特征字段:此时不直接返回错误消息,而是返回哨兵值,
    // 让调用方自行决定是否吞掉(antd 会自动渲染错误提示)。
    if ('errorFields' in e) return FORM_VALIDATION_ERROR

    // axios 风格的异常:{ response: { data: { message | msg } } }
    if ('response' in e) {
      const resp = (e as { response?: { data?: { message?: string; msg?: string } } }).response
      if (resp?.data) {
        if (resp.data.message) return resp.data.message
        if (resp.data.msg) return resp.data.msg
      }
    }
  }

  return fallback
}
