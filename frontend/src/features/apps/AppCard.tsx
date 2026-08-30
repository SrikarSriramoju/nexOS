import { Package, Download } from 'lucide-react'
import type { CatalogEntry } from './api'

interface AppCardProps {
  app: CatalogEntry
  installed?: boolean
  onClick: () => void
}

/**
 * Card in the App Store grid. Clicking it opens the detail drawer, which
 * leads to the install wizard. If `installed` is true, the Install button
 * is replaced with a disabled "Installed" pill.
 */
export function AppCard({ app, installed = false, onClick }: AppCardProps) {
  return (
    <button
      onClick={onClick}
      className="group bg-nexos-surface border border-nexos-border rounded-xl p-5 text-left transition-all hover:border-nexos-accent/60 hover:bg-nexos-elevated hover:shadow-lg hover:shadow-nexos-accent/5"
    >
      <div className="flex items-start gap-4 mb-3">
        <div className="w-12 h-12 rounded-lg bg-nexos-elevated flex items-center justify-center flex-shrink-0 overflow-hidden">
          {app.icon ? (
            <img
              src={app.icon}
              alt={app.name}
              className="w-8 h-8 object-contain"
              onError={(e) => {
                // Fallback to icon if image fails to load
                e.currentTarget.style.display = 'none'
                e.currentTarget.nextElementSibling?.classList.remove('hidden')
              }}
            />
          ) : null}
          <Package className={`w-6 h-6 text-nexos-accent ${app.icon ? 'hidden' : ''}`} />
        </div>
        <div className="flex-1 min-w-0">
          <h3 className="text-base font-semibold text-nexos-text-primary truncate">
            {app.name}
          </h3>
          <p className="text-xs text-nexos-text-secondary mt-0.5">v{app.version}</p>
        </div>
      </div>

      <p className="text-sm text-nexos-text-secondary line-clamp-2 mb-3 min-h-[2.5rem]">
        {app.description}
      </p>

      <div className="flex items-center justify-between">
        <span className="text-xs px-2 py-1 rounded-full bg-nexos-elevated text-nexos-text-secondary">
          {app.category}
        </span>
        {installed ? (
          <span className="text-xs px-2 py-1 rounded-full bg-nexos-success/20 text-nexos-success font-medium">
            Installed
          </span>
        ) : (
          <span className="flex items-center gap-1.5 text-xs font-medium text-nexos-accent opacity-0 group-hover:opacity-100 transition-opacity">
            <Download className="w-3.5 h-3.5" />
            Install
          </span>
        )}
      </div>
    </button>
  )
}
