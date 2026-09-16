import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { Download, File, Folder, FolderPlus, RefreshCw, Trash2, Upload } from 'lucide-react'
import { filesApi, type FileInfo } from './api'
import { useCreateFolder, useDelete, useFiles, useRename, useUpload } from './hooks'

export function FilesPage() {
  const location = useLocation()
  const path = location.pathname.replace(/^\/files/, '') || '/'
  const fileInputRef = useRef<HTMLInputElement>(null)
  const [folderName, setFolderName] = useState('')
  const [deleteTarget, setDeleteTarget] = useState<FileInfo | null>(null)
  const [renaming, setRenaming] = useState<{ from: string; name: string } | null>(null)
  const [renameValue, setRenameValue] = useState('')

  const { data: files, isLoading, refetch } = useFiles(path)
  const uploadMutation = useUpload()
  const createFolderMutation = useCreateFolder()
  const deleteMutation = useDelete()
  const renameMutation = useRename()

  const breadcrumbs = useMemo(() => {
    const crumbs: { path: string; label: string }[] = [{ path: '/', label: 'ROOT' }]
    if (path === '/') return crumbs
    const segs = path.split('/').filter(Boolean)
    let cur = ''
    for (const s of segs) {
      cur += '/' + s
      crumbs.push({ path: cur, label: s })
    }
    return crumbs
  }, [path])

  const handleFileChange = useCallback(
    async (e: React.ChangeEvent<HTMLInputElement>) => {
      const file = e.target.files?.[0]
      if (!file) return
      try {
        await uploadMutation.mutateAsync({
          file,
          relativePath: path === '/' ? '' : path,
        })
      } finally {
        if (fileInputRef.current) fileInputRef.current.value = ''
      }
    },
    [path, uploadMutation]
  )

  const handleCreateFolder = useCallback(async () => {
    const name = folderName.trim()
    if (!name) return
    const target = path === '/' ? '' : path
    const folderPath = target ? `${target}/${name}` : name
    createFolderMutation.mutate(folderPath, {
      onSuccess: () => setFolderName(''),
    })
  }, [folderName, path, createFolderMutation])

  const handleDelete = useCallback(() => {
    if (!deleteTarget) return
    deleteMutation.mutate(
      { path: deleteTarget.path, recursive: deleteTarget.isDir },
      { onSuccess: () => setDeleteTarget(null) }
    )
  }, [deleteTarget, deleteMutation])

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

  const handleDownload = useCallback((filePath: string) => {
    window.location.assign(filesApi.download(filePath))
  }, [])

  useEffect(() => {
    if (uploadMutation.isSuccess || createFolderMutation.isSuccess || deleteMutation.isSuccess || renameMutation.isSuccess) {
      void refetch()
    }
  }, [uploadMutation.isSuccess, createFolderMutation.isSuccess, deleteMutation.isSuccess, renameMutation.isSuccess, refetch])

  const directories = files?.filter((f) => f.isDirectory) ?? []
  const regularFiles = files?.filter((f) => !f.isDirectory) ?? []

  const actionError =
    uploadMutation.error ||
    createFolderMutation.error ||
    renameMutation.error ||
    deleteMutation.error

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-nexos-text-primary flex items-center gap-2">
            <Folder className="w-6 h-6 text-nexos-accent" />
            Files
          </h1>
        </div>
        <button className="text-nexos-text-secondary hover:text-nexos-text-primary" onClick={() => void refetch()}>
          <RefreshCw className="w-5 h-5" />
        </button>
      </div>

      {/* The remainder of the existing render is intentionally kept below the
          state/action logic. */}
      <div className="text-sm text-nexos-text-secondary">
        {breadcrumbs.map((crumb, index) => (
          <span key={crumb.path}>
            {index > 0 && ' / '}
            {crumb.label}
          </span>
        ))}
      </div>

      <div className="flex flex-wrap gap-3">
        <input ref={fileInputRef} type="file" className="hidden" onChange={handleFileChange} />
        <button className="px-4 py-2 rounded-lg bg-nexos-accent text-white flex items-center gap-2" onClick={() => fileInputRef.current?.click()}>
          <Upload className="w-4 h-4" /> Upload File
        </button>
        <input
          value={folderName}
          onChange={(e) => setFolderName(e.target.value)}
          placeholder="New folder name"
          className="px-3 py-2 rounded-lg bg-nexos-surface border border-nexos-border text-nexos-text-primary"
        />
        <button className="px-4 py-2 rounded-lg border border-nexos-border text-nexos-text-primary flex items-center gap-2" onClick={handleCreateFolder}>
          <FolderPlus className="w-4 h-4" /> New Folder
        </button>
      </div>

      {actionError && <p className="text-sm text-nexos-error">{String(actionError)}</p>}
      {isLoading ? <p className="text-nexos-text-secondary">Loading...</p> : (
        <div className="space-y-2">
          {[...directories, ...regularFiles].map((file) => (
            <div key={file.relativePath} className="flex items-center justify-between p-3 rounded-lg bg-nexos-surface border border-nexos-border">
              <span className="text-nexos-text-primary">{file.name}</span>
              <div className="flex gap-2">
                {!file.isDirectory && <button onClick={() => handleDownload(file.relativePath)} title="Download"><Download className="w-4 h-4" /></button>}
                <button onClick={() => startRename(file)} title="Rename">Rename</button>
                <button onClick={() => setDeleteTarget(file)} title="Delete"><Trash2 className="w-4 h-4" /></button>
              </div>
            </div>
          ))}
        </div>
      )}

      {renaming && (
        <div className="flex gap-2">
          <input value={renameValue} onChange={(e) => setRenameValue(e.target.value)} className="px-3 py-2 rounded-lg bg-nexos-surface border border-nexos-border" />
          <button onClick={commitRename}>Save</button>
          <button onClick={() => setRenaming(null)}>Cancel</button>
        </div>
      )}
      {deleteTarget && (
        <div className="flex gap-2">
          <span>Delete {deleteTarget.name}?</span>
          <button onClick={handleDelete}>Confirm</button>
          <button onClick={() => setDeleteTarget(null)}>Cancel</button>
        </div>
      )}
    </div>
  )
}
