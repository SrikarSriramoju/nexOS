import { useEffect, useRef } from 'react'
import { X, RefreshCw, Loader2 } from 'lucide-react'
import { useContainerLogs } from './hooks'

interface ContainerLogsModalProps {
  containerId: string | null
  containerName: string
  onClose: () => void
}

export function ContainerLogsModal({ containerId, containerName, onClose }: ContainerLogsModalProps) {
  const { data, isLoading, isFetching, refetch } = useContainerLogs(containerId, 200)
  const scrollRef = useRef<HTMLPreElement>(null)

  // Auto-scroll to bottom on new data
  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight
    }
  }, [data])

  if (!containerId) return null

  return (
    <div className="fixed inset-0 z-50 flex items-stretch justify-end">
      {/* Backdrop */}
      <div className="absolute inset-0 bg-black/50 backdrop-blur-sm" onClick={onClose} />

      {/* Slide-over panel */}
      <div className="relative flex flex-col w-full max-w-2xl bg-nexos-base border-l border-nexos-border shadow-2xl">
        {/* Header */}
        <div className="flex items-center justify-between px-5 py-4 border-b border-nexos-border">
          <div>
            <h2 className="text-sm font-semibold text-nexos-text-primary">Logs</h2>
            <p className="text-xs text-nexos-text-secondary font-mono mt-0.5">{containerName}</p>
          </div>
          <div className="flex items-center gap-2">
            <button
              onClick={() => refetch()}
              disabled={isFetching}
              className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors"
              title="Refresh logs"
            >
              {isFetching
                ? <Loader2 className="w-4 h-4 animate-spin" />
                : <RefreshCw className="w-4 h-4" />
              }
            </button>
            <button
              onClick={onClose}
              className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors"
              title="Close"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Log content */}
        <div className="flex-1 overflow-y-auto">
          {isLoading ? (
            <div className="flex items-center justify-center h-32">
              <Loader2 className="w-6 h-6 text-nexos-accent animate-spin" />
            </div>
          ) : data?.logs ? (
            <pre className="p-5 text-xs font-mono text-nexos-text-primary leading-relaxed whitespace-pre-wrap break-all">
              {data.logs}
            </pre>
          ) : (
            <div className="flex items-center justify-center h-32 text-nexos-text-secondary text-sm">
              No logs available
            </div>
          )}
        </div>
      </div>
    </div>
  )
}
