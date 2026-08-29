import { Cpu, HardDrive, Network, Server } from 'lucide-react'

export function DashboardPage() {
  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-nexos-text-primary">Dashboard</h1>
        <p className="text-nexos-text-secondary mt-1">NexOS v0.1 — Phase 1</p>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard icon={Cpu} label="CPU" value="—" sublabel="Live metrics in Phase 2" />
        <StatCard icon={HardDrive} label="Memory" value="—" sublabel="Live metrics in Phase 2" />
        <StatCard icon={HardDrive} label="Storage" value="—" sublabel="Live metrics in Phase 2" />
        <StatCard icon={Network} label="Network" value="—" sublabel="Live metrics in Phase 2" />
      </div>

      <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
        <h2 className="text-lg font-semibold text-nexos-text-primary mb-4 flex items-center gap-2">
          <Server className="w-5 h-5 text-nexos-accent" />
          Running Apps
        </h2>
        <div className="bg-nexos-base rounded-lg p-8 text-center">
          <p className="text-nexos-text-secondary">No apps installed yet.</p>
          <p className="text-nexos-text-secondary text-sm mt-1">App Store comes in Phase 3.</p>
        </div>
      </div>

      <div className="bg-nexos-surface border border-nexos-border rounded-xl p-6">
        <h2 className="text-lg font-semibold text-nexos-text-primary mb-4">Phase 1 Complete</h2>
        <div className="space-y-2 text-sm text-nexos-text-secondary">
          <PhaseCheck label="Spring Boot 4 + SQLite WAL" done />
          <PhaseCheck label="Argon2id password hashing" done />
          <PhaseCheck label="JWT + httpOnly refresh cookies" done />
          <PhaseCheck label="PathSandbox filesystem guard" done />
          <PhaseCheck label="RBAC roles (Admin/Operator/Viewer)" done />
          <PhaseCheck label="Login rate limiting" done />
          <PhaseCheck label="Security tests (PathSandbox fuzzing)" done />
          <PhaseCheck label="CI/CD pipelines (GitHub Actions)" done />
          <PhaseCheck label="React 19 + Tailwind + NexOS design tokens" done />
        </div>
      </div>
    </div>
  )
}

function StatCard({
  icon: Icon,
  label,
  value,
  sublabel,
}: {
  icon: React.ElementType
  label: string
  value: string
  sublabel: string
}) {
  return (
    <div className="bg-nexos-surface border border-nexos-border rounded-xl p-4">
      <div className="flex items-center gap-3 mb-3">
        <div className="p-2 rounded-lg bg-nexos-accent/15">
          <Icon className="w-5 h-5 text-nexos-accent" />
        </div>
        <span className="text-sm font-medium text-nexos-text-secondary">{label}</span>
      </div>
      <p className="text-2xl font-bold text-nexos-text-primary">{value}</p>
      <p className="text-xs text-nexos-text-secondary mt-1">{sublabel}</p>
    </div>
  )
}

function PhaseCheck({ label, done }: { label: string; done: boolean }) {
  return (
    <div className="flex items-center gap-2">
      <div className={`w-4 h-4 rounded-full flex items-center justify-center ${done ? 'bg-nexos-success' : 'bg-nexos-warning'}`}>
        {done && <span className="text-white text-xs">✓</span>}
      </div>
      <span className={done ? 'text-nexos-success' : 'text-nexos-warning'}>{label}</span>
    </div>
  )
}
