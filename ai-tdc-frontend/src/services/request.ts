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

// 响应拦截器：统一将 snake_case key 转为 camelCase
request.interceptors.response.use(
  (response) => {
    if (response.data !== undefined) {
      response.data = toCamelCaseKeys(response.data)
    }
    return response
  },
  (error) => Promise.reject(error),
)

export default request
