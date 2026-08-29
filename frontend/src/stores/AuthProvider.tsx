import { useEffect } from 'react'
import { useAuthStore } from './authStore'
import { authApi } from '@/shared/api/auth'

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const { setAuth, clearAuth, setLoading, accessToken } = useAuthStore()

  useEffect(() => {
    const initAuth = async () => {
      if (accessToken) {
        try {
          const user = await authApi.me()
          setAuth(user, accessToken)
        } catch {
          try {
            const newToken = await authApi.refresh()
            const user = await authApi.me()
            setAuth(user, newToken)
          } catch {
            clearAuth()
          }
        }
      } else {
        setLoading(false)
      }
    }

    initAuth()
  }, [accessToken, setAuth, clearAuth, setLoading])

  return <>{children}</>
}
