import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { appsApi, type InstallOverrides } from './api'

/**
 * Fetches the full app catalog. Refetches every 5 min so the install screen
 * picks up new apps without a hard reload.
 */
export function useCatalog() {
  return useQuery({
    queryKey: ['apps', 'catalog'],
    queryFn: () => appsApi.getCatalog(),
    staleTime: 5 * 60 * 1000,
    refetchInterval: 5 * 60 * 1000,
  })
}

/** Fetches a single app's detail (entry + deployment definition). */
export function useAppDetail(id: string | null) {
  return useQuery({
    queryKey: ['apps', 'detail', id],
    queryFn: () => appsApi.getApp(id!),
    enabled: !!id,
    staleTime: 5 * 60 * 1000,
  })
}

/** Lists all installed apps. 5s poll so the UI reflects container state changes. */
export function useInstalledApps() {
  return useQuery({
    queryKey: ['apps', 'installed'],
    queryFn: () => appsApi.getInstalledApps(),
    refetchInterval: 5_000,
  })
}

/** Install an app — invalidates the installed list on success. */
export function useInstallApp() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (req: { appId: string; overrides?: InstallOverrides }) => appsApi.install(req),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['apps', 'installed'] })
      qc.invalidateQueries({ queryKey: ['docker', 'containers'] })
    },
  })
}

/** Uninstall an app — invalidates the installed list. */
export function useUninstallApp() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, removeVolumes }: { id: number; removeVolumes: boolean }) =>
      appsApi.uninstall(id, removeVolumes),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['apps', 'installed'] })
      qc.invalidateQueries({ queryKey: ['docker', 'containers'] })
    },
  })
}
