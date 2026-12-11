import axios from 'axios'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'

const request = axios.create({
  baseURL: '/api',
  timeout: 60000,
})

request.interceptors.request.use((config) => {
  const userStore = useUserStore()
  if (userStore.token) {
    config.headers.Authorization = `Bearer ${userStore.token}`
  }
  return config
})

request.interceptors.response.use(
  (response) => {
    const body = response.data
    // 下载类接口（CSV 模板/导出）返回 Blob，没有统一响应包装，直接交给调用方
    if (body instanceof Blob) {
      return body
    }
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 200) {
        return body.data
      }
      ElMessage.error(body.message || '请求失败')
      return Promise.reject(new Error(body.message || '请求失败'))
    }
    return body
  },
  async (error) => {
    const status = error.response?.status
    let message = error.response?.data?.message
    // 下载接口出错时后端仍返回 JSON，但 responseType=blob 会把它包成 Blob，
    // 必须读出来才能弹出「超过 1000 行」这类具体提示
    const errorData = error.response?.data
    if (errorData instanceof Blob) {
      try {
        message = JSON.parse(await errorData.text())?.message || message
      } catch {
        message = undefined
      }
    }
    if (status === 401) {
      const userStore = useUserStore()
      userStore.clear()
      ElMessage.error(message || '登录已过期，请重新登录')
      window.location.href = '/login'
    } else {
      ElMessage.error(message || '网络异常，请稍后重试')
    }
    return Promise.reject(error)
  },
)

export default request
