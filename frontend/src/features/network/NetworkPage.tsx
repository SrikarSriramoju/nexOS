import { useQuery } from '@tanstack/react-query'
import { Activity, Network as NetworkIcon, RefreshCw } from 'lucide-react'
import { systemApi } from '@/shared/api/system'

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let value = bytes
  let unit = -1
  do { value /= 1024; unit++ } while (value >= 1024 && unit < units.length - 1)
  return `${value.toFixed(1)} ${units[unit]}`
}

export function NetworkPage() {
  const { data, isLoading, isError, refetch, isFetching } = useQuery({
    queryKey: ['system', 'network', 'interfaces'],
    queryFn: systemApi.networkInterfaces,
    refetchInterval: 3000,
  })

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-3"><NetworkIcon className="w-6 h-6 text-nexos-accent" /><div><h1 className="text-2xl font-bold text-nexos-text-primary">Network</h1><p className="text-sm text-nexos-text-secondary">Network interfaces and link statistics</p></div></div>
        <button onClick={() => void refetch()} disabled={isFetching} className="flex items-center gap-2 text-sm text-nexos-text-secondary hover:text-nexos-text-primary disabled:opacity-50"><RefreshCw className={`w-4 h-4 ${isFetching ? 'animate-spin' : ''}`} /> Refresh</button>
      </div>

      {isLoading ? <Loading /> : isError ? <ErrorPanel /> : data?.length === 0 ? <Empty /> : (
        <div className="overflow-x-auto rounded-xl border border-nexos-border bg-nexos-surface">
          <table className="w-full text-sm"><thead><tr className="border-b border-nexos-border text-left text-nexos-text-secondary"><th className="px-5 py-4 font-medium">Interface</th><th className="px-5 py-4 font-medium">Status</th><th className="px-5 py-4 font-medium">Addresses</th><th className="px-5 py-4 font-medium">Received</th><th className="px-5 py-4 font-medium">Transmitted</th></tr></thead><tbody>
            {data?.map((item) => <tr key={item.name} className="border-b border-nexos-border/50 last:border-0"><td className="px-5 py-4 font-semibold text-nexos-text-primary">{item.name}</td><td className="px-5 py-4"><span className={`inline-flex items-center gap-2 ${item.linkUp ? 'text-nexos-success' : 'text-nexos-text-secondary'}`}><span className="w-2 h-2 rounded-full bg-current" />{item.linkUp ? 'Up' : 'Down'}</span></td><td className="px-5 py-4 text-nexos-text-secondary"><div className="space-y-1">{item.addresses.length ? item.addresses.map((address) => <div key={address} className="font-mono text-xs">{address}</div>) : <span>—</span>}</div></td><td className="px-5 py-4 text-nexos-text-primary">{formatBytes(item.rxBytes)}</td><td className="px-5 py-4 text-nexos-text-primary">{formatBytes(item.txBytes)}</td></tr>)}
          </tbody></table>
        </div>
      )}

      <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5 flex gap-3"><Activity className="w-5 h-5 text-nexos-accent mt-0.5" /><div><p className="text-sm font-medium text-nexos-text-primary">Read-only network view</p><p className="text-xs text-nexos-text-secondary mt-1">Phase 4 exposes interface state and counters only. Network configuration changes remain behind the privileged nexos-agent boundary planned for later phases.</p></div></div>
    </div>
  )
}

function Loading() { return <div className="bg-nexos-surface border border-nexos-border rounded-xl p-10 text-center text-sm text-nexos-text-secondary">Loading network interfaces…</div> }
function ErrorPanel() { return <div className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-10 text-center"><p className="font-medium text-nexos-text-primary">Unable to load network interfaces</p><p className="text-sm text-nexos-text-secondary mt-1">Check that the Linux network information is accessible.</p></div> }
function Empty() { return <div className="bg-nexos-surface border border-nexos-border rounded-xl p-10 text-center text-sm text-nexos-text-secondary">No network interfaces were found.</div> }
