import { apiClient } from './client'

export interface SystemInfo {
  hostname: string
  kernel: string
  os: string
  arch: string
  uptimeSeconds: number
}

export interface SystemStats {
  cpu: number                    // 0..1 fraction
  memoryUsedBytes: number
  memoryTotalBytes: number
  storageUsedBytes: number
  storageTotalBytes: number
  networkRxBytes: number
  networkTxBytes: number
}

export const systemApi = {
  info:  () => apiClient.get<SystemInfo>('/api/system/info'),
  stats: () => apiClient.get<SystemStats>('/api/system/stats'),
}
