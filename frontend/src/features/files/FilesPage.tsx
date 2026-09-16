import { useState, useMemo, useRef, useCallback } from 'react'
import { Folder, File, Plus, RefreshCw, Loader2, AlertCircle, Upload, Trash2 } from 'lucide-react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { filesApi, type FileInfo } from '@/shared/api/files'

function formatBytes(bytes: number): string {
  if (!bytes) return '—'
  const k = 1024
  const sizes = ['B', 'KB', 'MB', 'GB', 'TB']
  const i = Math.floor(Math.log(bytes) / Math.log(k))
  return `${(bytes / Math.pow(k, i)).toFixed(1)} ${sizes[i]}`
}

function formatDate(iso: string): string {
  return new Date(iso).toLocaleDateString(undefined, {
    year: 'numeric', month: 'short', day: 'numeric',
  })
}

export function FilesPage() {
  const [path, setPath] = useState('/')
  const [folderName, setFolderName] = useState('')
  const [deleteTarget, setDeleteTarget] = useState<{ path: string; isDir: boolean } | null>(null)
  const [renaming, setRenaming] = useState<{ from: string; name: string } | null>(null)
  const [renameValue, setRenameValue] = useState('')

  const fileInputRef = useRef<HTMLInputElement>(null)
  const queryClient = useQueryClient()

  const queryKey = ['files', path] as const

  const { data: files, isLoading, isError, error } = useQuery({
    queryKey,
    queryFn: () => filesApi.list({ path: path === '/' ? '' : path }),
    staleTime: 30_000,
  })

  const invalidate = () => queryClient.invalidateQueries({ queryKey: ['files'] })

  // ── Mutations ──────────────────────────────────────────────────────────────

  const uploadMutation = useMutation({
    mutationFn: ({ file, relativePath }: { file: File; relativePath: string }) =>
      filesApi.upload(relativePath, file),
    onSuccess: invalidate,
  })

  const createFolderMutation = useMutation({
    mutationFn: (fullPath: string) => filesApi.createFolder(fullPath),
    onSuccess: invalidate,
  })

  const renameMutation = useMutation({
    mutationFn: (body: { from: string; to: string }) => filesApi.move(body),
    onSuccess: invalidate,
  })

  const deleteMutation = useMutation({
    mutationFn: (body: { path: string; recursive: boolean }) => filesApi.delete(body),
    onSuccess: invalidate,
  })

  // ── Navigation ─────────────────────────────────────────────────────────────

  const breadcrumbs = useMemo<{ path: string; label: string }[]>(() => {
    if (path === '/') return [{ path: '/', label: 'ROOT' }]
    const segs = path.split('/').filter(Boolean)
    const crumbs: { path: string; label: string }[] = [{ path: '/', label: 'ROOT' }]
    let cur = ''
    for (const s of segs) {
      cur += '/' + s
      crumbs.push({ path: cur, label: s })
    }
    return crumbs
  }, [path])

  // ── Upload ─────────────────────────────────────────────────────────────────

  const handleFileChange = useCallback(
    async (e: React.ChangeEvent<HTMLInputElement>) => {
      const file = e.target.files?.[0]
      if (!file) return
      try {
        await uploadMutation.mutateAsync({
          file,
          relativePath: path === '/' ? '' : path,
        })
      } catch (err) {
        // mutation.error surfaces below
      } finally {
        if (fileInputRef.current) fileInputRef.current.value = ''
      }
    },
    [path, uploadMutation]
  )

  // ── Create directory ───────────────────────────────────────────────────────

  const handleCreateFolder = useCallback(async () => {
    const name = folderName.trim()
    if (!name) return
    const target = path === '/' ? '' : path
    const folderPath = target ? `${target}/${name}` : name
    createFolderMutation.mutate(folderPath, {
      onSuccess: () => setFolderName(''),
    })
  }, [folderName, path, createFolderMutation])

  // ── Delete ─────────────────────────────────────────────────────────────────

  const handleDelete = useCallback(() => {
    if (!deleteTarget) return
    deleteMutation.mutate(
      { path: deleteTarget.path, recursive: deleteTarget.isDir },
      { onSuccess: () => setDeleteTarget(null) }
    )
  }, [deleteTarget, deleteMutation])

  // ── Rename ─────────────────────────────────────────────────────────────────

  const startRename = (file: FileInfo) => {
    setRenaming({ from: file.relativePath, name: file.name })
    setRenameValue(file.name)
  }

  const commitRename = useCallback(() => {
    if (!renaming || !renameValue.trim()) return
    const parent = renaming.from.includes('/')
      ? renaming.from.slice(0, renaming.from.lastIndexOf('/'))
      : ''
    const newPath = parent ? `${parent}/${renameValue.trim()}` : renameValue.trim()
    renameMutation.mutate(
      { from: renaming.from, to: newPath },
      {
        onSuccess: () => {
          setRenaming(null)
          setRenameValue('')
        },
      }
    )
  }, [renaming, renameValue, renameMutation])

  // ── Download ───────────────────────────────────────────────────────────────

  const handleDownload = (filePath: string) => {
    window.location.href = filesApi.download(filePath)
  }

  // ── Render ─────────────────────────────────────────────────────────────────

  const directories = files?.filter((f) => f.isDirectory) ?? []
  const regularFiles = files?.filter((f) => !f.isDirectory) ?? []

  const actionError =
    uploadMutation.error ||
    createFolderMutation.error ||
    renameMutation.error ||
    deleteMutation.error

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-3">
          <Folder className="w-6 h-6 text-nexos-accent" />
          <h1 className="text-2xl font-bold text-nexos-text-primary">Files</h1>
        </div>
        <button
          onClick={invalidate}
          className="flex items-center gap-2 text-sm text-nexos-text-secondary hover:text-nexos-text-primary transition-colors"
        >
          <RefreshCw className="w-4 h-4" />
          Refresh
        </button>
      </div>

      {/* Breadcrumb */}
      <nav className="flex flex-wrap items-center gap-1.5 bg-nexos-surface border border-nexos-border rounded-lg px-3 py-2">
        {breadcrumbs.map((crumb, i) => (
          <span key={crumb.path} className="flex items-center gap-1.5">
            {i > 0 && <span className="text-nexos-text-secondary">/</span>}
            <button
              className={`px-2 py-0.5 rounded text-sm transition-colors ${
                i === breadcrumbs.length - 1
                  ? 'bg-nexos-accent text-white'
                  : 'text-nexos-text-secondary hover:text-nexos-text-primary'
              }`}
              onClick={() => setPath(crumb.path)}
            >
              {crumb.label}
            </button>
          </span>
        ))}
      </nav>

      {/* Toolbar: upload + create folder */}
      <div className="flex flex-wrap items-center gap-3">
        <input
          ref={fileInputRef}
          type="file"
          className="hidden"
          onChange={handleFileChange}
        />
        <button
          onClick={() => fileInputRef.current?.click()}
          disabled={uploadMutation.isPending}
          className="flex items-center gap-2 px-4 py-2 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90 disabled:opacity-50 transition-colors"
        >
          <Upload className="w-4 h-4" />
          {uploadMutation.isPending ? 'Uploading…' : 'Upload File'}
        </button>

        <div className="flex items-center gap-2">
          <input
            type="text"
            placeholder="New folder name"
            value={folderName}
            onChange={(e) => setFolderName(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && handleCreateFolder()}
            className="px-3 py-2 bg-nexos-surface border border-nexos-border rounded-lg text-sm text-nexos-text-primary placeholder:text-nexos-text-secondary focus:outline-none focus:border-nexos-accent transition-colors w-44"
          />
          <button
            onClick={handleCreateFolder}
            disabled={createFolderMutation.isPending}
            className="flex items-center gap-2 px-4 py-2 border border-nexos-border rounded-lg text-sm text-nexos-text-primary hover:bg-nexos-surface transition-colors disabled:opacity-50"
          >
            <Plus className="w-4 h-4" />
            {createFolderMutation.isPending ? 'Creating…' : 'New Folder'}
          </button>
        </div>

        {actionError && (
          <span className="text-sm text-nexos-danger">{actionError.message}</span>
        )}
      </div>

      {/* Content */}
      {isLoading ? (
        <div className="flex items-center justify-center h-48">
          <Loader2 className="w-8 h-8 text-nexos-accent animate-spin" />
        </div>
      ) : isError ? (
        <div className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-8 text-center">
          <AlertCircle className="w-10 h-10 text-nexos-danger mx-auto mb-3" />
          <p className="text-nexos-text-primary font-medium">Failed to load files</p>
          <p className="text-nexos-text-secondary text-sm mt-1">
            {(error as Error)?.message ?? 'Unknown error'}
          </p>
          <button onClick={invalidate}
            className="mt-4 px-4 py-2 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90">
            Retry
          </button>
        </div>
      ) : files?.length === 0 ? (
        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-12 text-center">
          <Folder className="w-12 h-12 text-nexos-text-secondary mx-auto mb-3" />
          <p className="text-nexos-text-primary font-medium">This folder is empty</p>
          <p className="text-nexos-text-secondary text-sm mt-1">Upload a file or create a folder to get started.</p>
        </div>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-nexos-border">
          <table className="w-full text-sm">
            <thead>
              <tr className="bg-nexos-surface text-left text-nexos-text-secondary border-b border-nexos-border">
                <th className="px-4 py-3 font-medium w-8"></th>
                <th className="px-4 py-3 font-medium">Name</th>
                <th className="px-4 py-3 font-medium">Size</th>
                <th className="px-4 py-3 font-medium">Modified</th>
                <th className="px-4 py-3 font-medium text-right">Actions</th>
              </tr>
            </thead>
            <tbody>
              {/* Up one level */}
              {path !== '/' && (
                <tr
                  className="border-b border-nexos-border/50 hover:bg-nexos-surface/50 cursor-pointer"
                  onClick={() => {
                    const segs = path.split('/').filter(Boolean)
                    setPath(segs.length > 1 ? '/' + segs.slice(0, -1).join('/') : '/')
                  }}
                >
                  <td className="px-4 py-3"><Folder className="w-4 h-4 text-nexos-text-secondary" /></td>
                  <td className="px-4 py-3 text-nexos-accent font-medium">..</td>
                  <td className="px-4 py-3 text-nexos-text-secondary"></td>
                  <td className="px-4 py-3 text-nexos-text-secondary"></td>
                  <td className="px-4 py-3"></td>
                </tr>
              )}
              {directories.map((dir) => (
                <RenameRow
                  key={dir.relativePath}
                  file={dir}
                  renaming={renaming}
                  renameValue={renameValue}
                  onStartRename={startRename}
                  onRenameChange={setRenameValue}
                  onCommitRename={commitRename}
                  onCancelRename={() => { setRenaming(null); setRenameValue('') }}
                  onNavigate={() => setPath(dir.relativePath === '/' ? '/' : dir.relativePath)}
                  onDelete={() => setDeleteTarget({ path: dir.relativePath, isDir: true })}
                  isDir
                />
              ))}
              {regularFiles.map((file) => (
                <RenameRow
                  key={file.relativePath}
                  file={file}
                  renaming={renaming}
                  renameValue={renameValue}
                  onStartRename={startRename}
                  onRenameChange={setRenameValue}
                  onCommitRename={commitRename}
                  onCancelRename={() => { setRenaming(null); setRenameValue('') }}
                  onDownload={() => handleDownload(file.relativePath)}
                  onDelete={() => setDeleteTarget({ path: file.relativePath, isDir: false })}
                />
              ))}
            </tbody>
          </table>
        </div>
      )}

      {/* Delete confirmation dialog */}
      {deleteTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50">
          <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6 w-full max-w-sm mx-4 shadow-2xl">
            <h2 className="text-lg font-bold text-nexos-text-primary mb-2">Confirm Delete</h2>
            <p className="text-nexos-text-secondary text-sm mb-4">
              {deleteTarget.isDir
                ? `Delete folder "${deleteTarget.path}" and all its contents?`
                : `Delete file "${deleteTarget.path}"?`}
            </p>
            <div className="flex gap-3 justify-end">
              <button
                onClick={() => setDeleteTarget(null)}
                className="px-4 py-2 border border-nexos-border rounded-lg text-sm text-nexos-text-primary hover:bg-nexos-surface transition-colors"
              >
                Cancel
              </button>
              <button
                onClick={handleDelete}
                className="px-4 py-2 bg-nexos-danger text-white rounded-lg text-sm font-medium hover:opacity-90 transition-colors"
              >
                Delete
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

// ── Row sub-component ────────────────────────────────────────────────────────

interface RenameRowProps {
  file: FileInfo
  renaming: { from: string; name: string } | null
  renameValue: string
  onStartRename: (f: FileInfo) => void
  onRenameChange: (v: string) => void
  onCommitRename: () => void
  onCancelRename: () => void
  onNavigate?: () => void
  onDownload?: () => void
  onDelete: () => void
  isDir?: boolean
}

function RenameRow({
  file,
  renaming,
  renameValue,
  onStartRename,
  onRenameChange,
  onCommitRename,
  onCancelRename,
  onNavigate,
  onDownload,
  onDelete,
  isDir = false,
}: RenameRowProps) {
  const isThis = renaming?.from === file.relativePath

  return (
    <tr className="border-b border-nexos-border/50 hover:bg-nexos-surface/50 group">
      <td className="px-4 py-3">
        {isDir
          ? <Folder className="w-4 h-4 text-nexos-accent" />
          : <File className="w-4 h-4 text-nexos-text-secondary" />}
      </td>
      <td className="px-4 py-3">
        {isThis ? (
          <input
            autoFocus
            value={renameValue}
            onChange={(e) => onRenameChange(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') onCommitRename()
              if (e.key === 'Escape') onCancelRename()
            }}
            className="px-2 py-1 bg-nexos-surface border border-nexos-accent rounded text-nexos-text-primary text-sm focus:outline-none w-48"
          />
        ) : (
          <span
            className={`font-medium cursor-pointer hover:text-nexos-accent transition-colors ${
              isDir ? 'text-nexos-text-primary' : 'text-nexos-text-primary'
            }`}
            onClick={isDir ? onNavigate : onDownload}
          >
            {file.name}
          </span>
        )}
      </td>
      <td className="px-4 py-3 text-nexos-text-secondary">{formatBytes(file.size)}</td>
      <td className="px-4 py-3 text-nexos-text-secondary">{formatDate(file.lastModified)}</td>
      <td className="px-4 py-3 text-right">
        <div className="flex items-center justify-end gap-1 opacity-0 group-hover:opacity-100 transition-opacity">
          {isThis ? (
            <>
              <button onClick={onCommitRename}
                className="p-1.5 text-nexos-accent hover:bg-nexos-accent/10 rounded transition-colors">
                <span className="text-xs font-bold">✓</span>
              </button>
              <button onClick={onCancelRename}
                className="p-1.5 text-nexos-text-secondary hover:bg-nexos-surface rounded transition-colors">
                <span className="text-xs">✕</span>
              </button>
            </>
          ) : (
            <>
              <button onClick={() => onStartRename(file)}
                className="p-1.5 text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-surface rounded transition-colors"
                title="Rename">
                <span className="text-xs font-medium">Rename</span>
              </button>
              <button onClick={onDelete}
                className="p-1.5 text-nexos-text-secondary hover:text-nexos-danger hover:bg-nexos-danger/10 rounded transition-colors"
                title="Delete">
                <Trash2 className="w-3.5 h-3.5" />
              </button>
            </>
          )}
        </div>
      </td>
    </tr>
  )
}
