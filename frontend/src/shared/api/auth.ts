import { apiClient } from './client'
import type { User } from '@/stores/authStore'

export interface LoginResponse {
  id: number
  username: string
  role: string
  accessToken: string
}

export const authApi = {
  login: async (username: string, password: string): Promise<LoginResponse> => {
    const resp = await apiClient.post<LoginResponse>('/api/auth/login', { username, password })
    return resp
  },

  refresh: async (): Promise<string> => {
    const resp = await apiClient.post<{ accessToken: string }>('/api/auth/refresh')
    return resp.accessToken
  },

  logout: async (): Promise<void> => {
    await apiClient.post('/api/auth/logout')
  },

  me: async (): Promise<User> => {
    return apiClient.get<User>('/api/auth/me')
  },
}
