import { useState } from 'react'
import { Outlet, NavLink, useLocation } from 'react-router-dom'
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
  Menu,
  X,
  Cpu,
  MemoryStick,
} from 'lucide-react'

const navigation = [
  { name: 'Dashboard', href: '/', icon: LayoutDashboard },
  { name: 'Files', href: '/files', icon: FolderKanban },
  { name: 'Terminal', href: '/terminal', icon: Terminal },
  { name: 'System', href: '/system', icon: Server, disabled: true },
  { name: 'Storage', href: '/storage', icon: HardDrive, disabled: true },
  { name: 'Network', href: '/network', icon: Network, disabled: true },
  { name: 'Settings', href: '/settings', icon: Settings, disabled: true },
]

export function Sidebar({ isCollapsed, onToggle }) {
  const location = useLocation()

  return (
    <aside className={`fixed left-0 top-0 z-40 h-screen bg-nexos-surface border-r border-nexos-border transition-all duration-300 flex flex-col ${isCollapsed ? 'w-16' : 'w-64'}`}>
      {/* Logo */}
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

      {/* Navigation */}
      <nav className="flex-1 overflow-y-auto p-3 space-y-1" role="navigation" aria-label="Main navigation">
        {navigation.map((item) => (
          <NavLink
            key={item.name}
            to={item.href}
            className={({ isActive }) => `
              flex items-center gap-3 px-3 py-2.5 rounded-lg transition-colors
              ${isActive
                ? 'bg-nexos-accent/10 text-nexos-accent'
                : 'text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated'
              }
              ${item.disabled ? 'opacity-50 pointer-events-none' : ''}
            `}
            title={isCollapsed ? item.name : undefined}
            aria-current={location.pathname === item.href ? 'page' : undefined}
          >
            <item.icon className="w-5 h-5 flex-shrink-0" aria-hidden="true" />
            {!isCollapsed && <span className="font-medium">{item.name}</span>}
          </NavLink>
        ))}
      </nav>

      {/* System Status */}
      <div className="p-3 border-t border-nexos-border">
        {!isCollapsed && (
          <div className="space-y-2">
            <div className="flex items-center justify-between text-xs">
              <span className="text-nexos-text-secondary">CPU</span>
              <div className="flex items-center gap-1">
                <span className="w-2 h-2 rounded-full bg-nexos-success" />
                <span className="text-nexos-success font-medium">Online</span>
              </div>
            </div>
            <div className="flex items-center justify-between text-xs">
              <span className="text-nexos-text-secondary">Memory</span>
              <div className="flex items-center gap-1">
                <span className="w-2 h-2 rounded-full bg-nexos-warning" />
                <span className="text-nexos-warning font-medium">47%</span>
              </div>
            </div>
          </div>
        )}
        {isCollapsed && (
          <div className="flex justify-center gap-2">
            <div className="flex items-center gap-1" title="CPU">
              <Cpu className="w-4 h-4 text-nexos-text-secondary" />
            </div>
            <div className="flex items-center gap-1" title="Memory">
              <MemoryStick className="w-4 h-4 text-nexos-text-secondary" />
            </div>
          </div>
        )}
      </div>
    </aside>
  )
}