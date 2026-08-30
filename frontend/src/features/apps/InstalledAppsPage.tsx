import { useState } from 'react'
import { Loader2, AlertCircle, Trash2, ExternalLink, Package } from 'lucide-react'
import { useInstalledApps, useUninstallApp } from './hooks'
import { ContainerLogsModal } from '../docker/ContainerLogsModal'
import type { InstalledApp } from './api'

export function InstalledAppsPage() {
  const installed = useInstalledApps()
  const uninstallM = useUninstallApp()
  const [logsTarget, setLogsTarget] = useState<{ id: string; name: string } | null>(null)
  const [confirmDelete, setConfirmDelete] = useState<{ app: InstalledApp; removeVolumes: boolean } | null>(null)

  return (
    <div className="space-y-6">
      {/* Header */}
      <div>
        <h1 className="text-2xl font-bold text-nexos-text-primary">Installed Apps</h1>
        <p className="text-nexos-text-secondary mt-1">
          {installed.data
            ? `${installed.data.length} app${installed.data.length === 1 ? '' : 's'} installed`
            : 'Loading…'}
        </p>
      </div>

      {/* Table */}
      {installed.isLoading ? (
        <div className="flex items-center justify-center h-64">
          <Loader2 className="w-8 h-8 text-nexos-accent animate-spin" />
        </div>
      ) : installed.isError ? (
        <div className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-8 text-center">
          <AlertCircle className="w-12 h-12 text-nexos-danger mx-auto mb-3" />
          <p className="text-nexos-text-primary font-medium">Failed to load installed apps</p>
          <p className="text-nexos-text-secondary text-sm mt-1">
            {(installed.error as Error)?.message}
          </p>
        </div>
      ) : !installed.data || installed.data.length === 0 ? (
        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-12 text-center">
          <Package className="w-12 h-12 text-nexos-text-secondary mx-auto mb-3" />
          <p className="text-nexos-text-primary font-medium">No apps installed yet</p>
          <p className="text-nexos-text-secondary text-sm mt-2">
            Browse the App Store to install your first app.
          </p>
        </div>
      ) : (
        <div className="bg-nexos-surface border border-nexos-border rounded-xl overflow-hidden">
          <table className="w-full">
            <thead>
              <tr className="border-b border-nexos-border">
                <th className="text-left px-5 py-3 text-xs font-semibold text-nexos-text-secondary uppercase tracking-wider">
                  App
                </th>
                <th className="text-left px-5 py-3 text-xs font-semibold text-nexos-text-secondary uppercase tracking-wider">
                  Container ID
                </th>
                <th className="text-left px-5 py-3 text-xs font-semibold text-nexos-text-secondary uppercase tracking-wider">
                  Image
                </th>
                <th className="text-left px-5 py-3 text-xs font-semibold text-nexos-text-secondary uppercase tracking-wider">
                  Installed
                </th>
                <th className="text-right px-5 py-3 text-xs font-semibold text-nexos-text-secondary uppercase tracking-wider">
                  Actions
                </th>
              </tr>
            </thead>
            <tbody className="divide-y divide-nexos-border">
              {installed.data.map((app) => (
                <tr key={app.id} className="hover:bg-nexos-elevated/50 transition-colors">
                  <td className="px-5 py-4">
                    <p className="text-sm font-semibold text-nexos-text-primary">{app.appName}</p>
                    <p className="text-xs text-nexos-text-secondary font-mono">{app.appId}</p>
                  </td>
                  <td className="px-5 py-4">
                    <code className="text-xs font-mono text-nexos-accent">{app.containerId.slice(0, 12)}</code>
                  </td>
                  <td className="px-5 py-4">
                    <code className="text-xs font-mono text-nexos-text-secondary">{app.image}</code>
                  </td>
                  <td className="px-5 py-4">
                    <p className="text-xs text-nexos-text-secondary">
                      {new Date(app.createdAt).toLocaleDateString()}
                    </p>
                    <p className="text-xs text-nexos-text-secondary">
                      {new Date(app.createdAt).toLocaleTimeString()}
                    </p>
                  </td>
                  <td className="px-5 py-4">
                    <div className="flex items-center justify-end gap-1.5">
                      <button
                        onClick={() => setLogsTarget({ id: app.containerId, name: app.appName })}
                        className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-base transition-colors"
                        title="View logs"
                      >
                        <ExternalLink className="w-4 h-4" />
                      </button>
                      <button
                        onClick={() => setConfirmDelete({ app, removeVolumes: false })}
                        className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-danger hover:bg-nexos-danger/10 transition-colors"
                        title="Uninstall"
                      >
                        <Trash2 className="w-4 h-4" />
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {/* Delete confirmation */}
      {confirmDelete && (
        <div className="fixed inset-0 z-[80] flex items-center justify-center p-4">
          <div className="absolute inset-0 bg-black/60 backdrop-blur-sm" onClick={() => setConfirmDelete(null)} />
          <div className="relative bg-nexos-surface border border-nexos-border rounded-2xl p-6 w-full max-w-sm shadow-2xl">
            <h3 className="text-base font-semibold text-nexos-text-primary mb-2">
              Uninstall {confirmDelete.app.appName}?
            </h3>
            <p className="text-sm text-nexos-text-secondary mb-4">
              The container will be stopped and removed. This action cannot be undone.
            </p>
            <label className="flex items-center gap-2 mb-5 cursor-pointer">
              <input
                type="checkbox"
                checked={confirmDelete.removeVolumes}
                onChange={(e) =>
                  setConfirmDelete((prev) => prev ? { ...prev, removeVolumes: e.target.checked } : null)
                }
                className="rounded border-nexos-border bg-nexos-base text-nexos-accent"
              />
              <span className="text-sm text-nexos-text-secondary">
                Also delete app data (recommended if uninstalling permanently)
              </span>
            </label>
            <div className="flex gap-3">
              <button
                onClick={() => setConfirmDelete(null)}
                className="flex-1 py-2 border border-nexos-border rounded-lg text-sm text-nexos-text-secondary hover:bg-nexos-elevated transition-colors"
              >
                Cancel
              </button>
              <button
                onClick={async () => {
                  await uninstallM.mutateAsync({
                    id: confirmDelete.app.id,
                    removeVolumes: confirmDelete.removeVolumes,
                  })
                  setConfirmDelete(null)
                }}
                disabled={uninstallM.isPending}
                className="flex-1 py-2 bg-nexos-danger text-white rounded-lg text-sm font-medium hover:opacity-90 disabled:opacity-50"
              >
                {uninstallM.isPending ? 'Removing…' : 'Uninstall'}
              </button>
            </div>
          </div>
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
