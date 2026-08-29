import { Play, Square, RotateCcw, FileText, Loader2 } from 'lucide-react'
import type { ContainerDto } from './api'

interface ContainerCardProps {
  container: ContainerDto
  isStarting: boolean
  isStopping: boolean
  isRestarting: boolean
  onStart: (id: string) => void
  onStop: (id: string) => void
  onRestart: (id: string) => void
  onLogs: (id: string) => void
}

function stateColor(state: string): string {
  switch (state) {
    case 'running':  return 'bg-nexos-success/20 text-nexos-success'
    case 'exited':   return 'bg-nexos-danger/20  text-nexos-danger'
    case 'paused':   return 'bg-nexos-warning/20 text-nexos-warning'
    default:         return 'bg-nexos-border text-nexos-text-secondary'
  }
}

export function ContainerCard({
  container,
  isStarting, isStopping, isRestarting,
  onStart, onStop, onRestart, onLogs,
}: ContainerCardProps) {
  const isRunning = container.state === 'running'
  const primaryName = container.names[0] ?? container.id.slice(0, 12)

  return (
    <div className="bg-nexos-surface border border-nexos-border rounded-xl p-4 hover:border-nexos-accent/40 transition-colors">
      {/* Header row */}
      <div className="flex items-start justify-between gap-3 mb-3">
        <div className="min-w-0">
          <p className="font-semibold text-nexos-text-primary truncate" title={primaryName}>
            {primaryName}
          </p>
          <p className="text-xs text-nexos-text-secondary truncate" title={container.image}>
            {container.image}
          </p>
        </div>
        <span className={`shrink-0 text-xs font-medium px-2 py-0.5 rounded-full ${stateColor(container.state)}`}>
          {container.state}
        </span>
      </div>

      {/* Status line */}
      <p className="text-xs text-nexos-text-secondary mb-3">{container.status}</p>

      {/* Ports */}
      {container.ports.length > 0 && (
        <div className="flex flex-wrap gap-1.5 mb-3">
          {container.ports.map((p, i) => (
            <span key={i} className="text-xs font-mono bg-nexos-elevated text-nexos-accent px-2 py-0.5 rounded">
              {p}
            </span>
          ))}
        </div>
      )}

      {/* ID */}
      <p className="text-xs text-nexos-text-secondary/60 font-mono mb-3">
        {container.id.slice(0, 12)}
      </p>

      {/* Action buttons */}
      <div className="flex items-center gap-2">
        {isRunning ? (
          <ActionButton
            onClick={() => onStop(container.id)}
            loading={isStopping}
            icon={<Square className="w-3.5 h-3.5" />}
            label="Stop"
            variant="danger"
          />
        ) : (
          <ActionButton
            onClick={() => onStart(container.id)}
            loading={isStarting}
            icon={<Play className="w-3.5 h-3.5" />}
            label="Start"
            variant="success"
          />
        )}
        <ActionButton
          onClick={() => onRestart(container.id)}
          loading={isRestarting}
          icon={<RotateCcw className="w-3.5 h-3.5" />}
          label="Restart"
          variant="secondary"
          disabled={!isRunning}
        />
        <ActionButton
          onClick={() => onLogs(container.id)}
          icon={<FileText className="w-3.5 h-3.5" />}
          label="Logs"
          variant="secondary"
        />
      </div>
    </div>
  )
}

type Variant = 'success' | 'danger' | 'secondary'

const variantClasses: Record<Variant, string> = {
  success: 'bg-nexos-success/15 text-nexos-success hover:bg-nexos-success/25 disabled:opacity-40',
  danger:  'bg-nexos-danger/15  text-nexos-danger  hover:bg-nexos-danger/25  disabled:opacity-40',
  secondary: 'bg-nexos-elevated text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-border/50 disabled:opacity-40',
}

function ActionButton({
  onClick, icon, label, variant, loading, disabled,
}: {
  onClick: () => void
  icon: React.ReactNode
  label: string
  variant: Variant
  loading?: boolean
  disabled?: boolean
}) {
  return (
    <button
      onClick={onClick}
      disabled={disabled || loading}
      className={`flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg text-xs font-medium transition-colors ${variantClasses[variant]}`}
      title={label}
    >
      {loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : icon}
      <span>{label}</span>
    </button>
  )
}
