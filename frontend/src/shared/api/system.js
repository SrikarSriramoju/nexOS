import { apiClient } from './client.js'

export const systemApi = {
  async getInfo() {
    const response = await apiClient.get('/api/system/info')
    return response.data
  },

  async getStorage() {
    const response = await apiClient.get('/api/system/storage')
    return response.data
  },

  async getNetwork() {
    const response = await apiClient.get('/api/system/network')
    return response.data
  },
}