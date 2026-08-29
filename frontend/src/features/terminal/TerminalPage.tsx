import { Terminal } from 'lucide-react'

export function TerminalPage() {
  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-nexos-text-primary">Terminal</h1>
        <p className="text-nexos-text-secondary mt-1">Browser-based shell</p>
      </div>
      <div className="bg-nexos-surface border border-nexos-border rounded-xl p-12 text-center">
        <Terminal className="w-12 h-12 text-nexos-text-secondary mx-auto mb-3" />
        <p className="text-nexos-text-primary font-medium">Web terminal coming in Phase 4</p>
        <p className="text-nexos-text-secondary text-sm mt-1">
          Will use xterm.js + WebSocket + PTY (never root by default).
        </p>
      </div>
    </div>
  )
}
