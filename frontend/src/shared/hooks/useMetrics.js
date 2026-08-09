import { useState, useEffect } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useWebSocket } from './useWebSocket.js'
import { systemApi } from '../api/system.js'

// Mock data for initial load / when WebSocket not connected
const getMockMetrics = () => ({
  timestamp: Date.now(),
  cpu: { usagePercent: 0 },
  memory: { totalBytes: 0, usedBytes: 0, availableBytes: 0, usagePercent: 0 },
  storage: { path: '/DATA', totalBytes: 0, usedBytes: 0, availableBytes: 0, usagePercent: 0 },
  network: { downloadBytesPerSecond: 0, uploadBytesPerSecond: 0 },
  system: { uptimeSeconds: 0 },
})

export function useMetrics() {
  const queryClient = useQueryClient()
  const [metrics, setMetrics] = useState(getMockMetrics())
  const [history, setHistory] = useState({
    cpu: [],
    memory: [],
    networkDownload: [],
    networkUpload: [],
  })

  // Initial fetch via REST
  const { data: initialMetrics, isLoading, error } = useQuery({
    queryKey: ['metrics', 'initial'],
    queryFn: () => systemApi.getMetrics?.() || Promise.resolve(getMockMetrics()),
    staleTime: 1000 * 60, // 1 minute
  })

  // WebSocket for live updates
  const { status, send } = useWebSocket('/ws/metrics', {
    onMessage: (data) => {
      setMetrics(data)
      // Update React Query cache for components using useQuery
      queryClient.setQueryData(['metrics', 'live'], data)

      // Maintain history for sparklines (last 60 points)
      setHistory(prev => ({
        cpu: [...prev.cpu.slice(-59), data.cpu?.usagePercent || 0],
        memory: [...prev.memory.slice(-59), data.memory?.usagePercent || 0],
        networkDownload: [...prev.networkDownload.slice(-59), (data.network?.downloadBytesPerSecond || 0) / 1024 / 1024],
        networkUpload: [...prev.networkUpload.slice(-59), (data.network?.uploadBytesPerSecond || 0) / 1024 / 1024],
      }))
    },
    onOpen: () => {
      // Request initial data on connect
      send({ type: 'subscribe' })
    },
    reconnect: true,
  })

  // Merge initial and live metrics
  const mergedMetrics = initialMetrics || metrics

  return {
    metrics: mergedMetrics,
    history,
    isLoading: isLoading && !initialMetrics,
    error,
    wsStatus: status,
  }
}

export function useSystemInfo() {
  return useQuery({
    queryKey: ['system', 'info'],
    queryFn: systemApi.getInfo,
    staleTime: 1000 * 60 * 60, // 1 hour - system info rarely changes
  })
}

// Helper for formatting bytes
export function formatBytes(bytes) {
  if (bytes === 0) return '0 B'
  const k = 1024
  const sizes = ['B', 'KB', 'MB', 'GB', 'TB', 'PB']
  const i = Math.floor(Math.log(bytes) / Math.log(k))
  return `${parseFloat((bytes / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`
}

export function formatUptime(seconds) {
  const days = Math.floor(seconds / 86400)
  const hours = Math.floor((seconds % 86400) / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  if (days > 0) return `${days}d ${hours}h ${minutes}m`
  if (hours > 0) return `${hours}h ${minutes}m`
  return `${minutes}m`
}