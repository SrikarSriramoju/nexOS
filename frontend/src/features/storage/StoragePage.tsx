import { useQuery } from '@tanstack/react-query'
import { HardDrive } from 'lucide-react'
import { systemApi } from '@/shared/api/system'
import { FilesPage } from '@/features/files/FilesPage'

function formatBytes(bytes: number) {
  if (bytes < 0) return 'Unavailable'
  if (bytes === 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  const i = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1)
  return `${(bytes / 1024 ** i).toFixed(1)} ${units[i]}`
}

export function StoragePage() {
  const { data, isLoading, isError, refetch, isFetching } = useQuery({
    queryKey: ['system', 'storage'],
    queryFn: systemApi.storage,
    refetchInterval: 5000,
  })

  const percent = data?.totalBytes ? (data.usedBytes / data.totalBytes) * 100 : 0

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-3"><HardDrive className="w-6 h-6 text-nexos-accent" /><div><h1 className="text-2xl font-bold text-nexos-text-primary">Storage</h1><p className="text-sm text-nexos-text-secondary">Disk usage and sandboxed file storage</p></div></div>
        <button onClick={() => void refetch()} disabled={isFetching} className="text-sm text-nexos-text-secondary hover:text-nexos-text-primary disabled:opacity-50">{isFetching ? 'Refreshing…' : 'Refresh'}</button>
      </div>

      <section className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
        {isLoading ? <p className="text-sm text-nexos-text-secondary">Loading storage information…</p> : isError ? <p className="text-sm text-nexos-danger">Unable to read storage information.</p> : (
          <div className="space-y-4">
            <div className="flex items-end justify-between"><div><p className="text-sm text-nexos-text-secondary">Used</p><p className="text-3xl font-bold text-nexos-text-primary mt-1">{formatBytes(data?.usedBytes ?? -1)}</p></div><p className="text-sm text-nexos-text-secondary">{Math.round(percent)}%</p></div>
            <div className="h-3 rounded-full bg-nexos-base overflow-hidden"><div className="h-full bg-nexos-accent rounded-full" style={{ width: `${Math.max(0, Math.min(100, percent))}%` }} /></div>
            <div className="grid grid-cols-2 gap-4 text-sm"><div><p className="text-nexos-text-secondary">Total</p><p className="text-nexos-text-primary font-medium mt-1">{formatBytes(data?.totalBytes ?? -1)}</p></div><div><p className="text-nexos-text-secondary">Free</p><p className="text-nexos-text-primary font-medium mt-1">{formatBytes(data?.freeBytes ?? -1)}</p></div></div>
          </div>
        )}
      </section>

      <section className="bg-nexos-surface border border-nexos-border rounded-xl overflow-hidden">
        <div className="px-6 py-4 border-b border-nexos-border"><h2 className="font-semibold text-nexos-text-primary">Files</h2><p className="text-xs text-nexos-text-secondary mt-1">Browse the NexOS sandbox storage.</p></div>
        <div className="p-2"><FilesPage /></div>
      </section>
    </div>
  )
}
