import { apiClient } from './client'

export interface SystemInfo {
  hostname: string
  kernel: string
  os: string
  arch: string
  uptimeSeconds: number
}

export interface SystemStats {
  cpu: number
  memoryUsedBytes: number
  memoryTotalBytes: number
  storageUsedBytes: number
  storageTotalBytes: number
  networkRxBytes: number
  networkTxBytes: number
}

export interface StorageStats {
  totalBytes: number
  usedBytes: number
  freeBytes: number
}

export interface NetworkInterfaceInfo {
  name: string
  linkUp: boolean
  addresses: string[]
  rxBytes: number
  txBytes: number
}

export const systemApi = {
  info: () => apiClient.get<SystemInfo>('/api/system/info'),
  stats: () => apiClient.get<SystemStats>('/api/system/stats'),
  storage: () => apiClient.get<StorageStats>('/api/system/storage'),
  networkInterfaces: () => apiClient.get<NetworkInterfaceInfo[]>('/api/system/network/interfaces'),
}
