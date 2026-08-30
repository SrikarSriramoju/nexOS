import { X, ExternalLink, Shield, HardDrive, Globe, Cpu } from 'lucide-react'
import { useAppDetail } from './hooks'
import { InstallWizard } from './InstallWizard'
import { useState } from 'react'

interface AppDetailDrawerProps {
  appId: string | null
  onClose: () => void
}

export function AppDetailDrawer({ appId, onClose }: AppDetailDrawerProps) {
  const [showWizard, setShowWizard] = useState(false)
  const { data, isLoading } = useAppDetail(appId)

  if (!appId) return null

  const def = data?.definition
  const entry = data?.entry

  return (
    <>
      {/* Backdrop */}
      <div
        className="fixed inset-0 z-40 bg-black/40 backdrop-blur-sm"
        onClick={onClose}
      />

      {/* Drawer */}
      <div className="fixed right-0 top-0 h-full w-full max-w-lg bg-nexos-surface border-l border-nexos-border z-50 flex flex-col shadow-2xl overflow-hidden">
        {/* Header */}
        <div className="flex items-center justify-between p-6 border-b border-nexos-border">
          <h2 className="text-lg font-bold text-nexos-text-primary">
            {entry?.name ?? 'App Details'}
          </h2>
          <button
            onClick={onClose}
            className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Content */}
        <div className="flex-1 overflow-y-auto p-6 space-y-6">
          {isLoading ? (
            <div className="flex items-center justify-center h-32">
              <div className="w-8 h-8 border-2 border-nexos-accent border-t-transparent rounded-full animate-spin" />
            </div>
          ) : !entry ? (
            <p className="text-nexos-text-secondary">App not found.</p>
          ) : (
            <>
              {/* Info */}
              <div>
                <p className="text-nexos-text-secondary text-sm leading-relaxed">
                  {entry.description}
                </p>
                <div className="flex flex-wrap gap-2 mt-3">
                  <span className="text-xs px-2 py-1 rounded-full bg-nexos-elevated text-nexos-text-secondary">
                    v{entry.version}
                  </span>
                  <span className="text-xs px-2 py-1 rounded-full bg-nexos-elevated text-nexos-text-secondary">
                    {entry.category}
                  </span>
                  {def?.privileged && (
                    <span className="text-xs px-2 py-1 rounded-full bg-nexos-warning/20 text-nexos-warning flex items-center gap-1">
                      <Shield className="w-3 h-3" />
                      Privileged
                    </span>
                  )}
                </div>
                {entry.website && (
                  <a
                    href={entry.website}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex items-center gap-1 text-xs text-nexos-accent hover:underline mt-2"
                  >
                    <Globe className="w-3 h-3" />
                    {entry.website.replace(/^https?:\/\//, '')}
                    <ExternalLink className="w-3 h-3" />
                  </a>
                )}
                <p className="text-xs text-nexos-text-secondary mt-2">
                  By {entry.author}
                </p>
              </div>

              {/* Requirements */}
              {def && (
                <section>
                  <h3 className="text-sm font-semibold text-nexos-text-primary mb-2 flex items-center gap-2">
                    <Cpu className="w-4 h-4 text-nexos-accent" />
                    Requirements
                  </h3>
                  <div className="bg-nexos-base rounded-lg p-3 space-y-1.5 text-sm">
                    <div className="flex justify-between">
                      <span className="text-nexos-text-secondary">Architectures</span>
                      <span className="text-nexos-text-primary">
                        {def.requirements?.architectures?.join(', ') ?? 'any'}
                      </span>
                    </div>
                    <div className="flex justify-between">
                      <span className="text-nexos-text-secondary">Min RAM</span>
                      <span className="text-nexos-text-primary">
                        {def.requirements?.minRamMb
                          ? `≥${def.requirements.minRamMb} MB`
                          : 'Any'}
                      </span>
                    </div>
                  </div>
                </section>
              )}

              {/* Ports */}
              {def && def.ports.length > 0 && (
                <section>
                  <h3 className="text-sm font-semibold text-nexos-text-primary mb-2">
                    Ports
                  </h3>
                  <div className="space-y-1.5">
                    {def.ports.map((p, i) => (
                      <div key={i} className="flex items-center gap-2 text-sm bg-nexos-base rounded-lg px-3 py-2">
                        <span className="text-nexos-text-primary font-mono">
                          {p.container}/{p.protocol}
                        </span>
                        <span className="text-nexos-text-secondary">→</span>
                        <span className="text-nexos-accent font-mono font-medium">
                          {p.suggestedHost}
                        </span>
                      </div>
                    ))}
                  </div>
                </section>
              )}

              {/* Volumes */}
              {def && def.volumes.length > 0 && (
                <section>
                  <h3 className="text-sm font-semibold text-nexos-text-primary mb-2 flex items-center gap-2">
                    <HardDrive className="w-4 h-4 text-nexos-accent" />
                    Storage
                  </h3>
                  <div className="space-y-1.5">
                    {def.volumes.map((v, i) => (
                      <div key={i} className="text-sm bg-nexos-base rounded-lg px-3 py-2">
                        <p className="text-nexos-text-primary font-medium">{v.name}</p>
                        <p className="text-nexos-text-secondary text-xs font-mono mt-0.5">
                          {v.suggestedHostPath} → {v.containerPath}
                        </p>
                      </div>
                    ))}
                  </div>
                </section>
              )}

              {/* Environment variables */}
              {def && def.env.length > 0 && (
                <section>
                  <h3 className="text-sm font-semibold text-nexos-text-primary mb-2">
                    Environment Variables
                  </h3>
                  <div className="bg-nexos-base rounded-lg overflow-hidden">
                    {def.env.map((e, i) => (
                      <div key={i} className={`flex items-start gap-3 px-3 py-2 text-sm ${i > 0 ? 'border-t border-nexos-border' : ''}`}>
                        <code className="text-nexos-accent font-mono text-xs bg-nexos-surface px-1.5 py-0.5 rounded flex-shrink-0">
                          {e.key}
                        </code>
                        <code className="text-nexos-text-secondary font-mono text-xs truncate">
                          = {e.default}
                        </code>
                        {e.editable && (
                          <span className="text-xs text-nexos-text-secondary/60 ml-auto flex-shrink-0">
                            editable
                          </span>
                        )}
                      </div>
                    ))}
                  </div>
                </section>
              )}
            </>
          )}
        </div>

        {/* Footer CTA */}
        {entry && (
          <div className="p-6 border-t border-nexos-border">
            <button
              onClick={() => setShowWizard(true)}
              className="w-full py-3 bg-nexos-accent text-white rounded-lg font-semibold hover:opacity-90 transition-opacity"
            >
              Install {entry.name}
            </button>
          </div>
        )}
      </div>

      {/* Install wizard */}
      {showWizard && entry && (
        <InstallWizard
          app={entry}
          definition={def ?? null}
          onClose={() => setShowWizard(false)}
        />
      )}
    </>
  )
}
