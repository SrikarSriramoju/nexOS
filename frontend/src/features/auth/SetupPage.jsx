import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Server, User, Lock, AlertCircle, CheckCircle, Loader2 } from 'lucide-react'
import { authApi } from '../../shared/api/auth.js'

const setupSchema = z.object({
  serverName: z.string().min(1, 'Server name is required').max(50, 'Server name too long'),
  username: z.string().min(2, 'Username must be at least 2 characters').max(30, 'Username too long').regex(/^[a-zA-Z0-9_-]+$/, 'Username can only contain letters, numbers, underscore, and hyphen'),
  password: z.string().min(8, 'Password must be at least 8 characters').max(128, 'Password too long'),
  confirmPassword: z.string(),
}).refine((data) => data.password === data.confirmPassword, {
  message: 'Passwords do not match',
  path: ['confirmPassword'],
})

export function SetupPage() {
  const navigate = useNavigate()
  const [error, setError] = useState('')
  const [isLoading, setIsLoading] = useState(false)
  const [step, setStep] = useState('form') // 'form' | 'success'

  const {
    register,
    handleSubmit,
    formState: { errors },
    watch,
  } = useForm({
    resolver: zodResolver(setupSchema),
    defaultValues: {
      serverName: 'My Server',
      username: 'admin',
      password: '',
      confirmPassword: '',
    },
  })

  const password = watch('password')

  const onSubmit = async (data) => {
    setError('')
    setIsLoading(true)

    try {
      await authApi.initialize({
        serverName: data.serverName,
        username: data.username,
        password: data.password,
      })
      setStep('success')
      // Redirect to login after a short delay
      setTimeout(() => navigate('/login'), 2000)
    } catch (err) {
      setError(err.message || 'Setup failed. Please try again.')
    } finally {
      setIsLoading(false)
    }
  }

  if (step === 'success') {
    return (
      <div className="min-h-screen flex items-center justify-center bg-nexos-base px-4">
        <div className="w-full max-w-md text-center">
          <div className="inline-flex items-center justify-center w-20 h-20 rounded-full bg-nexos-success/10 mb-6">
            <CheckCircle className="w-10 h-10 text-nexos-success" />
          </div>
          <h1 className="text-2xl font-bold text-nexos-text-primary mb-2">Setup Complete!</h1>
          <p className="text-nexos-text-secondary mb-6">
            NexOS has been initialized successfully. Redirecting to login...
          </p>
          <div className="flex items-center justify-center gap-2">
            <Loader2 className="w-5 h-5 text-nexos-accent animate-spin" />
            <span className="text-sm text-nexos-text-secondary">Please wait...</span>
          </div>
        </div>
      </div>
    )
  }

  return (
    <div className="min-h-screen flex items-center justify-center bg-nexos-base px-4 py-12">
      <div className="w-full max-w-md">
        {/* Logo */}
        <div className="text-center mb-8">
          <div className="inline-flex items-center justify-center w-16 h-16 rounded-xl bg-nexos-accent mb-4">
            <Server className="w-8 h-8 text-white" />
          </div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">NexOS</h1>
          <p className="text-nexos-text-secondary mt-1">Welcome! Let's set up your server</p>
        </div>

        {/* Setup Form */}
        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
          <div className="mb-6">
            <h2 className="text-lg font-semibold text-nexos-text-primary">Initialize NexOS</h2>
            <p className="text-sm text-nexos-text-secondary mt-1">
              This appears to be the first run. Create your admin account and configure the server.
            </p>
          </div>

          {error && (
            <div className="flex items-center gap-2 p-3 mb-6 bg-nexos-danger/10 border border-nexos-danger/30 text-nexos-danger text-sm rounded-lg" role="alert">
              <AlertCircle className="w-4 h-4 flex-shrink-0" />
              <span>{error}</span>
            </div>
          )}

          <form onSubmit={handleSubmit(onSubmit)} className="space-y-5">
            <div>
              <label htmlFor="serverName" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Server Name
              </label>
              <div className="relative">
                <Server className="absolute left-3 top-1/2 -translate-y-1/2 w-5 h-5 text-nexos-text-secondary" />
                <input
                  {...register('serverName')}
                  id="serverName"
                  type="text"
                  autoComplete="off"
                  className="w-full pl-10 pr-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
                  placeholder="My Server"
                />
              </div>
              {errors.serverName && (
                <p className="mt-1 text-sm text-nexos-danger">{errors.serverName.message}</p>
              )}
            </div>

            <div>
              <label htmlFor="username" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Admin Username
              </label>
              <div className="relative">
                <User className="absolute left-3 top-1/2 -translate-y-1/2 w-5 h-5 text-nexos-text-secondary" />
                <input
                  {...register('username')}
                  id="username"
                  type="text"
                  autoComplete="username"
                  className="w-full pl-10 pr-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
                  placeholder="admin"
                />
              </div>
              {errors.username && (
                <p className="mt-1 text-sm text-nexos-danger">{errors.username.message}</p>
              )}
            </div>

            <div>
              <label htmlFor="password" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Password
              </label>
              <div className="relative">
                <Lock className="absolute left-3 top-1/2 -translate-y-1/2 w-5 h-5 text-nexos-text-secondary" />
                <input
                  {...register('password')}
                  id="password"
                  type="password"
                  autoComplete="new-password"
                  className="w-full pl-10 pr-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
                  placeholder="••••••••"
                />
              </div>
              {errors.password && (
                <p className="mt-1 text-sm text-nexos-danger">{errors.password.message}</p>
              )}
              {/* Password strength indicator */}
              {password && (
                <div className="mt-2 h-1.5 bg-nexos-border rounded-full overflow-hidden">
                  <div
                    className="h-full transition-all duration-300"
                    style={{
                      width: `${getPasswordStrength(password)}%`,
                      backgroundColor: getPasswordStrengthColor(password),
                    }}
                  />
                </div>
              )}
            </div>

            <div>
              <label htmlFor="confirmPassword" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Confirm Password
              </label>
              <div className="relative">
                <Lock className="absolute left-3 top-1/2 -translate-y-1/2 w-5 h-5 text-nexos-text-secondary" />
                <input
                  {...register('confirmPassword')}
                  id="confirmPassword"
                  type="password"
                  autoComplete="new-password"
                  className="w-full pl-10 pr-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
                  placeholder="••••••••"
                />
              </div>
              {errors.confirmPassword && (
                <p className="mt-1 text-sm text-nexos-danger">{errors.confirmPassword.message}</p>
              )}
            </div>

            <button
              type="submit"
              disabled={isLoading}
              className="w-full py-2.5 px-4 bg-nexos-accent text-white font-medium rounded-lg hover:bg-nexos-accent/90 focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:ring-offset-2 focus:ring-offset-nexos-base disabled:opacity-50 disabled:cursor-not-allowed transition-colors flex items-center justify-center gap-2"
            >
              {isLoading ? (
                <>
                  <Loader2 className="w-5 h-5 animate-spin" />
                  Initializing...
                </>
              ) : (
                'Initialize NexOS'
              )}
            </button>
          </form>

          <div className="mt-6 pt-4 border-t border-nexos-border">
            <p className="text-xs text-nexos-text-secondary text-center">
              The filesystem root will be set to <code className="font-mono text-nexos-text-primary">/DATA</code> by default.
              This can be changed in settings after setup.
            </p>
          </div>
        </div>

        <p className="text-center text-xs text-nexos-text-secondary mt-6">
          NexOS V0.1 — Core Server Management Platform
        </p>
      </div>
    </div>
  )
}

function getPasswordStrength(password) {
  let score = 0
  if (password.length >= 8) score += 25
  if (password.length >= 12) score += 15
  if (/[A-Z]/.test(password)) score += 15
  if (/[a-z]/.test(password)) score += 15
  if (/[0-9]/.test(password)) score += 15
  if (/[^A-Za-z0-9]/.test(password)) score += 15
  return Math.min(score, 100)
}

function getPasswordStrengthColor(password) {
  const strength = getPasswordStrength(password)
  if (strength < 40) return '#f87171' // danger
  if (strength < 70) return '#fbbf24' // warning
  return '#34d399' // success
}