import { useState, useEffect, useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import {
  FolderKanban,
  File,
  Plus,
  Upload,
  Download,
  Trash2,
  Edit2,
  Copy,
  Move,
  Search,
  ChevronLeft,
  Grid,
  List,
  Loader2,
  AlertCircle,
  Check,
  X,
  MoreVertical,
} from 'lucide-react'
import { useAuthStore } from '../../stores/auth.js'
import { apiClient, handleApiError } from '../../shared/api/client.js'

export function FilesPage() {
  const navigate = useNavigate()
  const { accessToken } = useAuthStore()
  const [currentPath, setCurrentPath] = useState('/DATA')
  const [items, setItems] = useState([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [viewMode, setViewMode] = useState('grid')
  const [showNewFolderModal, setShowNewFolderModal] = useState(false)
  const [newFolderName, setNewFolderName] = useState('')
  const [showUploadModal, setShowUploadModal] = useState(false)
  const [uploadFiles, setUploadFiles] = useState([])
  const [uploadProgress, setUploadProgress] = useState(0)
  const [selectedItems, setSelectedItems] = useState(new Set())
  const [contextMenu, setContextMenu] = useState({ visible: false, x: 0, y: 0, item: null })
  const [displayPath, setDisplayPath] = useState('/DATA')
  const [renameState, setRenameState] = useState({ active: false, item: null, name: '' })

  const fetchDirectory = useCallback(async (path) => {
    setLoading(true)
    setError('')
    try {
      const response = await apiClient.get('/api/files', {
        params: { path },
      })
      setItems(response.data)
      setCurrentPath(path)
      setDisplayPath(path)
      setSelectedItems(new Set())
    } catch (err) {
      setError(err.message || 'Failed to load directory')
      handleApiError(err)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    fetchDirectory('/DATA')
  }, [fetchDirectory])

  const handleNavigate = (path) => {
    fetchDirectory(path)
  }

  const handleGoUp = () => {
    if (currentPath !== '/DATA') {
      const parentPath = currentPath.substring(0, currentPath.lastIndexOf('/')) || '/DATA'
      fetchDirectory(parentPath)
    }
  }

  const handleCreateFolder = async (e) => {
    e.preventDefault()
    if (!newFolderName.trim()) return

    try {
      await apiClient.post('/api/files/directory', {
        path: currentPath,
        name: newFolderName.trim(),
      })
      setShowNewFolderModal(false)
      setNewFolderName('')
      fetchDirectory(currentPath)
    } catch (err) {
      setError(err.message || 'Failed to create folder')
    }
  }

  const handleDelete = async (item) => {
    if (!window.confirm(`Delete "${item.name}"? This cannot be undone.`)) return

    try {
      await apiClient.delete('/api/files', {
        data: { path: item.path },
      })
      fetchDirectory(currentPath)
    } catch (err) {
      setError(err.message || 'Failed to delete')
    }
  }

  const handleDownload = (item) => {
    const url = `/api/files/download?path=${encodeURIComponent(item.path)}`
    const a = document.createElement('a')
    a.href = url
    a.download = item.name
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
  }

  const handleUpload = async (files) => {
    if (files.length === 0) return

    setUploadProgress(0)
    const formData = new FormData()
    files.forEach(file => formData.append('files', file))
    formData.append('path', currentPath)

    try {
      await apiClient.post('/api/files/upload', formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
        onUploadProgress: (progressEvent) => {
          const percent = Math.round((progressEvent.loaded * 100) / progressEvent.total)
          setUploadProgress(percent)
        },
      })
      setShowUploadModal(false)
      setUploadFiles([])
      setUploadProgress(0)
      fetchDirectory(currentPath)
    } catch (err) {
      setError(err.message || 'Upload failed')
      setUploadProgress(0)
    }
  }

  const handleFileSelect = (e) => {
    const files = Array.from(e.target.files)
    setUploadFiles(files)
    setShowUploadModal(true)
  }

  const handleContextMenu = (e, item) => {
    e.preventDefault()
    setContextMenu({
      visible: true,
      x: e.clientX,
      y: e.clientY,
      item,
    })
  }

  useEffect(() => {
    const handleClick = () => setContextMenu({ ...contextMenu, visible: false })
    document.addEventListener('click', handleClick)
    return () => document.removeEventListener('click', handleClick)
  }, [contextMenu])

  const breadcrumbs = displayPath.split('/').filter(Boolean)
  const pathParts = ['DATA', ...breadcrumbs.slice(1)]

  const formatSize = (bytes) => {
    if (bytes === 0) return '0 B'
    const k = 1024
    const sizes = ['B', 'KB', 'MB', 'GB', 'TB']
    const i = Math.floor(Math.log(bytes) / Math.log(k))
    return `${parseFloat((bytes / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`
  }

  const formatDate = (timestamp) => {
    return new Date(timestamp).toLocaleDateString('en-US', {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    })
  }

  return (
    <div className="h-full flex flex-col">
      {/* Toolbar */}
      <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-4 p-4 bg-nexos-surface border-b border-nexos-border">
        {/* Breadcrumbs */}
        <div className="flex items-center gap-1 overflow-x-auto pb-2 sm:pb-0">
          <button
            onClick={handleGoUp}
            disabled={currentPath === '/DATA'}
            className="p-1.5 text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated rounded-lg transition-colors disabled:opacity-50"
            aria-label="Go up"
          >
            <ChevronLeft className="w-4 h-4" />
          </button>
          <span className="text-nexos-text-secondary px-1">/</span>
          <button
            onClick={() => fetchDirectory('/DATA')}
            className="px-2 py-1 text-sm font-medium text-nexos-text-primary hover:bg-nexos-elevated rounded transition-colors"
          >
            DATA
          </button>
          {pathParts.slice(1).map((part, index) => (
            <span key={index} className="flex items-center gap-1">
              <span className="text-nexos-text-secondary">/</span>
              <button
                onClick={() => {
                  const path = '/DATA/' + pathParts.slice(1, index + 2).join('/')
                  fetchDirectory(path)
                }}
                className="px-2 py-1 text-sm text-nexos-text-primary hover:bg-nexos-elevated rounded transition-colors truncate max-w-[150px]"
              >
                {part}
              </button>
            </span>
          ))}
        </div>

        {/* Actions */}
        <div className="flex items-center gap-2">
          <div className="relative">
            <input
              type="file"
              id="file-upload"
              multiple
              onChange={handleFileSelect}
              className="sr-only"
            />
            <button
              onClick={() => document.getElementById('file-upload').click()}
              className="flex items-center gap-2 px-3 py-2 bg-nexos-accent text-white rounded-lg hover:bg-nexos-accent/90 transition-colors"
            >
              <Upload className="w-4 h-4" />
              <span className="hidden sm:inline">Upload</span>
            </button>
          </div>

          <button
            onClick={() => { setNewFolderName(''); setShowNewFolderModal(true); }}
            className="flex items-center gap-2 px-3 py-2 bg-nexos-elevated border border-nexos-border text-nexos-text-primary rounded-lg hover:bg-nexos-border transition-colors"
          >
            <Plus className="w-4 h-4" />
            <span className="hidden sm:inline">New Folder</span>
          </button>

          <div className="hidden sm:flex items-center gap-1 border-l border-nexos-border pl-3">
            <button
              onClick={() => setViewMode('grid')}
              className={`p-2 rounded ${viewMode === 'grid' ? 'bg-nexos-accent/10 text-nexos-accent' : 'text-nexos-text-secondary hover:text-nexos-text-primary'}`}
              aria-label="Grid view"
            >
              <Grid className="w-4 h-4" />
            </button>
            <button
              onClick={() => setViewMode('list')}
              className={`p-2 rounded ${viewMode === 'list' ? 'bg-nexos-accent/10 text-nexos-accent' : 'text-nexos-text-secondary hover:text-nexos-text-primary'}`}
              aria-label="List view"
            >
              <List className="w-4 h-4" />
            </button>
          </div>
        </div>
      </div>

      {/* File List */}
      <div className="flex-1 overflow-auto p-4">
        {error && (
          <div className="mb-4 p-3 bg-nexos-danger/10 border border-nexos-danger/30 text-nexos-danger text-sm rounded-lg flex items-center gap-2">
            <AlertCircle className="w-4 h-4" />
            <span>{error}</span>
            <button onClick={() => setError('')} className="ml-auto text-nexos-danger hover:text-nexos-danger/70">
              <X className="w-4 h-4" />
            </button>
          </div>
        )}

        {loading ? (
          <div className="flex items-center justify-center h-64">
            <Loader2 className="w-8 h-8 text-nexos-accent animate-spin" />
          </div>
        ) : items.length === 0 ? (
          <div className="flex flex-col items-center justify-center h-64 text-nexos-text-secondary">
            <FolderKanban className="w-16 h-16 mb-4 opacity-50" />
            <p className="text-lg">This folder is empty</p>
            <p className="text-sm">Upload files or create a new folder</p>
          </div>
        ) : (
          viewMode === 'grid' ? (
            <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3">
              {items.map((item) => (
                <FileGridItem
                  key={item.path}
                  item={item}
                  selected={selectedItems.has(item.path)}
                  onSelect={(selected) => {
                    setSelectedItems(prev => {
                      const next = new Set(prev)
                      if (selected) next.add(item.path)
                      else next.delete(item.path)
                      return next
                    })
                  }}
                  onDoubleClick={() => handleNavigate(item.path)}
                  onContextMenu={handleContextMenu}
                  onDownload={handleDownload}
                  onDelete={handleDelete}
                  onRename={(name) => handleRename(item, name)}
                  formatSize={formatSize}
                  formatDate={formatDate}
                />
              ))}
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-left text-nexos-text-secondary border-b border-nexos-border">
                    <th className="pb-2 pr-4 font-medium">Name</th>
                    <th className="pb-2 pr-4 font-medium hidden md:table-cell">Size</th>
                    <th className="pb-2 pr-4 font-medium hidden lg:table-cell">Modified</th>
                    <th className="pb-2 font-medium">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((item) => (
                    <FileListItem
                      key={item.path}
                      item={item}
                      selected={selectedItems.has(item.path)}
                      onSelect={(selected) => {
                        setSelectedItems(prev => {
                          const next = new Set(prev)
                          if (selected) next.add(item.path)
                          else next.delete(item.path)
                          return next
                        })
                      }}
                      onDoubleClick={() => handleNavigate(item.path)}
                      onContextMenu={handleContextMenu}
                      onDownload={handleDownload}
                      onDelete={handleDelete}
                      onRename={(name) => handleRename(item, name)}
                      formatSize={formatSize}
                      formatDate={formatDate}
                    />
                  ))}
                </tbody>
              </table>
            </div>
          )
        )}
      </div>

      {/* Context Menu */}
      {contextMenu.visible && contextMenu.item && (
        <div
          className="fixed z-50 bg-nexos-elevated border border-nexos-border rounded-lg shadow-lg py-1 min-w-[160px]"
          style={{ left: contextMenu.x, top: contextMenu.y }}
        >
          <button
            onClick={() => handleDownload(contextMenu.item)}
            className="w-full px-4 py-2 text-left flex items-center gap-2 text-nexos-text-primary hover:bg-nexos-surface"
          >
            <Download className="w-4 h-4" />
            Download
          </button>
          <button
            onClick={() => setRenameState({ active: true, item: contextMenu.item, name: contextMenu.item.name })}
            className="w-full px-4 py-2 text-left flex items-center gap-2 text-nexos-text-primary hover:bg-nexos-surface"
          >
            <Edit2 className="w-4 h-4" />
            Rename
          </button>
          <hr className="my-1 border-nexos-border" />
          <button
            onClick={() => handleDelete(contextMenu.item)}
            className="w-full px-4 py-2 text-left flex items-center gap-2 text-nexos-danger hover:bg-nexos-surface"
          >
            <Trash2 className="w-4 h-4" />
            Delete
          </button>
        </div>
      )}

      {/* New Folder Modal */}
      {showNewFolderModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50">
          <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6 w-full max-w-md mx-4">
            <h3 className="text-lg font-semibold text-nexos-text-primary mb-4">Create New Folder</h3>
            <form onSubmit={handleCreateFolder}>
              <input
                type="text"
                value={newFolderName}
                onChange={(e) => setNewFolderName(e.target.value)}
                placeholder="Folder name"
                autoFocus
                className="w-full px-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary focus:outline-none focus:ring-2 focus:ring-nexos-accent mb-4"
              />
              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => { setShowNewFolderModal(false); setNewFolderName(''); }}
                  className="px-4 py-2 text-nexos-text-secondary hover:text-nexos-text-primary"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 bg-nexos-accent text-white rounded-lg hover:bg-nexos-accent/90"
                >
                  Create
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Upload Modal */}
      {showUploadModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50">
          <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6 w-full max-w-md mx-4">
            <h3 className="text-lg font-semibold text-nexos-text-primary mb-4">Upload Files</h3>
            <div className="space-y-2 mb-4 max-h-60 overflow-y-auto">
              {uploadFiles.map((file, index) => (
                <div key={index} className="flex items-center gap-3 p-2 bg-nexos-base rounded-lg">
                  <File className="w-5 h-5 text-nexos-text-secondary" />
                  <div className="flex-1 min-w-0">
                    <p className="text-sm font-medium text-nexos-text-primary truncate">{file.name}</p>
                    <p className="text-xs text-nexos-text-secondary">{formatSize(file.size)}</p>
                  </div>
                </div>
              ))}
            </div>
            {uploadProgress > 0 && (
              <div className="mb-4">
                <div className="h-2 bg-nexos-border rounded-full overflow-hidden">
                  <div
                    className="h-full bg-nexos-accent transition-all duration-300"
                    style={{ width: `${uploadProgress}%` }}
                  />
                </div>
                <p className="text-xs text-nexos-text-secondary text-right mt-1">{uploadProgress}%</p>
              </div>
            )}
            <div className="flex justify-end gap-2">
              <button
                onClick={() => { setShowUploadModal(false); setUploadFiles([]); }}
                className="px-4 py-2 text-nexos-text-secondary hover:text-nexos-text-primary"
              >
                Cancel
              </button>
              <button
                onClick={() => handleUpload(uploadFiles)}
                disabled={uploadProgress > 0}
                className="px-4 py-2 bg-nexos-accent text-white rounded-lg hover:bg-nexos-accent/90 disabled:opacity-50"
              >
                {uploadProgress > 0 ? 'Uploading...' : 'Upload'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Rename Modal */}
      {renameState.active && renameState.item && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50">
          <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6 w-full max-w-md mx-4">
            <h3 className="text-lg font-semibold text-nexos-text-primary mb-4">Rename</h3>
            <form onSubmit={(e) => { e.preventDefault(); handleRename(renameState.item, renameState.name); setRenameState({ active: false, item: null, name: '' }); }}>
              <input
                type="text"
                value={renameState.name}
                onChange={(e) => setRenameState(prev => ({ ...prev, name: e.target.value }))}
                defaultValue={renameState.item.name}
                autoFocus
                className="w-full px-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary focus:outline-none focus:ring-2 focus:ring-nexos-accent mb-4"
              />
              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setRenameState({ active: false, item: null, name: '' })}
                  className="px-4 py-2 text-nexos-text-secondary hover:text-nexos-text-primary"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 bg-nexos-accent text-white rounded-lg hover:bg-nexos-accent/90"
                >
                  Rename
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  )
}

function FileGridItem({ item, selected, onSelect, onDoubleClick, onContextMenu, onDownload, onDelete, onRename, formatSize, formatDate }) {
  const isDir = item.type === 'directory'
  const Icon = isDir ? FolderKanban : File

  return (
    <div
      className={`relative group p-3 bg-nexos-base border border-nexos-border rounded-lg transition-all ${
        selected ? 'border-nexos-accent bg-nexos-accent/5' : 'hover:border-nexos-accent/50'
      }`}
      onClick={(e) => {
        if (e.button === 0 && !e.shiftKey && !e.ctrlKey && !e.metaKey) {
          onSelect(!selected)
        }
      }}
      onDoubleClick={onDoubleClick}
      onContextMenu={onContextMenu}
    >
      <div className="absolute top-2 right-2 opacity-0 group-hover:opacity-100 transition-opacity">
        <input
          type="checkbox"
          checked={selected}
          onChange={(e) => { e.stopPropagation(); onSelect(e.target.checked); }}
          className="w-4 h-4 accent-nexos-accent"
        />
      </div>

      <div className="flex flex-col items-center text-center">
        <div className={`w-12 h-12 rounded-lg flex items-center justify-center mb-2 ${isDir ? 'bg-nexos-warning/10 text-nexos-warning' : 'bg-nexos-text-secondary/10 text-nexos-text-secondary'}`}>
          <Icon className="w-6 h-6" />
        </div>
        <p className="text-sm font-medium text-nexos-text-primary truncate w-full" title={item.name}>
          {item.name}
        </p>
        <p className="text-xs text-nexos-text-secondary">
          {isDir ? 'Folder' : formatSize(item.size)}
        </p>
        <p className="text-xs text-nexos-text-secondary hidden sm:block">
          {formatDate(item.modifiedTime)}
        </p>
      </div>

      <div className="absolute bottom-2 left-2 right-2 opacity-0 group-hover:opacity-100 transition-opacity flex gap-1 justify-center">
        {!isDir && (
          <button
            onClick={(e) => { e.stopPropagation(); onDownload(item); }}
            className="p-1.5 bg-nexos-surface border border-nexos-border rounded hover:bg-nexos-accent/10 text-nexos-text-primary"
            title="Download"
          >
            <Download className="w-4 h-4" />
          </button>
        )}
        <button
          onClick={(e) => { e.stopPropagation(); onRename(item.name); }}
          className="p-1.5 bg-nexos-surface border border-nexos-border rounded hover:bg-nexos-accent/10 text-nexos-text-primary"
          title="Rename"
        >
          <Edit2 className="w-4 h-4" />
        </button>
        <button
          onClick={(e) => { e.stopPropagation(); onDelete(item); }}
          className="p-1.5 bg-nexos-surface border border-nexos-border rounded hover:bg-nexos-danger/10 text-nexos-danger"
          title="Delete"
        >
          <Trash2 className="w-4 h-4" />
        </button>
      </div>
    </div>
  )
}

function FileListItem({ item, selected, onSelect, onDoubleClick, onContextMenu, onDownload, onDelete, onRename, formatSize, formatDate }) {
  const isDir = item.type === 'directory'
  const Icon = isDir ? FolderKanban : File

  return (
    <tr
      className={`border-b border-nexos-border/50 hover:bg-nexos-base/50 ${
        selected ? 'bg-nexos-accent/5' : ''
      }`}
      onClick={(e) => {
        if (e.button === 0 && !e.shiftKey && !e.ctrlKey && !e.metaKey) {
          onSelect(!selected)
        }
      }}
      onDoubleClick={onDoubleClick}
      onContextMenu={onContextMenu}
    >
      <td className="py-3 pr-4">
        <div className="flex items-center gap-3">
          <input
            type="checkbox"
            checked={selected}
            onChange={(e) => { e.stopPropagation(); onSelect(e.target.checked); }}
            className="w-4 h-4 accent-nexos-accent"
          />
          <div className={`w-8 h-8 rounded flex items-center justify-center ${isDir ? 'bg-nexos-warning/10 text-nexos-warning' : 'bg-nexos-text-secondary/10 text-nexos-text-secondary'}`}>
            <Icon className="w-5 h-5" />
          </div>
          <span className="font-medium text-nexos-text-primary truncate max-w-[300px]">{item.name}</span>
        </div>
      </td>
      <td className="py-3 pr-4 text-nexos-text-secondary hidden md:table-cell">
        {isDir ? '—' : formatSize(item.size)}
      </td>
      <td className="py-3 pr-4 text-nexos-text-secondary hidden lg:table-cell">
        {formatDate(item.modifiedTime)}
      </td>
      <td className="py-3">
        <div className="flex items-center justify-end gap-1">
          {!isDir && (
            <button
              onClick={(e) => { e.stopPropagation(); onDownload(item); }}
              className="p-1.5 text-nexos-text-secondary hover:text-nexos-text-primary"
              title="Download"
            >
              <Download className="w-4 h-4" />
            </button>
          )}
          <button
            onClick={(e) => { e.stopPropagation(); onRename(item.name); }}
            className="p-1.5 text-nexos-text-secondary hover:text-nexos-text-primary"
            title="Rename"
          >
            <Edit2 className="w-4 h-4" />
          </button>
          <button
            onClick={(e) => { e.stopPropagation(); onDelete(item); }}
            className="p-1.5 text-nexos-text-secondary hover:text-nexos-danger"
            title="Delete"
          >
            <Trash2 className="w-4 h-4" />
          </button>
        </div>
      </td>
    </tr>
  )
}

