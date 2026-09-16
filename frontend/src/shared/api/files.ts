import { apiClient } from './client'

export interface FileInfo {
  name: string
  relativePath: string
  isDirectory: boolean
  size: number
  lastModified: string
  extension: string
}

export interface StorageStats {
  totalBytes: number
  usedBytes: number
}

export const filesApi = {
  list: (params: { path?: string }) =>
    apiClient.get<FileInfo[]>(
      `/api/files${params.path ? `?path=${encodeURIComponent(params.path)}` : ''}`
    ),

  createFolder: (path: string) =>
    apiClient.post<FileInfo>('/api/files/folder', { path }),

  upload: ({ file, relativePath = '' }: { file: File; relativePath?: string }) => {
    const formData = new FormData()
    formData.append('file', file)
    formData.append('relativePath', relativePath)
    return apiClient.post<FileInfo>('/api/files/upload', formData)
  },

  download: (path: string) => `/api/files/download?path=${encodeURIComponent(path)}`,

  move: (body: { from: string; to: string }) =>
    apiClient.post<FileInfo>('/api/files/move', body),

  delete: (body: { path: string; recursive: boolean }) =>
    apiClient.delete<{ status: string; path: string }>('/api/files', body),

  stats: () => apiClient.get<StorageStats>('/api/files/stats'),
}
