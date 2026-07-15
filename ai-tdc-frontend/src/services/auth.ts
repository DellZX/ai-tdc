import request from './request'

/** 登录结果 */
export interface LoginResult {
  accessToken: string
}

/**
 * 本地密码登录（不再调用 center-data 邮箱验证码登录）。
 *
 * @param username 用户名，可以是完整邮箱（fanzongxuan@taihe.com）或仅前缀（fanzongxuan）
 * @param password 密码（开发环境固定为 REDACTED_LOCAL_PASSWORD）
 * @returns 登录结果，含 accessToken
 */
export async function login(username: string, password: string): Promise<LoginResult> {
  const res = await request.post('/auth/login', { username, password })
  return res.data as LoginResult
}
