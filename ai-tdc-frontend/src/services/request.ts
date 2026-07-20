import axios from 'axios'

/**
 * 将 snake_case 字符串转换为 camelCase。
 * 后端 Jackson 以 snake_case 序列化，前端统一在此转换为 camelCase。
 */
function toCamelCase(key: string): string {
  return key.replace(/_([a-z])/g, (_, letter) => letter.toUpperCase())
}

/**
 * 递归将对象的所有 key 从 snake_case 转换为 camelCase。
 * 数组元素、嵌套对象都会被处理；原始值原样返回。
 */
function toCamelCaseKeys<T>(data: T): T {
  if (Array.isArray(data)) {
    return data.map((item) => toCamelCaseKeys(item)) as unknown as T
  }
  if (data !== null && typeof data === 'object') {
    return Object.entries(data as Record<string, unknown>).reduce(
      (acc, [key, value]) => {
        acc[toCamelCase(key)] = toCamelCaseKeys(value)
        return acc
      },
      {} as Record<string, unknown>,
    ) as T
  }
  return data
}

const request = axios.create({
  baseURL: '/api',
  timeout: 30000,
  headers: {
    'Content-Type': 'application/json',
  },
})

// 请求拦截器：注入 Authorization header（从 localStorage 读取 token）
request.interceptors.request.use((config) => {
  const token = localStorage.getItem('token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// 响应拦截器：统一将 snake_case key 转为 camelCase，处理业务错误，401 跳转登录页
request.interceptors.response.use(
  (response) => {
    if (response.data !== undefined) {
      response.data = toCamelCaseKeys(response.data)
      const data = response.data
      if (data && typeof data === 'object' && 'code' in data && data.code !== undefined && data.code !== 0 && data.code !== 200) {
        const errorMsg = data.message || data.msg || '请求失败'
        return Promise.reject(new Error(errorMsg))
      }
    }
    return response
  },
  (error) => {
    // 401 未授权：清除 token 并跳转登录页（避免在登录页本身触发循环跳转）
    if (error.response?.status === 401 && !window.location.pathname.startsWith('/login')) {
      localStorage.removeItem('token')
      window.location.href = '/login'
    }
    const errorMsg = error.response?.data?.message || error.response?.data?.msg || error.message || '网络错误'
    return Promise.reject(new Error(errorMsg))
  },
)

/**
 * 获取鉴权请求头（供 fetch 等不走 axios 拦截器的场景使用）。
 * 从 localStorage 读取 token，拼装为 Bearer 头。
 */
export function getAuthHeaders(): Record<string, string> {
  const token = localStorage.getItem('token')
  const headers: Record<string, string> = { 'Content-Type': 'application/json' }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  return headers
}

export default request
