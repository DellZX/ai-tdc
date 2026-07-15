import request from './request'

/** 登录结果 */
export interface LoginResult {
  accessToken: string
}

/**
 * 发送邮箱验证码。代理调用 ai-tdc 后端 /ai-tdc/auth/send-captcha。
 *
 * @param email 完整邮箱地址
 */
export async function sendCaptcha(email: string): Promise<void> {
  await request.post('/auth/send-captcha', { email })
}

/**
 * 邮箱验证码登录。代理调用 ai-tdc 后端 /ai-tdc/auth/login。
 *
 * @param email 完整邮箱地址
 * @param captcha 验证码
 * @returns 登录结果，含 accessToken
 */
export async function login(email: string, captcha: string): Promise<LoginResult> {
  const res = await request.post('/auth/login', { email, captcha })
  return res.data as LoginResult
}
