import { apiClient } from '@/shared/api/client'

export interface ContainerDto {
  id: string
  names: string[]
  image: string
  status: string
  state: string
  created: number
  ports: string[]
}

export interface DockerStatus {
  available: boolean
  message: string
}

export interface ContainerLogs {
  id: string
  tail: number
  logs: string
}

export const dockerApi = {
  status: () => apiClient.get<DockerStatus>('/api/docker/status'),

  listContainers: (all = false) =>
    apiClient.get<ContainerDto[]>(`/api/docker/containers?all=${all}`),

  start: (id: string) => apiClient.post<{ id: string; state: string }>(`/api/docker/containers/${id}/start`),

  stop: (id: string) => apiClient.post<{ id: string; state: string }>(`/api/docker/containers/${id}/stop`),

  restart: (id: string) => apiClient.post<{ id: string; state: string }>(`/api/docker/containers/${id}/restart`),

  logs: (id: string, tail = 100) =>
    apiClient.get<ContainerLogs>(`/api/docker/containers/${id}/logs?tail=${tail}`),
}
