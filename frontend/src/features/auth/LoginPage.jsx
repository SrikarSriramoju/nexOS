import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Server, Lock, AlertCircle } from 'lucide-react'
import { authApi } from '../../shared/api/auth.js'
import { useAuthStore } from '../../stores/auth.js'

const loginSchema = z.object({
  username: z.string().min(1, 'Username is required'),
  password: z.string().min(1, 'Password is required'),
})

export function LoginPage() {
  const navigate = useNavigate()
  const { setAuth } = useAuthStore()
  const [error, setError] = useState('')
  const [isLoading, setIsLoading] = useState(false)

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm({
    resolver: zodResolver(loginSchema),
    defaultValues: {
      username: 'admin',
      password: '',
    },
  })

  const onSubmit = async (data) => {
    setError('')
    setIsLoading(true)

    try {
      const response = await authApi.login(data.username, data.password)
      setAuth(response.user, response.accessToken)
      navigate('/')
    } catch (err) {
      setError(err.message || 'Invalid username or password')
    } finally {
      setIsLoading(false)
    }
  }

  return (
    <div className="min-h-screen flex items-center justify-center bg-nexos-base px-4">
      <div className="w-full max-w-md">
        {/* Logo */}
        <div className="text-center mb-8">
          <div className="inline-flex items-center justify-center w-16 h-16 rounded-xl bg-nexos-accent mb-4">
            <Server className="w-8 h-8 text-white" />
          </div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">NexOS</h1>
          <p className="text-nexos-text-secondary mt-1">Server Management Platform</p>
        </div>

        {/* Login Form */}
        <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
          <h2 className="text-lg font-semibold text-nexos-text-primary mb-6">Sign in</h2>

          {error && (
            <div className="flex items-center gap-2 p-3 mb-4 bg-nexos-danger/10 border border-nexos-danger/30 text-nexos-danger text-sm rounded-lg" role="alert">
              <AlertCircle className="w-4 h-4 flex-shrink-0" />
              <span>{error}</span>
            </div>
          )}

          <form onSubmit={handleSubmit(onSubmit)} className="space-y-4">
            <div>
              <label htmlFor="username" className="block text-sm font-medium text-nexos-text-secondary mb-1">
                Username
              </label>
              <div className="relative">
                <Lock className="absolute left-3 top-1/2 -translate-y-1/2 w-5 h-5 text-nexos-text-secondary" />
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
                  autoComplete="current-password"
                  className="w-full pl-10 pr-4 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary placeholder-nexos-text-secondary focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:border-transparent transition-all"
                  placeholder="••••••••"
                />
              </div>
              {errors.password && (
                <p className="mt-1 text-sm text-nexos-danger">{errors.password.message}</p>
              )}
            </div>

            <button
              type="submit"
              disabled={isLoading}
              className="w-full py-2.5 px-4 bg-nexos-accent text-white font-medium rounded-lg hover:bg-nexos-accent/90 focus:outline-none focus:ring-2 focus:ring-nexos-accent focus:ring-offset-2 focus:ring-offset-nexos-base disabled:opacity-50 disabled:cursor-not-allowed transition-colors flex items-center justify-center gap-2"
            >
              {isLoading ? (
                <>
                  <svg className="animate-spin h-5 w-5" viewBox="0 0 24 24">
                    <circle className="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" strokeWidth="4" fill="none" />
                    <path className="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4z" />
                  </svg>
                  Signing in...
                </>
              ) : (
                'Sign in'
              )}
            </button>
          </form>

          <div className="mt-6 pt-4 border-t border-nexos-border">
            <p className="text-xs text-nexos-text-secondary text-center">
              Default credentials: <code className="font-mono text-nexos-text-primary">admin / (your setup password)</code>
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