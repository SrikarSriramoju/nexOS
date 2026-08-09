import { useMemo } from 'react'
import { Cpu, MemoryStick, HardDrive, Network, TrendingUp, TrendingDown, AlertTriangle, CheckCircle } from 'lucide-react'
import { StatCard, StorageCard, NetworkCard, SystemInfoCard } from '../../shared/components/StatCard.jsx'
import { useMetrics, useSystemInfo, formatBytes, formatUptime } from '../../shared/hooks/useMetrics.js'

export function DashboardPage() {
  const { metrics, history, isLoading, wsStatus } = useMetrics()
  const { data: systemInfo, isLoading: sysLoading } = useSystemInfo()

  // Calculate trend (simple: compare last two history points)
  const getTrend = (arr) => {
    if (arr.length < 2) return 0
    const last = arr[arr.length - 1]
    const prev = arr[arr.length - 2]
    return last - prev
  }

  const cpuTrend = useMemo(() => getTrend(history.cpu), [history.cpu])
  const memTrend = useMemo(() => getTrend(history.memory), [history.memory])

  if (isLoading && !metrics) {
    return (
      <div className="flex items-center justify-center min-h-[60vh]">
        <div className="animate-spin rounded-full h-12 w-12 border-3 border-nexos-accent border-t-transparent"></div>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">Dashboard</h1>
          <p className="text-nexos-text-secondary mt-1">Real-time system monitoring</p>
        </div>
        <div className="flex items-center gap-3">
          <div className={`flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-medium ${
            wsStatus === 'connected'
              ? 'bg-nexos-success/10 text-nexos-success'
              : wsStatus === 'reconnecting'
              ? 'bg-nexos-warning/10 text-nexos-warning'
              : 'bg-nexos-danger/10 text-nexos-danger'
          }`}>
            <span className={`w-1.5 h-1.5 rounded-full ${wsStatus === 'connected' ? 'bg-nexos-success' : wsStatus === 'reconnecting' ? 'bg-nexos-warning' : 'bg-nexos-danger'}`} />
            {wsStatus === 'connected' ? 'Live' : wsStatus === 'reconnecting' ? 'Reconnecting...' : 'Disconnected'}
          </div>
          <span className="text-xs text-nexos-text-secondary">
            Updated {new Date(metrics.timestamp).toLocaleTimeString()}
          </span>
        </div>
      </div>

      {/* Metric Cards Grid */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        {/* CPU Card */}
        <StatCard
          title="CPU Usage"
          value={metrics.cpu?.usagePercent?.toFixed(1) || '0'}
          unit="%"
          percentage={metrics.cpu?.usagePercent || 0}
          icon={Cpu}
          iconColor={metrics.cpu?.usagePercent > 80 ? 'danger' : metrics.cpu?.usagePercent > 60 ? 'warning' : 'primary'}
          trend={cpuTrend}
          trendLabel="vs 1m ago"
          sparklineData={history.cpu}
        />

        {/* Memory Card */}
        <StatCard
          title="Memory"
          value={metrics.memory?.usagePercent?.toFixed(1) || '0'}
          unit="%"
          percentage={metrics.memory?.usagePercent || 0}
          icon={MemoryStick}
          iconColor={metrics.memory?.usagePercent > 85 ? 'danger' : metrics.memory?.usagePercent > 70 ? 'warning' : 'success'}
          trend={memTrend}
          trendLabel="vs 1m ago"
          sparklineData={history.memory}
        />

        {/* Storage Card */}
        <StorageCard
          path={metrics.storage?.path || '/DATA'}
          used={metrics.storage?.usedBytes || 0}
          total={metrics.storage?.totalBytes || 0}
          percentage={metrics.storage?.usagePercent || 0}
        />

        {/* Network Card */}
        <NetworkCard
          download={(metrics.network?.downloadBytesPerSecond || 0) / 1024 / 1024}
          upload={(metrics.network?.uploadBytesPerSecond || 0) / 1024 / 1024}
        />
      </div>

      {/* System Info & Details Grid */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
        {/* System Information */}
        <SystemInfoCard
          systemInfo={systemInfo ? {
            hostname: systemInfo.hostname,
            os: systemInfo.os,
            kernel: systemInfo.kernel,
            arch: systemInfo.arch,
            uptime: formatUptime(systemInfo.uptimeSeconds || 0),
            cpuModel: systemInfo.cpuModel,
            cpuCores: systemInfo.cpuCores ? `${systemInfo.cpuCores} cores` : undefined,
            totalMemory: systemInfo.totalMemory ? formatBytes(systemInfo.totalMemory) : undefined,
            filesystem: systemInfo.filesystem,
          } : undefined}
        />

        {/* CPU Details */}
        <div className="lg:col-span-2 bg-nexos-surface border border-nexos-border rounded-xl p-5">
          <h3 className="text-sm font-medium text-nexos-text-secondary mb-4 flex items-center gap-2">
            <Cpu className="w-4 h-4 text-nexos-accent" />
            CPU Details
          </h3>
          <div className="grid grid-cols-2 gap-4">
            <div>
              <p className="text-xs text-nexos-text-secondary">Current Usage</p>
              <p className="text-3xl font-bold text-nexos-text-primary tabular-nums">{metrics.cpu?.usagePercent?.toFixed(1) || '0'}%</p>
            </div>
            <div>
              <p className="text-xs text-nexos-text-secondary">Load Average</p>
              <p className="text-3xl font-bold text-nexos-text-primary tabular-nums">
                {metrics.cpu?.loadAverage?.[0]?.toFixed(2) || '0.00'} /
                {metrics.cpu?.loadAverage?.[1]?.toFixed(2) || '0.00'} /
                {metrics.cpu?.loadAverage?.[2]?.toFixed(2) || '0.00'}
              </p>
            </div>
            <div>
              <p className="text-xs text-nexos-text-secondary">Temperature</p>
              <p className="text-3xl font-bold text-nexos-text-primary tabular-nums">
                {metrics.cpu?.temperature ? `${metrics.cpu.temperature.toFixed(1)}°C` : 'N/A'}
              </p>
            </div>
            <div>
              <p className="text-xs text-nexos-text-secondary">Processes</p>
              <p className="text-3xl font-bold text-nexos-text-primary tabular-nums">
                {metrics.cpu?.processCount || '0'}
              </p>
            </div>
          </div>

          {/* Mini sparkline for CPU */}
          {history.cpu.length > 1 && (
            <div className="mt-6 h-24">
              <Sparkline data={history.cpu} color="primary" />
            </div>
          )}
        </div>
      </div>

      {/* Memory Details */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5">
          <h3 className="text-sm font-medium text-nexos-text-secondary mb-4 flex items-center gap-2">
            <MemoryStick className="w-4 h-4 text-nexos-success" />
            Memory Details
          </h3>
          <div className="space-y-3">
            <MemoryBar
              label="Used"
              value={metrics.memory?.usedBytes || 0}
              total={metrics.memory?.totalBytes || 1}
              color="primary"
            />
            <MemoryBar
              label="Available"
              value={metrics.memory?.availableBytes || 0}
              total={metrics.memory?.totalBytes || 1}
              color="success"
            />
            <MemoryBar
              label="Cached"
              value={metrics.memory?.cachedBytes || 0}
              total={metrics.memory?.totalBytes || 1}
              color="warning"
            />
            <MemoryBar
              label="Buffers"
              value={metrics.memory?.bufferBytes || 0}
              total={metrics.memory?.totalBytes || 1}
              color="danger"
            />
          </div>
        </div>

        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-5">
          <h3 className="text-sm font-medium text-nexos-text-secondary mb-4 flex items-center gap-2">
            <Network className="w-4 h-4 text-nexos-warning" />
            Network Throughput
          </h3>
          <div className="space-y-4">
            <NetworkHistoryChart data={history.networkDownload} color="success" label="Download (MB/s)" />
            <NetworkHistoryChart data={history.networkUpload} color="warning" label="Upload (MB/s)" />
          </div>
        </div>
      </div>
    </div>
  )
}

/**
 * Memory bar component
 */
function MemoryBar({ label, value, total, color }) {
  const percentage = total > 0 ? (value / total) * 100 : 0

  const colorClasses = {
    primary: 'bg-nexos-accent',
    success: 'bg-nexos-success',
    warning: 'bg-nexos-warning',
    danger: 'bg-nexos-danger',
  }

  return (
    <div>
      <div className="flex justify-between text-xs mb-1">
        <span className="text-nexos-text-secondary">{label}</span>
        <span className="font-mono text-nexos-text-primary">{formatBytes(value)}</span>
      </div>
      <div className="h-2 bg-nexos-border rounded-full overflow-hidden">
        <div
          className={`${colorClasses[color]} h-full rounded-full transition-all duration-500`}
          style={{ width: `${Math.min(percentage, 100)}%` }}
        />
      </div>
    </div>
  )
}

/**
 * Simple network history chart
 */
function NetworkHistoryChart({ data, color, label }) {
  if (!data || data.length < 2) return null

  const colorMap = {
    primary: '#4f7cff',
    success: '#34d399',
    warning: '#fbbf24',
    danger: '#f87171',
  }

  const strokeColor = colorMap[color] || colorMap.primary
  const max = Math.max(...data)
  const min = Math.min(...data)
  const range = max - min || 1

  const points = data.map((value, index) => {
    const x = (index / (data.length - 1)) * 100
    const y = 100 - ((value - min) / range) * 85
    return `${x},${y}`
  }).join(' ')

  return (
    <div>
      <div className="flex justify-between text-xs mb-1">
        <span className="text-nexos-text-secondary">{label}</span>
        <span className="font-mono text-nexos-text-primary">
          {data[data.length - 1]?.toFixed(2) || '0'} MB/s
        </span>
      </div>
      <svg viewBox="0 0 100 100" className="w-full h-24" preserveAspectRatio="none">
        <path
          d={`M${points}`}
          stroke={strokeColor}
          strokeWidth="2"
          fill="none"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
    </div>
  )
}

/**
 * Sparkline component for stat cards
 */
function Sparkline({ data, color }) {
  if (!data || data.length < 2) return null

  const colorMap = {
    primary: '#4f7cff',
    success: '#34d399',
    warning: '#fbbf24',
    danger: '#f87171',
  }

  const strokeColor = colorMap[color] || colorMap.primary
  const max = Math.max(...data)
  const min = Math.min(...data)
  const range = max - min || 1

  const points = data.map((value, index) => {
    const x = (index / (data.length - 1)) * 100
    const y = 100 - ((value - min) / range) * 90
    return `${x},${y}`
  }).join(' ')

  return (
    <svg viewBox="0 0 100 100" className="w-full h-full" preserveAspectRatio="none">
      <defs>
        <linearGradient id="sparkline-gradient" x1="0%" y1="100%" x2="0%" y2="0%">
          <stop offset="0%" stopColor={strokeColor} stopOpacity="0" />
          <stop offset="100%" stopColor={strokeColor} stopOpacity="0.3" />
        </linearGradient>
      </defs>
      <path d={`M${points} L100,100 L0,100 Z`} fill="url(#sparkline-gradient)" />
      <path d={`M${points}`} stroke={strokeColor} strokeWidth="2" fill="none" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  )
}