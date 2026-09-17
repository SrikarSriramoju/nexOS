import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { LockKeyhole, Save, Settings as SettingsIcon, UserRound } from 'lucide-react'
import { settingsApi } from '@/shared/api/settings'
import { useAuthStore } from '@/stores/authStore'
import { useNavigate } from 'react-router-dom'

export function SettingsPage() {
  const navigate = useNavigate()
  const clearAuth = useAuthStore((state) => state.clearAuth)
  const profile = useQuery({ queryKey: ['settings', 'user'], queryFn: settingsApi.user })
  
  const [username, setUsername] = useState('')
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [saving, setSaving] = useState(false)
  const [initialized, setInitialized] = useState(false)

  // Fix: Set state directly during render instead of using useEffect.
  // React intercepts this and updates the state before the browser paints.
  if (profile.data && !initialized) {
    setUsername(profile.data.username)
    setInitialized(true)
  }

  const save = async () => {
    setMessage('')
    setError('')
    const passwordChange = newPassword.length > 0 || currentPassword.length > 0 || confirmPassword.length > 0
    if (!username.trim()) { setError('Username is required'); return }
    if (passwordChange) {
      if (!currentPassword) { setError('Current password is required'); return }
      if (newPassword.length < 12) { setError('New password must be at least 12 characters'); return }
      if (newPassword !== confirmPassword) { setError('New passwords do not match'); return }
      if (newPassword.toLowerCase() === newPassword || newPassword.toUpperCase() === newPassword) { setError('New password must contain uppercase and lowercase letters'); return }
      if (!/[0-9]/.test(newPassword)) { setError('New password must contain at least one number'); return }
    }

    setSaving(true)
    try {
      await settingsApi.updateUser({ username: username.trim(), ...(passwordChange ? { currentPassword, newPassword } : {}) })
      clearAuth()
      navigate('/login', { replace: true })
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to update settings')
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="space-y-6 max-w-3xl">
      <div className="flex items-center gap-3"><SettingsIcon className="w-6 h-6 text-nexos-accent" /><div><h1 className="text-2xl font-bold text-nexos-text-primary">Settings</h1><p className="text-sm text-nexos-text-secondary">Manage your NexOS account</p></div></div>

      {profile.isLoading ? <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6 text-sm text-nexos-text-secondary">Loading profile…</div> : profile.isError ? <div className="bg-nexos-surface border border-nexos-danger/40 rounded-xl p-6 text-sm text-nexos-danger">Unable to load your profile. You may not have permission to access Settings.</div> : (
        <>
          <section className="bg-nexos-surface border border-nexos-border rounded-xl p-6 space-y-5">
            <div className="flex items-center gap-3"><UserRound className="w-5 h-5 text-nexos-accent" /><div><h2 className="font-semibold text-nexos-text-primary">Profile</h2><p className="text-xs text-nexos-text-secondary mt-1">Your authenticated account information</p></div></div>
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4"><label className="block"><span className="text-sm text-nexos-text-secondary">Username</span><input value={username} onChange={(e) => setUsername(e.target.value)} className="mt-1.5 w-full px-3 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary focus:outline-none focus:border-nexos-accent" /></label><div><span className="text-sm text-nexos-text-secondary">Role</span><div className="mt-1.5 px-3 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary">{profile.data?.role}</div></div></div>
          </section>

          <section className="bg-nexos-surface border border-nexos-border rounded-xl p-6 space-y-5">
            <div className="flex items-center gap-3"><LockKeyhole className="w-5 h-5 text-nexos-accent" /><div><h2 className="font-semibold text-nexos-text-primary">Password</h2><p className="text-xs text-nexos-text-secondary mt-1">Changing your password signs out existing sessions.</p></div></div>
            <div className="space-y-4"><label className="block"><span className="text-sm text-nexos-text-secondary">Current password</span><input type="password" autoComplete="current-password" value={currentPassword} onChange={(e) => setCurrentPassword(e.target.value)} className="mt-1.5 w-full px-3 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary focus:outline-none focus:border-nexos-accent" /></label><div className="grid grid-cols-1 md:grid-cols-2 gap-4"><label className="block"><span className="text-sm text-nexos-text-secondary">New password</span><input type="password" autoComplete="new-password" value={newPassword} onChange={(e) => setNewPassword(e.target.value)} className="mt-1.5 w-full px-3 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary focus:outline-none focus:border-nexos-accent" /></label><label className="block"><span className="text-sm text-nexos-text-secondary">Confirm new password</span><input type="password" autoComplete="new-password" value={confirmPassword} onChange={(e) => setConfirmPassword(e.target.value)} className="mt-1.5 w-full px-3 py-2.5 bg-nexos-base border border-nexos-border rounded-lg text-nexos-text-primary focus:outline-none focus:border-nexos-accent" /></label></div></div>
            <p className="text-xs text-nexos-text-secondary">Minimum 12 characters, including uppercase, lowercase, and a number.</p>
          </section>

          {(error || message) && <div className={`rounded-lg border p-3 text-sm ${error ? 'border-nexos-danger/40 text-nexos-danger' : 'border-nexos-success/40 text-nexos-success'}`}>{error || message}</div>}
          <button onClick={() => void save()} disabled={saving} className="flex items-center gap-2 px-4 py-2.5 bg-nexos-accent text-white rounded-lg text-sm font-medium hover:opacity-90 disabled:opacity-50"><Save className="w-4 h-4" />{saving ? 'Saving…' : 'Save settings'}</button>
        </>
      )}
    </div>
  )
}