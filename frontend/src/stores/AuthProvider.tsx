import { useEffect } from 'react'
import { useAuthStore } from './authStore'
import { authApi } from '@/shared/api/auth'

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const { setAuth, clearAuth, setLoading, accessToken } = useAuthStore()

  useEffect(() => {
    let cancelled = false

    const initAuth = async () => {
      setLoading(true)

      if (accessToken) {
        try {
          const user = await authApi.me()
          if (!cancelled) setAuth(user, accessToken)
          return
        } catch {
          // Access token may have expired. Fall through to refresh-cookie auth.
        }
      }

      try {
        const newToken = await authApi.refresh()
        const user = await authApi.meWithToken(newToken)
        if (!cancelled) setAuth(user, newToken)
      } catch {
        if (!cancelled) clearAuth()
      }
    }

    void initAuth()
    return () => {
      cancelled = true
    }
  }, [accessToken, setAuth, clearAuth, setLoading])

  return <>{children}</>
}
