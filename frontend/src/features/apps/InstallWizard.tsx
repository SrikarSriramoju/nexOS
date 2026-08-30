import { useState } from 'react'
import { X, ChevronRight, ChevronLeft, CheckCircle, AlertTriangle, Loader2 } from 'lucide-react'
import { useInstallApp } from './hooks'
import type { CatalogEntry, AppDefinition, InstallOverrides } from './api'

interface InstallWizardProps {
  app: CatalogEntry
  definition: AppDefinition | null
  onClose: () => void
}

type Step = 'configure' | 'confirm' | 'installing' | 'success' | 'error'

export function InstallWizard({ app, definition, onClose }: InstallWizardProps) {
  const [step, setStep] = useState<Step>('configure')
  const [errorMessage, setErrorMessage] = useState('')
  const [installResult, setInstallResult] = useState<{ containerId: string } | null>(null)
  const installM = useInstallApp()

  // Override state
  const [portOverrides, setPortOverrides] = useState<Record<number, number>>(() => {
    const defaults: Record<number, number> = {}
    definition?.ports.forEach((p) => {
      defaults[p.container] = p.suggestedHost
    })
    return defaults
  })
  const [volumeOverrides, setVolumeOverrides] = useState<Record<string, string>>(() => {
    const defaults: Record<string, string> = {}
    definition?.volumes.forEach((v) => {
      defaults[v.name] = v.suggestedHostPath
    })
    return defaults
  })
  const [envOverrides, setEnvOverrides] = useState<Record<string, string>>(() => {
    const defaults: Record<string, string> = {}
    definition?.env.forEach((e) => {
      defaults[e.key] = e.default
    })
    return defaults
  })

  const handleInstall = async () => {
    setStep('installing')
    setErrorMessage('')
    try {
      const overrides: InstallOverrides = {}
      if (Object.keys(portOverrides).length > 0) {
        overrides.portOverrides = portOverrides
      }
      if (Object.keys(volumeOverrides).length > 0) {
        overrides.volumeOverrides = volumeOverrides
      }
      if (Object.keys(envOverrides).length > 0) {
        overrides.envOverrides = envOverrides
      }
      const result = await installM.mutateAsync({ appId: app.id, overrides })
      setInstallResult({ containerId: result.containerId })
      setStep('success')
    } catch (err) {
      setErrorMessage((err as Error).message ?? 'Installation failed')
      setStep('error')
    }
  }

  const isPrivileged = definition?.privileged ?? false
  const [privilegedConfirmed, setPrivilegedConfirmed] = useState(false)

  return (
    <>
      {/* Backdrop */}
      <div className="fixed inset-0 z-[60] bg-black/60 backdrop-blur-sm" />

      {/* Modal */}
      <div className="fixed inset-0 z-[70] flex items-center justify-center p-4">
        <div className="bg-nexos-surface border border-nexos-border rounded-2xl w-full max-w-lg shadow-2xl overflow-hidden">
          {/* Header */}
          <div className="flex items-center justify-between p-5 border-b border-nexos-border">
            <div className="flex items-center gap-3">
              {step === 'configure' && (
                <span className="text-sm font-medium text-nexos-text-secondary">Step 1 of 2</span>
              )}
              {step === 'confirm' && (
                <span className="text-sm font-medium text-nexos-text-secondary">Step 2 of 2</span>
              )}
              {(step === 'installing' || step === 'success' || step === 'error') && (
                <span className="text-sm font-medium text-nexos-text-secondary">
                  {step === 'installing' ? 'Installing…' : step === 'success' ? 'Done' : 'Error'}
                </span>
              )}
            </div>
            <button
              onClick={onClose}
              className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors"
            >
              <X className="w-5 h-5" />
            </button>
          </div>

          {/* Step: Configure */}
          {step === 'configure' && definition && (
            <div className="p-5 space-y-5 max-h-[70vh] overflow-y-auto">
              <div>
                <h3 className="text-base font-semibold text-nexos-text-primary mb-1">
                  Configure {app.name}
                </h3>
                <p className="text-sm text-nexos-text-secondary">
                  Adjust ports and storage paths before installing.
                </p>
              </div>

              {/* Ports */}
              {definition.ports.length > 0 && (
                <section>
                  <h4 className="text-sm font-semibold text-nexos-text-primary mb-2">Ports</h4>
                  <div className="space-y-2">
                    {definition.ports.map((p) => (
                      <div key={p.container} className="flex items-center gap-3">
                        <span className="text-sm text-nexos-text-secondary w-24">
                          {p.container}/{p.protocol}
                        </span>
                        <span className="text-nexos-text-secondary">→</span>
                        <input
                          type="number"
                          value={portOverrides[p.container] ?? p.suggestedHost}
                          onChange={(e) =>
                            setPortOverrides((prev) => ({
                              ...prev,
                              [p.container]: parseInt(e.target.value) || p.suggestedHost,
                            }))
                          }
                          className="flex-1 px-3 py-1.5 bg-nexos-base border border-nexos-border rounded-lg text-sm text-nexos-text-primary font-mono focus:outline-none focus:border-nexos-accent"
                        />
                      </div>
                    ))}
                  </div>
                </section>
              )}

              {/* Volumes */}
              {definition.volumes.length > 0 && (
                <section>
                  <h4 className="text-sm font-semibold text-nexos-text-primary mb-2">Storage</h4>
                  <div className="space-y-2">
                    {definition.volumes.map((v) => (
                      <div key={v.name}>
                        <p className="text-xs text-nexos-text-secondary mb-1">{v.name}</p>
                        <input
                          type="text"
                          value={volumeOverrides[v.name] ?? v.suggestedHostPath}
                          onChange={(e) =>
                            setVolumeOverrides((prev) => ({
                              ...prev,
                              [v.name]: e.target.value,
                            }))
                          }
                          className="w-full px-3 py-1.5 bg-nexos-base border border-nexos-border rounded-lg text-sm text-nexos-text-primary font-mono focus:outline-none focus:border-nexos-accent"
                        />
                      </div>
                    ))}
                  </div>
                </section>
              )}

              {/* Env vars */}
              {definition.env.filter((e) => e.editable).length > 0 && (
                <section>
                  <h4 className="text-sm font-semibold text-nexos-text-primary mb-2">Environment</h4>
                  <div className="space-y-2">
                    {definition.env.filter((e) => e.editable).map((e) => (
                      <div key={e.key}>
                        <p className="text-xs text-nexos-text-secondary mb-1 font-mono">{e.key}</p>
                        <input
                          type="text"
                          value={envOverrides[e.key] ?? e.default}
                          onChange={(evt) =>
                            setEnvOverrides((prev) => ({
                              ...prev,
                              [e.key]: evt.currentTarget.value,
                            }))
                          }
                          className="w-full px-3 py-1.5 bg-nexos-base border border-nexos-border rounded-lg text-sm text-nexos-text-primary font-mono focus:outline-none focus:border-nexos-accent"
                        />
                      </div>
                    ))}
                  </div>
                </section>
              )}
            </div>
          )}

          {/* Step: Confirm */}
          {step === 'confirm' && (
            <div className="p-5 space-y-5">
              <div>
                <h3 className="text-base font-semibold text-nexos-text-primary mb-1">
                  Ready to install {app.name}?
                </h3>
                <p className="text-sm text-nexos-text-secondary">
                  The following Docker image will be pulled and a container created.
                </p>
              </div>

              <div className="bg-nexos-base rounded-xl p-4 space-y-3 text-sm">
                <div className="flex gap-2">
                  <span className="text-nexos-text-secondary flex-shrink-0">Image:</span>
                  <code className="text-nexos-accent font-mono">
                    {definition?.docker.image}:{definition?.docker.tag}
                  </code>
                </div>
                {definition?.ports && (
                  <div>
                    <span className="text-nexos-text-secondary block mb-1">Ports:</span>
                    {definition.ports.map((p) => (
                      <span key={p.container} className="inline-block mr-3 text-nexos-text-primary font-mono">
                        {p.container} → {portOverrides[p.container] ?? p.suggestedHost}
                      </span>
                    ))}
                  </div>
                )}
                {definition?.volumes && (
                  <div>
                    <span className="text-nexos-text-secondary block mb-1">Volumes:</span>
                    {definition.volumes.map((v) => (
                      <p key={v.name} className="text-nexos-text-primary font-mono text-xs">
                        {volumeOverrides[v.name] ?? v.suggestedHostPath} → {v.containerPath}
                      </p>
                    ))}
                  </div>
                )}
              </div>

              {isPrivileged && (
                <div className="bg-nexos-warning/10 border border-nexos-warning/30 rounded-xl p-4">
                  <div className="flex gap-3">
                    <AlertTriangle className="w-5 h-5 text-nexos-warning flex-shrink-0 mt-0.5" />
                    <div>
                      <p className="text-sm font-semibold text-nexos-warning">Elevated Privileges Required</p>
                      <p className="text-xs text-nexos-warning/80 mt-1">
                        This app requests privileged access (host network, Docker socket, or NET_ADMIN capability).
                        This can affect the security of your whole server.
                      </p>
                      <label className="flex items-center gap-2 mt-3 cursor-pointer">
                        <input
                          type="checkbox"
                          checked={privilegedConfirmed}
                          onChange={(e) => setPrivilegedConfirmed(e.target.checked)}
                          className="rounded border-nexos-warning text-nexos-warning"
                        />
                        <span className="text-xs text-nexos-warning">
                          I understand the risks and want to continue
                        </span>
                      </label>
                    </div>
                  </div>
                </div>
              )}
            </div>
          )}

          {/* Step: Installing */}
          {step === 'installing' && (
            <div className="p-8 text-center space-y-4">
              <Loader2 className="w-12 h-12 text-nexos-accent animate-spin mx-auto" />
              <div>
                <p className="text-base font-semibold text-nexos-text-primary">
                  Installing {app.name}…
                </p>
                <p className="text-sm text-nexos-text-secondary mt-1">
                  Pulling image, creating container, starting…
                </p>
              </div>
            </div>
          )}

          {/* Step: Success */}
          {step === 'success' && (
            <div className="p-8 text-center space-y-4">
              <CheckCircle className="w-12 h-12 text-nexos-success mx-auto" />
              <div>
                <p className="text-base font-semibold text-nexos-text-primary">
                  {app.name} installed successfully!
                </p>
                <p className="text-sm text-nexos-text-secondary mt-1">
                  Container: <code className="font-mono text-nexos-accent">{installResult?.containerId?.slice(0, 12)}</code>
                </p>
              </div>
            </div>
          )}

          {/* Step: Error */}
          {step === 'error' && (
            <div className="p-8 text-center space-y-4">
              <AlertTriangle className="w-12 h-12 text-nexos-danger mx-auto" />
              <div>
                <p className="text-base font-semibold text-nexos-text-primary">Installation failed</p>
                <p className="text-sm text-nexos-text-secondary mt-1 max-w-sm mx-auto">{errorMessage}</p>
              </div>
            </div>
          )}

          {/* Footer nav */}
          <div className="flex items-center justify-between p-5 border-t border-nexos-border bg-nexos-base/50">
            {step === 'configure' && (
              <>
                <button
                  onClick={onClose}
                  className="flex items-center gap-1.5 text-sm text-nexos-text-secondary hover:text-nexos-text-primary transition-colors"
                >
                  <ChevronLeft className="w-4 h-4" />
                  Cancel
                </button>
                <button
                  onClick={() => setStep('confirm')}
                  className="flex items-center gap-1.5 px-5 py-2 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90"
                >
                  Review
                  <ChevronRight className="w-4 h-4" />
                </button>
              </>
            )}
            {step === 'confirm' && (
              <>
                <button
                  onClick={() => setStep('configure')}
                  className="flex items-center gap-1.5 text-sm text-nexos-text-secondary hover:text-nexos-text-primary transition-colors"
                >
                  <ChevronLeft className="w-4 h-4" />
                  Back
                </button>
                <button
                  onClick={handleInstall}
                  disabled={isPrivileged && !privilegedConfirmed}
                  className="px-5 py-2 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90 disabled:opacity-40 disabled:cursor-not-allowed"
                >
                  Install
                </button>
              </>
            )}
            {step === 'success' && (
              <button
                onClick={onClose}
                className="w-full py-2.5 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90"
              >
                Done
              </button>
            )}
            {step === 'error' && (
              <>
                <button
                  onClick={onClose}
                  className="text-sm text-nexos-text-secondary hover:text-nexos-text-primary transition-colors"
                >
                  Close
                </button>
                <button
                  onClick={() => setStep('configure')}
                  className="px-5 py-2 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90"
                >
                  Try Again
                </button>
              </>
            )}
          </div>
        </div>
      </div>
    </>
  )
}
