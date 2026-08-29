import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { dockerApi } from './api'

/** Polls Docker availability. Refetches every 10s so the UI recovers when Docker comes online. */
export function useDockerStatus() {
  return useQuery({
    queryKey: ['docker', 'status'],
    queryFn: () => dockerApi.status(),
    refetchInterval: 10_000,
    retry: false,
  })
}

/** Polls the container list. 5s interval is a good balance for a "power user" screen. */
export function useContainers(showAll = false) {
  return useQuery({
    queryKey: ['docker', 'containers', showAll],
    queryFn: () => dockerApi.listContainers(showAll),
    refetchInterval: 5_000,
    retry: false,
  })
}

function invalidateContainers(qc: ReturnType<typeof useQueryClient>) {
  return () => qc.invalidateQueries({ queryKey: ['docker', 'containers'] })
}

export function useStartContainer() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: dockerApi.start,
    onSuccess: invalidateContainers(qc),
  })
}

export function useStopContainer() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: dockerApi.stop,
    onSuccess: invalidateContainers(qc),
  })
}

export function useRestartContainer() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: dockerApi.restart,
    onSuccess: invalidateContainers(qc),
  })
}

export function useContainerLogs(id: string | null, tail = 100) {
  return useQuery({
    queryKey: ['docker', 'logs', id, tail],
    queryFn: () => dockerApi.logs(id!, tail),
    enabled: !!id,
    staleTime: 30_000,
  })
}
