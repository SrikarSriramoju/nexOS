import { FolderKanban } from 'lucide-react'

export function FilesPage() {
  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-nexos-text-primary">Files</h1>
        <p className="text-nexos-text-secondary mt-1">Sandboxed file manager</p>
      </div>
      <div className="bg-nexos-surface border border-nexos-border rounded-xl p-12 text-center">
        <FolderKanban className="w-12 h-12 text-nexos-text-secondary mx-auto mb-3" />
        <p className="text-nexos-text-primary font-medium">File manager coming in Phase 4</p>
        <p className="text-nexos-text-secondary text-sm mt-1">
          PathSandbox is already in place to keep operations within the configured root.
        </p>
      </div>
    </div>
  )
}
