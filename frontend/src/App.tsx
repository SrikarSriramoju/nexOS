import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom'
import { AuthProvider } from './stores/AuthProvider'
import { AppShell } from './app/layout/AppShell'
import { LoginPage } from './features/auth/LoginPage'
import { SetupPage } from './features/auth/SetupPage'
import { DashboardPage } from './features/dashboard/DashboardPage'
import { DockerPage } from './features/docker/DockerPage'
import { FilesPage } from './features/files/FilesPage'
import { TerminalPage } from './features/terminal/TerminalPage'
import { AppStorePage } from './features/apps/AppStorePage'
import { InstalledAppsPage } from './features/apps/InstalledAppsPage'
import { SystemPage } from './features/system/SystemPage'
import { StoragePage } from './features/storage/StoragePage'
import { NetworkPage } from './features/network/NetworkPage'
import { SettingsPage } from './features/settings/SettingsPage'
import { useAuthStore } from './stores/authStore'

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const { isAuthenticated, isLoading } = useAuthStore()
  if (isLoading) return <LoadingScreen />
  if (!isAuthenticated) return <Navigate to="/login" replace />
  return <>{children}</>
}

function PublicRoute({ children }: { children: React.ReactNode }) {
  const { isAuthenticated, isLoading } = useAuthStore()
  if (isLoading) return <LoadingScreen />
  if (isAuthenticated) return <Navigate to="/" replace />
  return <>{children}</>
}

function LoadingScreen() {
  return <div className="flex items-center justify-center min-h-screen"><div className="animate-spin rounded-full h-8 w-8 border-2 border-nexos-accent border-t-transparent" /></div>
}

function AppRoutes() {
  return (
    <Routes>
      <Route path="/setup" element={<PublicRoute><SetupPage /></PublicRoute>} />
      <Route path="/login" element={<PublicRoute><LoginPage /></PublicRoute>} />
      <Route path="/" element={<ProtectedRoute><AppShell /></ProtectedRoute>}>
        <Route index element={<DashboardPage />} />
        <Route path="apps" element={<AppStorePage />} />
        <Route path="apps/installed" element={<InstalledAppsPage />} />
        <Route path="docker" element={<DockerPage />} />
        <Route path="files/*" element={<FilesPage />} />
        <Route path="terminal" element={<TerminalPage />} />
        <Route path="system" element={<SystemPage />} />
        <Route path="storage" element={<StoragePage />} />
        <Route path="network" element={<NetworkPage />} />
        <Route path="settings" element={<SettingsPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}

export default function App() {
  return <BrowserRouter><AuthProvider><AppRoutes /></AuthProvider></BrowserRouter>
}
