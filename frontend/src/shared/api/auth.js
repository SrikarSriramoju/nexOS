import { apiClient } from './client.js'

export const authApi = {
  async login(username, password) {
    const response = await apiClient.post('/api/auth/login', { username, password })
    return response.data
  },

  async logout() {
    const response = await apiClient.post('/api/auth/logout')
    return response.data
  },

  async refresh() {
    const response = await apiClient.post('/api/auth/refresh')
    return response.data
  },

  async me() {
    const response = await apiClient.get('/api/auth/me')
    return response.data
  },

  async setupStatus() {
    const response = await apiClient.get('/api/setup/status')
    return response.data
  },

  async initialize(setupData) {
    const response = await apiClient.post('/api/setup/initialize', setupData)
    return response.data
  },
}