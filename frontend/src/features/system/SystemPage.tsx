import { useQuery } from '@tanstack/react-query'
import { Activity, Cpu, HardDrive, MemoryStick, Server, Thermometer, Zap } from 'lucide-react'
import { systemApi } from '@/shared/api/system'

function formatBytes(bytes: number | null | undefined) {
  if (bytes == null || bytes < 0) return 'Unavailable'
  if (bytes === 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  const i = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1)
  return `${(bytes / 1024 ** i).toFixed(1)} ${units[i]}`
}

function formatUptime(seconds: number) {
  const days = Math.floor(seconds / 86400)
  const hours = Math.floor((seconds % 86400) / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  return `${days}d ${hours}h ${minutes}m`
}

function MetricCard({ icon: Icon, label, value, detail }: { icon: typeof Cpu; label: string; value: string; detail?: string }) {
  return (
    <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5">
      <div className="flex items-center gap-3 mb-4">
        <div className="p-2 rounded-lg bg-nexos-accent/10 text-nexos-accent"><Icon className="w-5 h-5" /></div>
        <span className="text-sm text-nexos-text-secondary">{label}</span>
      </div>
      <p className="text-2xl font-bold text-nexos-text-primary">{value}</p>
      {detail && <p className="text-xs text-nexos-text-secondary mt-1">{detail}</p>}
    </div>
  )
}

export function SystemPage() {
  const info = useQuery({ queryKey: ['system', 'info'], queryFn: systemApi.info })
  const stats = useQuery({ queryKey: ['system', 'stats'], queryFn: systemApi.stats, refetchInterval: 2000 })
  const hardware = useQuery({ queryKey: ['system', 'hardware'], queryFn: systemApi.hardware, refetchInterval: 2000 })

  const data = stats.data
  const memoryPercent = data?.memoryTotalBytes ? (data.memoryUsedBytes / data.memoryTotalBytes) * 100 : 0
  const storagePercent = data?.storageTotalBytes ? (data.storageUsedBytes / data.storageTotalBytes) * 100 : 0

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-3"><Server className="w-6 h-6 text-nexos-accent" /><div><h1 className="text-2xl font-bold text-nexos-text-primary">System</h1><p className="text-sm text-nexos-text-secondary">Live host information, resource usage and hardware telemetry</p></div></div>

      {info.isError || stats.isError ? <ErrorPanel /> : (
        <>
          <section className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            <MetricCard icon={Server} label="Hostname" value={info.data?.hostname ?? 'Loading…'} />
            <MetricCard icon={Server} label="Operating System" value={info.data?.os ?? 'Loading…'} detail={info.data?.arch} />
            <MetricCard icon={Activity} label="Kernel" value={info.data?.kernel?.split(' ')[0] === 'Linux' ? info.data.kernel.split(' ')[2] ?? info.data.kernel : info.data?.kernel ?? 'Loading…'} />
            <MetricCard icon={Activity} label="Uptime" value={info.data ? formatUptime(info.data.uptimeSeconds) : 'Loading…'} />
          </section>

          <section className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            <ResourceCard icon={Cpu} label="CPU" value={data ? `${Math.round(data.cpu * 100)}%` : 'Loading…'} percent={data ? data.cpu * 100 : 0} />
            <ResourceCard icon={MemoryStick} label="Memory" value={data ? `${Math.round(memoryPercent)}%` : 'Loading…'} detail={data ? `${formatBytes(data.memoryUsedBytes)} / ${formatBytes(data.memoryTotalBytes)}` : undefined} percent={memoryPercent} />
            <ResourceCard icon={HardDrive} label="Storage" value={data ? `${Math.round(storagePercent)}%` : 'Loading…'} detail={data ? `${formatBytes(data.storageUsedBytes)} / ${formatBytes(data.storageTotalBytes)}` : undefined} percent={storagePercent} />
            <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5">
              <div className="flex items-center gap-3 mb-4"><Activity className="w-5 h-5 text-nexos-accent" /><span className="text-sm text-nexos-text-secondary">Network totals</span></div>
              <div className="grid grid-cols-2 gap-4"><div><p className="text-xs text-nexos-text-secondary">Received</p><p className="text-lg font-semibold text-nexos-text-primary mt-1">{data ? formatBytes(data.networkRxBytes) : 'Loading…'}</p></div><div><p className="text-xs text-nexos-text-secondary">Transmitted</p><p className="text-lg font-semibold text-nexos-text-primary mt-1">{data ? formatBytes(data.networkTxBytes) : 'Loading…'}</p></div></div>
            </div>
          </section>

          <HardwareSection hardware={hardware.data} isLoading={hardware.isLoading} isError={hardware.isError} />
        </>
      )}
    </div>
  )
}

function HardwareSection({ hardware, isLoading, isError }: { hardware: ReturnType<typeof useQuery<Awaited<ReturnType<typeof systemApi.hardware>>>>['data']; isLoading: boolean; isError: boolean }) {
  if (isLoading) return <section className="bg-nexos-surface border border-nexos-border rounded-xl p-6 text-sm text-nexos-text-secondary">Loading hardware telemetry…</section>
  if (isError || !hardware) return <section className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-6 text-sm text-nexos-danger">Hardware telemetry is unavailable on this host.</section>

  return (
    <>
      <section className="space-y-4">
        <div className="flex items-center justify-between"><div><h2 className="text-lg font-semibold text-nexos-text-primary">GPU Telemetry</h2><p className="text-xs text-nexos-text-secondary mt-1">Integrated and dedicated GPU metrics when exposed by Linux drivers.</p></div></div>
        {hardware.gpus.length === 0 ? <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6 text-sm text-nexos-text-secondary">No GPU telemetry source was detected.</div> : <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">{hardware.gpus.map((gpu) => <GpuCard key={gpu.id} gpu={gpu} />)}</div>}
      </section>

      <section className="bg-nexos-surface border border-nexos-border rounded-xl p-5">
        <div className="flex items-center gap-3"><Zap className="w-5 h-5 text-nexos-accent" /><div><p className="text-sm font-medium text-nexos-text-primary">System Power</p><p className="text-xs text-nexos-text-secondary mt-1">{hardware.systemPower.source === 'battery' || hardware.systemPower.source === 'battery-derived' ? 'Battery charge/discharge power, not wall power.' : 'No system-level power sensor is exposed.'}</p></div></div>
        <p className="text-2xl font-bold text-nexos-text-primary mt-3">{hardware.systemPower.watts == null ? 'Unavailable' : `${hardware.systemPower.watts.toFixed(1)} W`}</p>
      </section>
    </>
  )
}

function GpuCard({ gpu }: { gpu: Awaited<ReturnType<typeof systemApi.hardware>>['gpus'][number] }) {
  const vramPercent = gpu.vramTotalBytes ? (gpu.vramUsedBytes ?? 0) / gpu.vramTotalBytes * 100 : null
  return (
    <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5 space-y-5">
      <div className="flex items-start justify-between gap-4"><div><p className="text-xs uppercase tracking-wide text-nexos-text-secondary">{gpu.type}</p><h3 className="font-semibold text-nexos-text-primary mt-1">{gpu.name}</h3><p className="text-xs text-nexos-text-secondary mt-1">{gpu.vendor} · {gpu.driver || 'driver unavailable'}</p></div><Cpu className="w-5 h-5 text-nexos-accent" /></div>
      <div className="grid grid-cols-2 gap-4"><Telemetry label="Utilization" value={gpu.utilizationPercent == null ? 'Unavailable' : `${gpu.utilizationPercent.toFixed(0)}%`} /><Telemetry label="Temperature" value={gpu.temperatureC == null ? 'Unavailable' : `${gpu.temperatureC.toFixed(1)} °C`} icon={<Thermometer className="w-4 h-4" />} /><Telemetry label="Power" value={gpu.powerWatts == null ? 'Unavailable' : `${gpu.powerWatts.toFixed(1)} W`} icon={<Zap className="w-4 h-4" />} /><Telemetry label="VRAM" value={gpu.vramUsedBytes == null || gpu.vramTotalBytes == null ? 'Unavailable' : `${formatBytes(gpu.vramUsedBytes)} / ${formatBytes(gpu.vramTotalBytes)}`} /></div>
      {vramPercent != null && <div><div className="flex justify-between text-xs text-nexos-text-secondary mb-1"><span>VRAM usage</span><span>{vramPercent.toFixed(0)}%</span></div><div className="h-2 rounded-full bg-nexos-base overflow-hidden"><div className="h-full bg-nexos-accent rounded-full" style={{ width: `${Math.max(0, Math.min(100, vramPercent))}%` }} /></div></div>}
      {gpu.powerLimitWatts != null && <p className="text-xs text-nexos-text-secondary">Power limit: {gpu.powerLimitWatts.toFixed(1)} W</p>}
    </div>
  )
}

function Telemetry({ label, value, icon }: { label: string; value: string; icon?: React.ReactNode }) {
  return <div><p className="text-xs text-nexos-text-secondary flex items-center gap-1">{icon}{label}</p><p className="text-lg font-semibold text-nexos-text-primary mt-1">{value}</p></div>
}

function ResourceCard({ icon: Icon, label, value, detail, percent }: { icon: typeof Cpu; label: string; value: string; detail?: string; percent: number }) {
  return <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5"><div className="flex justify-between items-center mb-3"><div className="flex items-center gap-3"><Icon className="w-5 h-5 text-nexos-accent" /><span className="text-sm text-nexos-text-secondary">{label}</span></div><span className="font-semibold text-nexos-text-primary">{value}</span></div><div className="h-2 rounded-full bg-nexos-base overflow-hidden"><div className="h-full bg-nexos-accent rounded-full transition-all" style={{ width: `${Math.max(0, Math.min(100, percent))}%` }} /></div>{detail && <p className="text-xs text-nexos-text-secondary mt-2">{detail}</p>}</div>
}

function ErrorPanel() {
  return <div className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-8 text-center"><p className="font-medium text-nexos-text-primary">Unable to load system information</p><p className="text-sm text-nexos-text-secondary mt-1">Check that the backend is running and try refreshing the page.</p></div>
}
