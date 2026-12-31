import { isAxiosError } from 'axios'
import { defineStore } from 'pinia'
import { shallowRef } from 'vue'
import { http, sessionKey, type ApiResponse } from '../api/http'
import type { Login, LoginResult, SessionUser } from '../api/identity'

export const useSession = defineStore('session', () => {
  const user = shallowRef<SessionUser>()

  function forget() {
    sessionStorage.removeItem(sessionKey)
    user.value = undefined
  }

  async function restore() {
    const token = sessionStorage.getItem(sessionKey)
    if (user.value || !token) return
    try {
      const response = await http.get<ApiResponse<SessionUser>>('/auth/me')
      if (token === sessionStorage.getItem(sessionKey)) user.value = response.data.data
    } catch (error) {
      if (!isAxiosError(error) || error.response?.status !== 401) throw error
    }
  }

  async function login(input: Login) {
    const response = await http.post<ApiResponse<LoginResult>>('/auth/login', input)
    sessionStorage.setItem(sessionKey, response.data.data.token)
    user.value = response.data.data.user
  }

  async function logout() {
    const token = sessionStorage.getItem(sessionKey)
    try {
      await http.post('/auth/logout')
    } catch (error) {
      if (!isAxiosError(error) || error.response?.status !== 401) throw error
      return false
    }
    if (token !== sessionStorage.getItem(sessionKey)) return false
    forget()
    return true
  }

  return { user, forget, restore, login, logout }
})
