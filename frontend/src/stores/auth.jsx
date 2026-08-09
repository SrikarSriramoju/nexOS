import { useEffect } from 'react'
import { useAuthStore } from './auth.js'
import { authApi } from '../shared/api/auth.js'

export function AuthProvider({ children }) {
  const { setAuth, clearAuth, setLoading, isAuthenticated, accessToken } = useAuthStore()

  useEffect(() => {
    const initAuth = async () => {
      if (accessToken) {
        try {
          const user = await authApi.me()
          setAuth(user, accessToken)
        } catch (error) {
          // Token might be expired, try to refresh
          try {
            const newToken = await authApi.refresh()
            const user = await authApi.me()
            setAuth(user, newToken)
          } catch (refreshError) {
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