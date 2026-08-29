import { useNavigate } from 'react-router-dom'
import { Menu, LogOut, User } from 'lucide-react'
import { useAuthStore } from '@/stores/authStore'
import { authApi } from '@/shared/api/auth'

interface TopBarProps {
  onMenuClick: () => void
  sidebarCollapsed: boolean
}

export function TopBar({ onMenuClick, sidebarCollapsed }: TopBarProps) {
  const navigate = useNavigate()
  const { user, clearAuth } = useAuthStore()

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } catch {
      // ignore — clear client state regardless
    }
    clearAuth()
    navigate('/login')
  }

  return (
    <header
      className="fixed top-0 right-0 h-16 bg-nexos-surface border-b border-nexos-border z-20 flex items-center justify-between px-4 lg:px-6 transition-all duration-300"
      style={{ left: sidebarCollapsed ? '64px' : '256px' }}
    >
      <button
        onClick={onMenuClick}
        className="lg:hidden p-2 rounded-lg text-nexos-text-secondary hover:bg-nexos-elevated"
        aria-label="Open menu"
      >
        <Menu className="w-5 h-5" />
      </button>

      <div className="flex-1" />

      <div className="flex items-center gap-3">
        {user && (
          <div className="flex items-center gap-2 px-3 py-1.5 rounded-lg bg-nexos-elevated">
            <User className="w-4 h-4 text-nexos-text-secondary" />
            <span className="text-sm text-nexos-text-primary">{user.username}</span>
            <span className="text-xs px-1.5 py-0.5 rounded bg-nexos-accent/20 text-nexos-accent">
              {user.role}
            </span>
          </div>
        )}
        <button
          onClick={handleLogout}
          className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-danger hover:bg-nexos-elevated transition-colors"
          aria-label="Sign out"
          title="Sign out"
        >
          <LogOut className="w-5 h-5" />
        </button>
      </div>
    </header>
  )
}
