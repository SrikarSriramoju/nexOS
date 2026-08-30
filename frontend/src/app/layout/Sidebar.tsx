import { NavLink, useLocation } from 'react-router-dom'
import {
  LayoutDashboard,
  FolderKanban,
  Terminal,
  Settings,
  HardDrive,
  Network,
  Server,
  ChevronLeft,
  ChevronRight,
  Cpu,
  Container,
  Store,
} from 'lucide-react'

const navigation = [
  { name: 'Dashboard', href: '/', icon: LayoutDashboard, disabled: false },
  { name: 'Apps', href: '/apps', icon: Store, disabled: false },
  { name: 'Docker', href: '/docker', icon: Container, disabled: false },
  { name: 'Files', href: '/files', icon: FolderKanban, disabled: false },
  { name: 'Terminal', href: '/terminal', icon: Terminal, disabled: false },
  { name: 'System', href: '/system', icon: Server, disabled: true },
  { name: 'Storage', href: '/storage', icon: HardDrive, disabled: true },
  { name: 'Network', href: '/network', icon: Network, disabled: true },
  { name: 'Settings', href: '/settings', icon: Settings, disabled: true },
]

const appsSubNav = [
  { name: 'App Store', href: '/apps' },
  { name: 'Installed', href: '/apps/installed' },
]

interface SidebarProps {
  isCollapsed: boolean
  onToggle: () => void
  className?: string
}

export function Sidebar({ isCollapsed, onToggle, className = '' }: SidebarProps) {
  const location = useLocation()

  return (
    <aside
      className={`fixed left-0 top-0 z-40 h-screen bg-nexos-surface border-r border-nexos-border transition-all duration-300 flex flex-col ${isCollapsed ? 'w-16' : 'w-64'} ${className}`}
    >
      <div className="flex items-center justify-between h-16 px-4 border-b border-nexos-border">
        <div className="flex items-center gap-2">
          <div className="w-8 h-8 rounded-lg bg-nexos-accent flex items-center justify-center">
            <Cpu className="w-5 h-5 text-white" />
          </div>
          {!isCollapsed && <span className="text-xl font-bold text-nexos-text-primary">NexOS</span>}
        </div>
        <button
          onClick={onToggle}
          className="p-1.5 rounded-lg text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated transition-colors"
          aria-label={isCollapsed ? 'Expand sidebar' : 'Collapse sidebar'}
        >
          {isCollapsed ? <ChevronRight className="w-5 h-5" /> : <ChevronLeft className="w-5 h-5" />}
        </button>
      </div>

      <nav className="flex-1 overflow-y-auto p-2 scrollbar-thin">
        {navigation.map((item) => {
          const isActive =
            item.href === '/' ? location.pathname === '/' : location.pathname.startsWith(item.href)
          const Icon = item.icon
          const showSubNav = !isCollapsed && item.href === '/apps' && isActive
          return (
            <div key={item.name}>
              <NavLink
                to={item.disabled ? '#' : item.href}
                onClick={(e) => item.disabled && e.preventDefault()}
                className={`flex items-center gap-3 px-3 py-2.5 rounded-lg mb-1 transition-colors ${
                  isActive
                    ? 'bg-nexos-accent/15 text-nexos-accent'
                    : item.disabled
                      ? 'text-nexos-text-secondary opacity-50 cursor-not-allowed'
                      : 'text-nexos-text-secondary hover:bg-nexos-elevated hover:text-nexos-text-primary'
                }`}
                title={item.disabled ? `${item.name} (coming in a later phase)` : item.name}
              >
                <Icon className="w-5 h-5 flex-shrink-0" />
                {!isCollapsed && (
                  <span className="text-sm font-medium">{item.name}</span>
                )}
              </NavLink>
              {showSubNav && (
                <div className="ml-4 mb-1 space-y-0.5 border-l border-nexos-border pl-2">
                  {appsSubNav.map((sub) => {
                    const subActive = location.pathname === sub.href
                    return (
                      <NavLink
                        key={sub.name}
                        to={sub.href}
                        className={`block px-3 py-1.5 rounded text-xs font-medium transition-colors ${
                          subActive
                            ? 'text-nexos-accent'
                            : 'text-nexos-text-secondary hover:text-nexos-text-primary'
                        }`}
                      >
                        {sub.name}
                      </NavLink>
                    )
                  })}
                </div>
              )}
            </div>
          )
        })}
      </nav>

      {!isCollapsed && (
        <div className="p-4 border-t border-nexos-border">
          <p className="text-xs text-nexos-text-secondary">NexOS v0.1</p>
          <p className="text-xs text-nexos-text-secondary mt-1">Phase 3 — App Store</p>
        </div>
      )}
    </aside>
  )
}
