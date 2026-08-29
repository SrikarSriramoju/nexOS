import { useState, useEffect } from 'react'
import { useNavigate } from 'react-router-dom'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Server, AlertCircle } from 'lucide-react'
import { apiClient } from '@/shared/api/client'
import type { ApiError } from '@/shared/api/client'

const setupSchema = z.object({
  serverName: z.string().min(1, 'Server name is required').max(50),
  username: z.string().min(1, 'Username is required').max(50),
  password: z.string().min(8, 'Password must be at least 8 characters'),
  filesystemRoot: z.string().optional(),
})

type SetupForm = z.infer<typeof setupSchema>

interface SetupStatus {
  initialized: boolean
  serverName: string | null
  filesystemRoot: string | null
}

export function SetupPage() {
  const navigate = useNavigate()
  const [error, setError] = useState('')
  const [isLoading, setIsLoading] = useState(false)
  const [status, setStatus] = useState<SetupStatus | null>(null)

  useEffect(() => {
    apiClient.get<SetupStatus>('/api/setup/status').then((s) => {
      setStatus(s)
      if (s.initialized) {
        navigate('/login')
      }
    }).catch(() => {
      setStatus(null)
    })
  }, [navigate])

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<SetupForm>({
    resolver: zodResolver(setupSchema),
    defaultValues: { serverName: '', username: 'admin', password: '', filesystemRoot: '/DATA' },
  })

  const onSubmit = async (data: SetupForm) => {
    setError('')
    setIsLoading(true)
    try {
      await apiClient.post('/api/setup/initialize', data)
      navigate('/login')
    } catch (err) {
      const apiErr = err as ApiError
      setError(apiErr.message || 'Setup failed')
    } finally {
      setIsLoading(false)
    }
  }

  if (!status) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-nexos-base">
        <div className="animate-spin rounded-full h-8 w-8 border-2 border-nexos-accent border-t-transparent" />
      </div>
    )
  }

  return (
    <div className="min-h-screen flex items-center justify-center bg-nexos-base px-4">
      <div className="w-full max-w-lg">
        <div className="text-center mb-8">
          <div className="inline-flex items-center justify-center w-16 h-16 rounded-xl bg-nexos-accent mb-4">
            <Server className="w-8 h-8 text-white" />
          </div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">Welcome to NexOS</h1>
          <p className="text-nexos-text-secondary mt-1">First-time setup — create your admin account</p>
        </div>

        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
          <h2 className="text-lg font-semibold text-nexos-text-primary mb-4">Server Configuration</h2>

          {error && (
            <div className="flex items-center gap-2 p-3 mb-4 bg-nexos-danger/10 border border-nexos-danger/30 text-nexos-danger text-sm rounded-lg">
              <AlertCircle className="w-4 h-4 flex-shrink-0" />
              <span>{error}</span>
            </div>
          )}

          <form onSubmit={handleSubmit(onSubmit)} className="space-y-4">
            <div>
              <label htmlFor="serverName" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Server Name
              </label>
              <input
                {...register('serverName')}
                id="serverName"
                type="text"
                className="w-full px-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
                placeholder="e.g. Home-Server"
              />
              {errors.serverName && <p className="mt-1 text-sm text-nexos-danger">{errors.serverName.message}</p>}
            </div>

            <div>
              <label htmlFor="username" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Admin Username
              </label>
              <input
                {...register('username')}
                id="username"
                type="text"
                className="w-full px-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
              />
              {errors.username && <p className="mt-1 text-sm text-nexos-danger">{errors.username.message}</p>}
            </div>

            <div>
              <label htmlFor="password" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Admin Password
              </label>
              <input
                {...register('password')}
                id="password"
                type="password"
                className="w-full px-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
                placeholder="At least 8 characters"
              />
              {errors.password && <p className="mt-1 text-sm text-nexos-danger">{errors.password.message}</p>}
            </div>

            <div>
              <label htmlFor="filesystemRoot" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Data Root (sandbox)
              </label>
              <input
                {...register('filesystemRoot')}
                id="filesystemRoot"
                type="text"
                className="w-full px-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
              />
              <p className="mt-1 text-xs text-nexos-text-secondary">
                All file operations are sandboxed here. Defaults to <code className="font-mono">/DATA</code>.
              </p>
              {errors.filesystemRoot && <p className="mt-1 text-sm text-nexos-danger">{errors.filesystemRoot.message}</p>}
            </div>

            <button
              type="submit"
              disabled={isLoading}
              className="w-full py-2.5 px-4 bg-nexos-accent text-white font-medium rounded-lg hover:bg-nexos-accent/90 focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:ring-offset-2 focus:ring-offset-nexos-base disabled:opacity-50 disabled:cursor-not-allowed transition-colors"
            >
              {isLoading ? 'Setting up…' : 'Initialize NexOS'}
            </button>
          </form>
        </div>
      </div>
    </div>
  )
}
