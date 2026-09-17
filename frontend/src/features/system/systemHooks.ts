import { useQuery } from '@tanstack/react-query'
import { systemApi } from '@/shared/api/system'

export function useSystemInfo() {
  return useQuery({ queryKey: ['system', 'info'], queryFn: systemApi.info })
}

export function useSystemStats() {
  return useQuery({ queryKey: ['system', 'stats'], queryFn: systemApi.stats, refetchInterval: 2000 })
}

export function useStorageStats() {
  return useQuery({ queryKey: ['system', 'storage'], queryFn: systemApi.storage, refetchInterval: 5000 })
}

export function useNetworkInterfaces() {
  return useQuery({ queryKey: ['system', 'network', 'interfaces'], queryFn: systemApi.networkInterfaces, refetchInterval: 3000 })
}
