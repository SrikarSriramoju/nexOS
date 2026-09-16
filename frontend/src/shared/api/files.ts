import { apiClient } from './client'

// ── Types ────────────────────────────────────────────────────────────────────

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

// ── API client ────────────────────────────────────────────────────────────────

export const filesApi = {
  /** List entries in a directory (dirs first, alphabetical). */
  list: (params: { path?: string }) =>
    apiClient.get<FileInfo[]>(
      `/api/files${params.path ? `?path=${encodeURIComponent(params.path)}` : ''}`
    ),

  /** Create a directory and any non-existent parents. */
  createFolder: (path: string) =>
    apiClient.post<FileInfo>('/api/files/folder', { path }),

  /** Upload a file into a target directory. */
  upload: (file: File, relativePath = '') => {
    const formData = new FormData()
    formData.append('file', file)
    formData.append('relativePath', relativePath)
    return apiClient.post<FileInfo>('/api/files/upload', formData)
  },

  /** Download a file through the authenticated browser session. */
  download: (path: string) => `/api/files/download?path=${encodeURIComponent(path)}`,

  /** Rename / move a file or directory. */
  move: (body: { from: string; to: string }) =>
    apiClient.post<FileInfo>('/api/files/move', body),

  /** Delete a file or directory. */
  delete: (body: { path: string; recursive: boolean }) =>
    apiClient.delete<{ status: string; path: string }>('/api/files', body),

  /** Storage stats for the sandbox root. */
  stats: () => apiClient.get<StorageStats>('/api/files/stats'),
}
