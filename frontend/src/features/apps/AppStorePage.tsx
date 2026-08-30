import { useState, useMemo } from 'react'
import { Search, RefreshCw, Loader2, AlertCircle, Package } from 'lucide-react'
import { useCatalog, useInstalledApps } from './hooks'
import { AppCard } from './AppCard'
import { AppDetailDrawer } from './AppDetailDrawer'
import type { CatalogEntry } from './api'

const CATEGORIES = ['All', 'Media', 'Networking', 'Dev Tools', 'Productivity', 'Databases']

export function AppStorePage() {
  const [search, setSearch] = useState('')
  const [selectedCategory, setSelectedCategory] = useState('All')
  const [selectedApp, setSelectedApp] = useState<CatalogEntry | null>(null)

  const catalog = useCatalog()
  const installed = useInstalledApps()

  const installedAppIds = useMemo(
    () => new Set(installed.data?.map((a) => a.appId) ?? []),
    [installed.data]
  )

  const filtered = useMemo(() => {
    if (!catalog.data) return []
    return catalog.data.filter((app) => {
      const matchSearch =
        !search ||
        app.name.toLowerCase().includes(search.toLowerCase()) ||
        app.description.toLowerCase().includes(search.toLowerCase())
      const matchCat =
        selectedCategory === 'All' || app.category === selectedCategory
      return matchSearch && matchCat
    })
  }, [catalog.data, search, selectedCategory])

  return (
    <div className="space-y-6">
      {/* Page header */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">App Store</h1>
          <p className="text-nexos-text-secondary mt-1">
            {catalog.data
              ? `${catalog.data.length} apps available`
              : 'Loading catalog…'}
          </p>
        </div>
        <button
          onClick={() => catalog.refetch()}
          className="flex items-center gap-2 text-sm text-nexos-text-secondary hover:text-nexos-text-primary transition-colors"
        >
          <RefreshCw className={`w-4 h-4 ${catalog.isFetching ? 'animate-spin' : ''}`} />
          Refresh
        </button>
      </div>

      {/* Search + filters */}
      <div className="flex flex-col sm:flex-row gap-3">
        <div className="relative flex-1">
          <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-nexos-text-secondary" />
          <input
            type="text"
            placeholder="Search apps…"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="w-full pl-10 pr-4 py-2.5 bg-nexos-surface border border-nexos-border rounded-lg text-sm text-nexos-text-primary placeholder:text-nexos-text-secondary focus:outline-none focus:border-nexos-accent transition-colors"
          />
        </div>
        <div className="flex gap-2 flex-wrap">
          {CATEGORIES.map((cat) => (
            <button
              key={cat}
              onClick={() => setSelectedCategory(cat)}
              className={`px-3 py-2 rounded-lg text-sm font-medium transition-colors ${
                selectedCategory === cat
                  ? 'bg-nexos-accent text-white'
                  : 'bg-nexos-surface border border-nexos-border text-nexos-text-secondary hover:text-nexos-text-primary'
              }`}
            >
              {cat}
            </button>
          ))}
        </div>
      </div>

      {/* Catalog grid or loading/error */}
      {catalog.isLoading || installed.isLoading ? (
        <div className="flex items-center justify-center h-64">
          <Loader2 className="w-8 h-8 text-nexos-accent animate-spin" />
        </div>
      ) : catalog.isError ? (
        <div className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-8 text-center">
          <AlertCircle className="w-12 h-12 text-nexos-danger mx-auto mb-3" />
          <p className="text-nexos-text-primary font-medium">Failed to load catalog</p>
          <p className="text-nexos-text-secondary text-sm mt-2">
            {(catalog.error as Error)?.message ?? 'Unknown error'}
          </p>
          <button
            onClick={() => catalog.refetch()}
            className="mt-4 px-4 py-2 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90"
          >
            Retry
          </button>
        </div>
      ) : filtered.length === 0 ? (
        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-12 text-center">
          <Package className="w-12 h-12 text-nexos-text-secondary mx-auto mb-3" />
          <p className="text-nexos-text-primary font-medium">
            {search ? 'No apps match your search' : 'No apps in this category'}
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-4">
          {filtered.map((app) => (
            <AppCard
              key={app.id}
              app={app}
              installed={installedAppIds.has(app.id)}
              onClick={() => setSelectedApp(app)}
            />
          ))}
        </div>
      )}

      {/* Detail drawer */}
      <AppDetailDrawer
        appId={selectedApp?.id ?? null}
        onClose={() => setSelectedApp(null)}
      />
    </div>
  )
}
