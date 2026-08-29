import { useState } from 'react'
import { Box, AlertCircle, Loader2, Power, PowerOff } from 'lucide-react'
import { useContainers, useDockerStatus, useStartContainer, useStopContainer, useRestartContainer } from './hooks'
import { ContainerCard } from './ContainerCard'
import { ContainerLogsModal } from './ContainerLogsModal'
import type { ContainerDto } from './api'

export function DockerPage() {
  const [showAll, setShowAll] = useState(false)
  const [logsTarget, setLogsTarget] = useState<{ id: string; name: string } | null>(null)

  const status = useDockerStatus()
  const containers = useContainers(showAll)
  const startM = useStartContainer()
  const stopM = useStopContainer()
  const restartM = useRestartContainer()

  // ── Docker unavailable state ───────────────────────────────────────────────
  if (status.isLoading) {
    return (
      <div className="flex items-center justify-center h-64">
        <Loader2 className="w-8 h-8 text-nexos-accent animate-spin" />
      </div>
    )
  }

  if (status.data && !status.data.available) {
    return (
      <div className="space-y-6">
        <div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">Docker</h1>
          <p className="text-nexos-text-secondary mt-1">Container management</p>
        </div>
        <div className="bg-nexos-surface border border-nexos-warning/40 rounded-xl p-8 text-center">
          <AlertCircle className="w-12 h-12 text-nexos-warning mx-auto mb-3" />
          <p className="text-nexos-text-primary font-medium">Docker is not available</p>
          <p className="text-nexos-text-secondary text-sm mt-2 max-w-md mx-auto">
            {status.data.message}
          </p>
          <p className="text-nexos-text-secondary/60 text-xs mt-3">
            This page will automatically recover when Docker comes online.
          </p>
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      {/* Page header */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">Docker</h1>
          <p className="text-nexos-text-secondary mt-1">
            {containers.data ? `${containers.data.length} container${containers.data.length === 1 ? '' : 's'}` : 'Loading…'}
          </p>
        </div>
        <label className="flex items-center gap-2 text-sm text-nexos-text-secondary cursor-pointer select-none">
          <input
            type="checkbox"
            checked={showAll}
            onChange={(e) => setShowAll(e.target.checked)}
            className="rounded border-nexos-border bg-nexos-elevated text-nexos-accent focus:ring-nexos-accent focus:ring-offset-0"
          />
          <span>Show stopped</span>
        </label>
      </div>

      {/* Container grid */}
      {containers.isLoading ? (
        <div className="flex items-center justify-center h-64">
          <Loader2 className="w-8 h-8 text-nexos-accent animate-spin" />
        </div>
      ) : containers.isError ? (
        <ErrorState message={(containers.error as Error)?.message ?? 'Failed to load containers'} />
      ) : !containers.data || containers.data.length === 0 ? (
        <EmptyState showAll={showAll} />
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
          {containers.data.map((c) => (
            <ContainerCard
              key={c.id}
              container={c}
              isStarting={startM.isPending && startM.variables === c.id}
              isStopping={stopM.isPending && stopM.variables === c.id}
              isRestarting={restartM.isPending && restartM.variables === c.id}
              onStart={(id) => startM.mutate(id)}
              onStop={(id) => stopM.mutate(id)}
              onRestart={(id) => restartM.mutate(id)}
              onLogs={(id) => setLogsTarget({ id, name: c.names[0] ?? id.slice(0, 12) })}
            />
          ))}
        </div>
      )}

      {/* Action error toast (only the most recent) */}
      {(startM.isError || stopM.isError || restartM.isError) && (
        <div className="fixed bottom-6 right-6 bg-nexos-danger/20 border border-nexos-danger text-nexos-danger rounded-lg px-4 py-3 text-sm max-w-sm">
          {(startM.error as Error)?.message
            ?? (stopM.error as Error)?.message
            ?? (restartM.error as Error)?.message}
        </div>
      )}

      {/* Logs modal */}
      <ContainerLogsModal
        containerId={logsTarget?.id ?? null}
        containerName={logsTarget?.name ?? ''}
        onClose={() => setLogsTarget(null)}
      />
    </div>
  )
}

function EmptyState({ showAll }: { showAll: boolean }) {
  return (
    <div className="bg-nexos-surface border border-nexos-border rounded-xl p-12 text-center">
      <Box className="w-12 h-12 text-nexos-text-secondary mx-auto mb-3" />
      <p className="text-nexos-text-primary font-medium">
        {showAll ? 'No containers found' : 'No running containers'}
      </p>
      <p className="text-nexos-text-secondary text-sm mt-2">
        {showAll
          ? 'Install an app from the App Store (Phase 3) to get started.'
          : 'Toggle "Show stopped" to see exited containers, or install an app from the App Store.'}
      </p>
    </div>
  )
}

function ErrorState({ message }: { message: string }) {
  return (
    <div className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-8 text-center">
      <AlertCircle className="w-10 h-10 text-nexos-danger mx-auto mb-3" />
      <p className="text-nexos-text-primary font-medium">Failed to load containers</p>
      <p className="text-nexos-text-secondary text-sm mt-1">{message}</p>
    </div>
  )
}

// Used by the action button — only renders a tiny label hint
export { Power, PowerOff }
export type _Container = ContainerDto
