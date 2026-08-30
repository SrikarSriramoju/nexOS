import { apiClient } from '@/shared/api/client'

// ── Types ────────────────────────────────────────────────────────────────────

export interface CatalogEntry {
  id: string
  name: string
  description: string
  category: string
  icon: string
  version: string
  author: string
  website: string
}

export interface Docker {
  image: string
  tag: string
}

export interface PortMapping {
  container: number
  protocol: string
  suggestedHost: number
}

export interface VolumeMapping {
  name: string
  containerPath: string
  suggestedHostPath: string
}

export interface EnvVar {
  key: string
  default: string
  editable: boolean
}

export interface Requirements {
  architectures: string[]
  minRamMb: number | null
}

export interface AppDefinition {
  id: string
  docker: Docker
  ports: PortMapping[]
  volumes: VolumeMapping[]
  env: EnvVar[]
  requirements: Requirements
  privileged: boolean
}

export interface AppDetail {
  entry: CatalogEntry
  definition: AppDefinition | null
}

export interface InstalledApp {
  id: number
  appId: string
  appName: string
  containerId: string
  image: string
  createdAt: string
  config: string | null
}

export interface InstallOverrides {
  portOverrides?: Record<number, number>
  volumeOverrides?: Record<string, string>
  envOverrides?: Record<string, string>
}

export interface InstallRequest {
  appId: string
  overrides?: InstallOverrides
}

export interface InstallResult {
  id: number
  appId: string
  appName: string
  containerId: string
  state: string
}

// ── API client ────────────────────────────────────────────────────────────────

export const appsApi = {
  /** Fetch the full app catalog (cached, from registry or bundled fallback) */
  getCatalog: () => apiClient.get<CatalogEntry[]>('/api/apps'),

  /** Fetch a single app's detail (entry + definition) */
  getApp: (id: string) => apiClient.get<AppDetail>(`/api/apps/${id}`),

  /** Force a catalog refresh (admin) */
  refreshCatalog: () =>
    apiClient.post<{ status: string; count: number }>('/api/apps/refresh'),

  /** List all installed apps */
  getInstalledApps: () => apiClient.get<InstalledApp[]>('/api/apps/installed'),

  /** Install an app */
  install: (request: InstallRequest) =>
    apiClient.post<InstallResult>('/api/apps/install', request),

  /** Uninstall an installed app instance */
  uninstall: (id: number, removeVolumes = false) =>
    apiClient.post(`/api/apps/installed/${id}/uninstall?removeVolumes=${removeVolumes}`, {}),
}
