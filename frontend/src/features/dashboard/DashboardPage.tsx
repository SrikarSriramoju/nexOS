import { useQuery } from '@tanstack/react-query'
import { Activity, Cpu, HardDrive, Network, Server, Thermometer, Zap } from 'lucide-react'
import { systemApi, type GpuMetrics, type HardwareMetrics, type SystemInfo, type SystemStats } from '@/shared/api/system'

function formatBytes(bytes: number): string {
  if (bytes === 0) return '—'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let i = 0
  while (bytes >= 1024 && i < units.length - 1) { bytes /= 1024; i++ }
  return `${bytes.toFixed(i === 0 ? 0 : 1)} ${units[i]}`
}

function formatUptime(seconds: number): string {
  if (!seconds) return '—'
  const d = Math.floor(seconds / 86400)
  const h = Math.floor((seconds % 86400) / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  if (d > 0) return `${d}d ${h}h ${m}m`
  if (h > 0) return `${h}h ${m}m`
  return `${m}m`
}

function toPercent(fraction: number): number { return Math.round(Math.max(0, Math.min(1, fraction)) * 100) }

function StatCard({ icon: Icon, label, value, sublabel, percent }: { icon: React.ElementType; label: string; value: string; sublabel: string; percent?: number }) {
  return <div className="bg-nexos-surface border border-nexos-border rounded-xl p-4">
    <div className="flex items-center gap-3 mb-3"><div className="p-2 rounded-lg bg-nexos-accent/15"><Icon className="w-5 h-5 text-nexos-accent" /></div><span className="text-sm font-medium text-nexos-text-secondary">{label}</span></div>
    <p className="text-2xl font-bold text-nexos-text-primary">{value}</p><p className="text-xs text-nexos-text-secondary mt-1">{sublabel}</p>
    {percent !== undefined && <div className="mt-2 h-1.5 rounded-full bg-nexos-border overflow-hidden"><div className="h-full rounded-full bg-nexos-accent transition-all duration-500" style={{ width: `${percent}%` }} /></div>}
  </div>
}

function PhaseCheck({ label, done }: { label: string; done: boolean }) {
  return <div className="flex items-center gap-2"><div className={`w-4 h-4 rounded-full flex items-center justify-center ${done ? 'bg-nexos-success' : 'bg-nexos-warning'}`}>{done && <span className="text-white text-xs">✓</span>}</div><span className={done ? 'text-nexos-success' : 'text-nexos-warning'}>{label}</span></div>
}

export function DashboardPage() {
  const { data: info } = useQuery<SystemInfo>({ queryKey: ['system', 'info'], queryFn: systemApi.info, refetchInterval: 60_000 })
  const { data: stats } = useQuery<SystemStats>({ queryKey: ['system', 'stats'], queryFn: systemApi.stats, refetchInterval: 2_000 })
  const { data: hardware } = useQuery<HardwareMetrics>({ queryKey: ['system', 'hardware'], queryFn: systemApi.hardware, refetchInterval: 2_000 })

  const cpuPct = toPercent(stats?.cpu ?? 0)
  const memUsed = stats?.memoryUsedBytes ?? 0
  const memTotal = stats?.memoryTotalBytes ?? 0
  const memPct = memTotal > 0 ? toPercent(memUsed / memTotal) : undefined
  const storUsed = stats?.storageUsedBytes ?? 0
  const storTotal = stats?.storageTotalBytes ?? 0
  const storPct = storTotal > 0 ? toPercent(storUsed / storTotal) : undefined
  const netRx = stats?.networkRxBytes ?? 0
  const netTx = stats?.networkTxBytes ?? 0
  const cpuTemp = hardware?.cpuTemperatures.length ? Math.max(...hardware.cpuTemperatures.map(t => t.temperatureC)) : null

  return <div className="space-y-6">
    <div><h1 className="text-2xl font-bold text-nexos-text-primary">Dashboard</h1><p className="text-nexos-text-secondary mt-1">NexOS v0.1 — Live system overview</p></div>

    <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
      <StatCard icon={Cpu} label="CPU" value={stats ? `${cpuPct}%` : 'Loading…'} sublabel="Live — updated every 2s" percent={cpuPct} />
      <StatCard icon={HardDrive} label="Memory" value={memTotal > 0 ? `${formatBytes(memUsed)} / ${formatBytes(memTotal)}` : '—'} sublabel={memPct !== undefined ? `${memPct}% used` : 'Live metrics'} percent={memPct} />
      <StatCard icon={HardDrive} label="Storage" value={storTotal > 0 ? `${formatBytes(storUsed)} / ${formatBytes(storTotal)}` : '—'} sublabel={storPct !== undefined ? `${storPct}% used` : 'Data partition'} percent={storPct} />
      <StatCard icon={Network} label="Network" value={stats ? `↓ ${formatBytes(netRx)}  ↑ ${formatBytes(netTx)}` : '—'} sublabel="Cumulative since boot" />
    </div>

    <HardwareDashboard hardware={hardware} cpuTemperatureC={cpuTemp} />

    <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
      <h2 className="text-lg font-semibold text-nexos-text-primary mb-4 flex items-center gap-2"><Server className="w-5 h-5 text-nexos-accent" />System Info</h2>
      <div className="grid grid-cols-2 gap-x-8 gap-y-2 text-sm"><InfoRow label="Hostname" value={info?.hostname ?? '—'} /><InfoRow label="OS" value={info?.os ?? '—'} /><InfoRow label="Architecture" value={info?.arch ?? '—'} /><InfoRow label="Uptime" value={formatUptime(info?.uptimeSeconds ?? 0)} /><div className="col-span-2"><InfoRow label="Kernel" value={info?.kernel ?? '—'} /></div></div>
    </div>

    <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
      <h2 className="text-lg font-semibold text-nexos-text-primary mb-4">Phase 2 — Complete</h2>
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-x-8 gap-y-2"><PhaseCheck label="Spring Boot 4 + SQLite WAL" done /><PhaseCheck label="Argon2id password hashing" done /><PhaseCheck label="JWT + httpOnly refresh cookies" done /><PhaseCheck label="PathSandbox filesystem guard" done /><PhaseCheck label="RBAC roles (Admin/Operator/Viewer)" done /><PhaseCheck label="Login rate limiting" done /><PhaseCheck label="Security tests (PathSandbox fuzzing)" done /><PhaseCheck label="CI/CD pipelines (GitHub Actions)" done /><PhaseCheck label="React 19 + Tailwind + NexOS design tokens" done /><PhaseCheck label="Live system metrics via /proc" done /><PhaseCheck label="docker-java integration over Unix socket" done /><PhaseCheck label="Container list/start/stop/restart" done /><PhaseCheck label="Per-container log viewer" done /><PhaseCheck label="Graceful Docker-unavailable state" done /></div>
    </div>
  </div>
}

function HardwareDashboard({ hardware, cpuTemperatureC }: { hardware: HardwareMetrics | undefined; cpuTemperatureC: number | null }) {
  return <section className="space-y-4">
    <div><h2 className="text-lg font-semibold text-nexos-text-primary">Hardware Telemetry</h2><p className="text-xs text-nexos-text-secondary mt-1">Live CPU and GPU utilization, power, status and thermal readings.</p></div>
    <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
      <DashboardTelemetryCard icon={Cpu} label="CPU Thermal" value={cpuTemperatureC == null ? 'Unavailable' : `${cpuTemperatureC.toFixed(1)} °C`} detail={hardware?.cpuTemperatures.length ? `${hardware.cpuTemperatures.length} sensor${hardware.cpuTemperatures.length === 1 ? '' : 's'} detected` : 'No CPU thermal sensor exposed'} />
      {hardware?.gpus.map(gpu => <GpuDashboardCard key={gpu.id} gpu={gpu} />)}
      <DashboardTelemetryCard icon={Zap} label="System Power" value={hardware?.systemPower.watts == null ? 'Unavailable' : `${hardware.systemPower.watts.toFixed(1)} W`} detail={hardware?.systemPower.source === 'battery' || hardware?.systemPower.source === 'battery-derived' ? 'Battery-side power, not wall power' : 'No system power sensor exposed'} />
    </div>
    {hardware && hardware.gpus.length === 0 && <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5 text-sm text-nexos-text-secondary">No GPU telemetry source was detected.</div>}
  </section>
}

function GpuDashboardCard({ gpu }: { gpu: GpuMetrics }) {
  return <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5">
    <div className="flex items-start justify-between gap-3"><div><p className="text-xs uppercase tracking-wide text-nexos-text-secondary">{gpu.type} GPU</p><h3 className="font-semibold text-nexos-text-primary mt-1">{gpu.name}</h3></div><span className={`text-xs font-medium px-2 py-1 rounded-full ${gpu.status === 'Online' ? 'bg-nexos-success/15 text-nexos-success' : 'bg-nexos-warning/15 text-nexos-warning'}`}>{gpu.status}</span></div>
    <div className="grid grid-cols-2 gap-4 mt-5"><DashboardValue icon={Activity} label="Usage" value={gpu.utilizationPercent == null ? 'Unavailable' : `${gpu.utilizationPercent.toFixed(0)}%`} /><DashboardValue icon={Zap} label="Power" value={gpu.powerWatts == null ? 'Unavailable' : `${gpu.powerWatts.toFixed(1)} W`} /><DashboardValue icon={Thermometer} label="Thermal" value={gpu.temperatureC == null ? 'Unavailable' : `${gpu.temperatureC.toFixed(1)} °C`} /><DashboardValue icon={HardDrive} label="VRAM" value={gpu.vramUsedBytes == null || gpu.vramTotalBytes == null ? 'Unavailable' : `${formatBytes(gpu.vramUsedBytes)} / ${formatBytes(gpu.vramTotalBytes)}`} /></div>
  </div>
}

function DashboardTelemetryCard({ icon: Icon, label, value, detail }: { icon: React.ElementType; label: string; value: string; detail: string }) {
  return <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5"><div className="flex items-center gap-3"><Icon className="w-5 h-5 text-nexos-accent" /><span className="text-sm text-nexos-text-secondary">{label}</span></div><p className="text-2xl font-bold text-nexos-text-primary mt-3">{value}</p><p className="text-xs text-nexos-text-secondary mt-1">{detail}</p></div>
}

function DashboardValue({ icon: Icon, label, value }: { icon: React.ElementType; label: string; value: string }) {
  return <div><p className="text-xs text-nexos-text-secondary flex items-center gap-1"><Icon className="w-3.5 h-3.5" />{label}</p><p className="text-base font-semibold text-nexos-text-primary mt-1">{value}</p></div>
}

function InfoRow({ label, value }: { label: string; value: string }) {
  return <div className="flex gap-2"><span className="text-nexos-text-secondary min-w-24">{label}</span><span className="text-nexos-text-primary font-medium break-all">{value}</span></div>
}
