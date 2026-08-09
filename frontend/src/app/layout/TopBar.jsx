import { useState, useRef, useEffect } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Menu, X, Bell, LogOut, User, ChevronDown, Sun, Moon, Monitor } from 'lucide-react'
import { useAuthStore } from '../../stores/auth.js'

export function TopBar({ onMenuClick, sidebarCollapsed }) {
  const navigate = useNavigate()
  const { user, clearAuth } = useAuthStore()
  const [showUserMenu, setShowUserMenu] = useState(false)
  const [showMobileMenu, setShowMobileMenu] = useState(false)
  const userMenuRef = useRef(null)

  useEffect(() => {
    function handleClickOutside(event) {
      if (userMenuRef.current && !userMenuRef.current.contains(event.target)) {
        setShowUserMenu(false)
      }
    }
    document.addEventListener('mousedown', handleClickOutside)
    return () => document.removeEventListener('mousedown', handleClickOutside)
  }, [])

  const handleLogout = async () => {
    clearAuth()
    navigate('/login')
  }

  return (
    <header className="fixed top-0 right-0 z-30 h-16 bg-nexos-surface/80 backdrop-blur-sm border-b border-nexos-border flex items-center justify-between px-4 transition-all duration-300"
      style={{ left: sidebarCollapsed ? '64px' : '256px' }}>

      {/* Left side - Mobile menu button */}
      <div className="flex items-center gap-4 lg:hidden">
        <button
          onClick={onMenuClick}
          className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors"
          aria-label="Toggle menu"
        >
          <Menu className="w-6 h-6" />
        </button>
      </div>

      {/* Center - App title / breadcrumb */}
      <div className="hidden md:flex items-center gap-4 flex-1 justify-center">
        <h1 className="text-lg font-semibold text-nexos-text-primary">NexOS</h1>
      </div>

      {/* Right side - Actions */}
      <div className="flex items-center gap-2">
        {/* Notifications */}
        <button className="relative p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors" aria-label="Notifications">
          <Bell className="w-5 h-5" />
          <span className="absolute top-1 right-1 w-2 h-2 bg-nexos-danger rounded-full" />
        </button>

        {/* Theme toggle */}
        <button className="p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors" aria-label="Toggle theme">
          <Sun className="w-5 h-5" />
        </button>

        {/* User menu */}
        <div className="relative" ref={userMenuRef}>
          <button
            onClick={() => setShowUserMenu(!showUserMenu)}
            className="flex items-center gap-2 p-2 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors"
            aria-expanded={showUserMenu}
            aria-haspopup="true"
          >
            <div className="w-8 h-8 rounded-full bg-nexos-accent flex items-center justify-center">
              <User className="w-4 h-4 text-white" />
            </div>
            <span className="hidden sm:block font-medium text-nexos-text-primary">
              {user?.username || 'Admin'}
            </span>
            <ChevronDown className="w-4 h-4 hidden sm:block" />
          </button>

          {showUserMenu && (
            <div className="absolute right-0 mt-2 w-48 bg-nexos-elevated border border-nexos-border rounded-lg shadow-lg py-1 z-50">
              <Link
                to="/settings"
                className="flex items-center gap-2 px-4 py-2 text-nexos-text-primary hover:bg-nexos-surface transition-colors"
                onClick={() => setShowUserMenu(false)}
              >
                <User className="w-4 h-4" />
                Profile
              </Link>
              <hr className="my-1 border-nexos-border" />
              <button
                onClick={handleLogout}
                className="flex items-center gap-2 w-full px-4 py-2 text-nexos-danger hover:bg-nexos-surface transition-colors"
              >
                <LogOut className="w-4 h-4" />
                Logout
              </button>
            </div>
          )}
        </div>
      </div>
    </header>
  )
}