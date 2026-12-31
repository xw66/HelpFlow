import axios from 'axios'

export const sessionKey = 'helpflow.session'
export const http = axios.create({ baseURL: '/api', timeout: 10_000 })
let onSessionExpired: () => void

export function setSessionExpiredHandler(handler: () => void) {
  onSessionExpired = handler
}

export function expireSession(token: string | null) {
  // A late response from a previous login must not clear the active session.
  if (token === sessionStorage.getItem(sessionKey)) onSessionExpired()
}

http.interceptors.request.use((config) => {
  const token = sessionStorage.getItem(sessionKey)
  if (token && config.url !== '/auth/login') {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(undefined, (error: unknown) => {
  if (axios.isAxiosError(error) && error.response?.status === 401 && error.config?.url !== '/auth/login') {
    const authorization = error.config?.headers.get('Authorization')
    expireSession(typeof authorization === 'string' ? authorization.slice('Bearer '.length) : null)
  }
  return Promise.reject(error)
})

export interface ApiResponse<T> {
  data: T
}

export function apiError(error: unknown): string {
  if (axios.isAxiosError<{ detail?: string }>(error)) {
    return error.response?.data?.detail ?? '请求失败，请稍后再试。'
  }
  return '操作失败，请稍后再试。'
}
