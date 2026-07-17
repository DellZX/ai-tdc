import request from './request'

/** 登录结果 */
export interface LoginResult {
  accessToken: string
}

/**
 * 发送邮箱验证码（代理 TDC 接口）。
 *
 * @param email 邮箱地址
 */
export async function sendCaptcha(email: string): Promise<void> {
  await request.post('/auth/send-captcha', { email })
}

/**
 * 邮箱验证码登录（代理 TDC 登录接口）。
 *
 * @param email 邮箱地址
 * @param captcha 验证码
 * @returns 登录结果，含 accessToken
 */
export async function login(email: string, captcha: string): Promise<LoginResult> {
  const res = await request.post('/auth/login', { email, captcha })
  return res.data as LoginResult
}

/**
 * 本地密码登录（无需验证码）。
 *
 * @param email 邮箱地址（可省略 @taihe.com）
 * @param password 密码
 * @returns 登录结果，含 accessToken
 */
export async function localLogin(email: string, password: string): Promise<LoginResult> {
  const res = await request.post('/auth/local-login', { email, password })
  return res.data as LoginResult
}
