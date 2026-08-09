import { forwardRef } from 'react'
import { CircularProgress } from './ProgressBar.jsx'

/**
 * StatCard - Main dashboard metric card with circular progress and sparkline
 */
export const StatCard = forwardRef(
  ({
    title,
    value,
    unit = '%',
    percentage,
    icon,
    iconColor = 'primary',
    trend,
    trendLabel,
    sparklineData,
    className = '',
    children,
    ...props
  }, ref) => {
    const iconColorClasses = {
      primary: 'text-nexos-accent bg-nexos-accent/10',
      success: 'text-nexos-success bg-nexos-success/10',
      warning: 'text-nexos-warning bg-nexos-warning/10',
      danger: 'text-nexos-danger bg-nexos-danger/10',
    }

    return (
      <div
        ref={ref}
        className={`
          bg-nexos-surface border border-nexos-border rounded-xl p-5
          hover:border-nexos-accent/30 transition-all duration-300
          ${className}
        `}
        {...props}
      >
        <div className="flex items-start justify-between">
          <div className="flex-1 min-w-0">
            <div className="flex items-center gap-2 mb-3">
              <div className={`p-2 rounded-lg ${iconColorClasses[iconColor]}`}>
                {icon && <icon className="w-5 h-5" aria-hidden="true" />}
              </div>
              <h3 className="text-sm font-medium text-nexos-text-secondary truncate">{title}</h3>
            </div>

            <div className="flex items-baseline gap-1">
              <span className="text-3xl font-bold text-nexos-text-primary tabular-nums">
                {value}
              </span>
              <span className="text-nexos-text-secondary">{unit}</span>
            </div>

            {trend !== undefined && (
              <div className="flex items-center gap-1 mt-2">
                <span className={`text-xs font-medium ${trend >= 0 ? 'text-nexos-success' : 'text-nexos-danger'}`}>
                  {trend >= 0 ? '+' : ''}{trend.toFixed(1)}%
                </span>
                <span className="text-xs text-nexos-text-secondary">{trendLabel || 'vs last hour'}</span>
              </div>
            )}
          </div>

          {percentage !== undefined && (
            <div className="flex-shrink-0 ml-4">
              <CircularProgress
                value={percentage}
                size={64}
                strokeWidth={5}
                color={iconColor}
                showValue={false}
              >
                <span className="text-xs font-medium text-nexos-text-primary">{percentage.toFixed(0)}%</span>
              </CircularProgress>
            </div>
          )}
        </div>

        {sparklineData && sparklineData.length > 0 && (
          <div className="mt-4 h-16" aria-hidden="true">
            <Sparkline data={sparklineData} color={iconColor} />
          </div>
        )}

        {children}
      </div>
    )
  }
)

StatCard.displayName = 'StatCard'

/**
 * Simple sparkline component using SVG
 */
function Sparkline({ data, color = 'primary' }) {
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
    const y = 100 - ((value - min) / range) * 90 // 90% height, 5% padding top/bottom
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
      {/* Area fill */}
      <path
        d={`M${points} L100,100 L0,100 Z`}
        fill="url(#sparkline-gradient)"
      />
      {/* Line */}
      <path
        d={`M${points}`}
        stroke={strokeColor}
        strokeWidth="2"
        fill="none"
        strokeLinecap="round"
        strokeLinejoin="round"
        className="filter drop-shadow-[0_0_4px] drop-shadow-[${strokeColor}]"
      />
    </svg>
  )
}

/**
 * StorageCard - Specialized card for storage display
 */
export const StorageCard = forwardRef(
  ({ path, used, total, percentage, className = '', ...props }, ref) => {
    const formatBytes = (bytes) => {
      if (bytes === 0) return '0 B'
      const k = 1024
      const sizes = ['B', 'KB', 'MB', 'GB', 'TB', 'PB']
      const i = Math.floor(Math.log(bytes) / Math.log(k))
      return `${parseFloat((bytes / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`
    }

    return (
      <div
        ref={ref}
        className={`
          bg-nexos-surface border border-nexos-border rounded-xl p-5
          hover:border-nexos-accent/30 transition-all duration-300
          ${className}
        `}
        {...props}
      >
        <div className="flex items-start justify-between mb-4">
          <div>
            <h3 className="text-sm font-medium text-nexos-text-secondary">Storage</h3>
            <p className="text-xs text-nexos-text-secondary font-mono mt-1">{path}</p>
          </div>
          <div className="p-2 rounded-lg bg-nexos-warning/10 text-nexos-warning">
            <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M20 7l-8-4-8 4m16 0l-8 4m8-4v10l-8 4m0-10L4 7m8 4v10M4 7v10l8 4" />
            </svg>
          </div>
        </div>

        <CircularProgress
          value={percentage}
          size={100}
          strokeWidth={8}
          color="warning"
          showValue
        >
          <span className="text-xs font-medium text-nexos-text-secondary">{percentage.toFixed(1)}%</span>
        </CircularProgress>

        <div className="grid grid-cols-2 gap-4 mt-6 text-center">
          <div>
            <p className="text-2xl font-bold text-nexos-text-primary tabular-nums">{formatBytes(used)}</p>
            <p className="text-xs text-nexos-text-secondary">Used</p>
          </div>
          <div>
            <p className="text-2xl font-bold text-nexos-text-primary tabular-nums">{formatBytes(total)}</p>
            <p className="text-xs text-nexos-text-secondary">Total</p>
          </div>
        </div>

        <div className="mt-4">
          <div className="flex justify-between text-xs mb-1">
            <span className="text-nexos-text-secondary">Available</span>
            <span className="text-nexos-text-primary font-medium tabular-nums">{formatBytes(total - used)}</span>
          </div>
          <ProgressBar value={percentage} color="warning" size="sm" />
        </div>
      </div>
    )
  }
)

StorageCard.displayName = 'StorageCard'

/**
 * NetworkCard - Network throughput display
 */
export const NetworkCard = forwardRef(
  ({ download, upload, downloadUnit = 'MB/s', uploadUnit = 'MB/s', className = '', ...props }, ref) => {
    return (
      <div
        ref={ref}
        className={`
          bg-nexos-surface border border-nexos-border rounded-xl p-5
          hover:border-nexos-accent/30 transition-all duration-300
          ${className}
        `}
        {...props}
      >
        <h3 className="text-sm font-medium text-nexos-text-secondary mb-4">Network</h3>

        <div className="space-y-4">
          <div>
            <div className="flex items-center justify-between text-xs mb-1">
              <span className="flex items-center gap-1 text-nexos-success">
                <svg className="w-3 h-3" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M5 15l7-7 7 7" />
                </svg>
                Download
              </span>
              <span className="font-mono text-nexos-text-primary tabular-nums">{download} {downloadUnit}</span>
            </div>
            <ProgressBar value={Math.min(download * 10, 100)} color="success" size="sm" />
          </div>

          <div>
            <div className="flex items-center justify-between text-xs mb-1">
              <span className="flex items-center gap-1 text-nexos-warning">
                <svg className="w-3 h-3" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M19 9l-7 7-7-7" />
                </svg>
                Upload
              </span>
              <span className="font-mono text-nexos-text-primary tabular-nums">{upload} {uploadUnit}</span>
            </div>
            <ProgressBar value={Math.min(upload * 50, 100)} color="warning" size="sm" />
          </div>
        </div>
      </div>
    )
  }
)

NetworkCard.displayName = 'NetworkCard'

/**
 * SystemInfoCard - System information display
 */
export const SystemInfoCard = forwardRef(
  ({ systemInfo, className = '', ...props }, ref) => {
    const infoItems = [
      { label: 'Hostname', value: systemInfo?.hostname, icon: 'Server' },
      { label: 'OS', value: systemInfo?.os, icon: 'Monitor' },
      { label: 'Kernel', value: systemInfo?.kernel, icon: 'Cpu' },
      { label: 'Architecture', value: systemInfo?.arch, icon: 'MemoryStick' },
      { label: 'Uptime', value: systemInfo?.uptime, icon: 'Clock' },
      { label: 'CPU', value: systemInfo?.cpuModel, icon: 'Cpu' },
      { label: 'CPU Cores', value: systemInfo?.cpuCores, icon: 'Cpu' },
      { label: 'RAM', value: systemInfo?.totalMemory, icon: 'MemoryStick' },
      { label: 'Filesystem', value: systemInfo?.filesystem, icon: 'HardDrive' },
    ].filter(item => item.value)

    return (
      <div
        ref={ref}
        className={`
          bg-nexos-surface border border-nexos-border rounded-xl p-5
          ${className}
        `}
        {...props}
      >
        <h3 className="text-sm font-medium text-nexos-text-secondary mb-4">System Information</h3>
        <dl className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
          {infoItems.map((item, index) => (
            <div key={index} className="flex flex-col gap-1">
              <dt className="text-xs text-nexos-text-secondary uppercase tracking-wider">{item.label}</dt>
              <dd className="text-sm font-medium text-nexos-text-primary font-mono truncate">{item.value}</dd>
            </div>
          ))}
        </dl>
      </div>
    )
  }
)

SystemInfoCard.displayName = 'SystemInfoCard'