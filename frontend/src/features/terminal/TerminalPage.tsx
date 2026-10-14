import { useCallback, useEffect, useRef, useState } from 'react'
import { Plug, Trash2, Unplug } from 'lucide-react'
import { Terminal as XTerm } from '@xterm/xterm'
import { FitAddon } from '@xterm/addon-fit'
import '@xterm/xterm/css/xterm.css'
import { apiClient } from '@/shared/api/client'
import { useAuthStore } from '@/stores/authStore'

const MAX_FRAME = 64 * 1024
const MAX_BUFFERED = 256 * 1024
const RETRY_GRACE = 30_000

function frame(type: number, payload: Uint8Array = new Uint8Array()): ArrayBuffer {
  const result = new Uint8Array(5 + payload.length)
  result[0] = type
  new DataView(result.buffer).setUint32(1, payload.length)
  result.set(payload, 5)
  return result.buffer
}

function decodeFrame(data: ArrayBuffer): { type: number; payload: Uint8Array } | null {
  if (data.byteLength < 5 || data.byteLength > MAX_FRAME + 5) return null
  const bytes = new Uint8Array(data)
  const length = new DataView(data).getUint32(1)
  if (length > MAX_FRAME || length !== data.byteLength - 5) return null
  return { type: bytes[0], payload: bytes.slice(5) }
}

export function TerminalPage() {
  const container = useRef<HTMLDivElement>(null)
  const terminal = useRef<XTerm | null>(null)
  const fit = useRef<FitAddon | null>(null)
  const socket = useRef<WebSocket | null>(null)
  const sessionId = useRef<string | null>(null)
  const retryTimer = useRef<number | null>(null)
  const connectRef = useRef<(resume: boolean) => Promise<void>>(async () => {})
  const retryUntil = useRef(0)
  const intentionalClose = useRef(false)
  const connectTicket = useRef(0)
  const exited = useRef(false)
  const [status, setStatus] = useState('Disconnected')
  const role = useAuthStore((state) => state.user?.role)

  const sendResize = useCallback(() => {
    const ws = socket.current
    const t = terminal.current
    if (!ws || ws.readyState !== WebSocket.OPEN || !t) return
    const payload = new TextEncoder().encode(JSON.stringify({ cols: t.cols, rows: t.rows }))
    if (ws.bufferedAmount <= MAX_BUFFERED) ws.send(frame(2, payload))
  }, [])

  const connect = useCallback(async (resume: boolean) => {
    if (intentionalClose.current || socket.current || !terminal.current) return
    const ticket = ++connectTicket.current
    setStatus(resume ? 'Reconnecting…' : 'Authorizing…')
    try {
      const result = await apiClient.post<{ ticket: string }>('/api/terminal/ticket', resume && sessionId.current
        ? { sessionId: sessionId.current }
        : {})
      if (intentionalClose.current || ticket !== connectTicket.current) return
      const protocol = location.protocol === 'https:' ? 'wss' : 'ws'
      const ws = new WebSocket(`${protocol}://${location.host}/ws/terminal?ticket=${encodeURIComponent(result.ticket)}`)
      ws.binaryType = 'arraybuffer'
      socket.current = ws
      ws.onopen = () => {
        if (socket.current !== ws) return
        setStatus('Connected')
        fit.current?.fit()
        sendResize()
        terminal.current?.focus()
      }
      ws.onmessage = (event) => {
        if (socket.current !== ws) return
        if (typeof event.data === 'string') {
          try {
            const message = JSON.parse(event.data) as { type?: string; sessionId?: string }
            if (message.type === 'session' && message.sessionId) sessionId.current = message.sessionId
          } catch {
            // Ignore malformed metadata; binary PTY frames remain authoritative.
          }
          return
        }
        const decoded = decodeFrame(event.data as ArrayBuffer)
        if (!decoded) {
          setStatus('Invalid terminal data')
          ws.close()
          return
        }
        if (decoded.type === 1) terminal.current?.write(decoded.payload)
        if (decoded.type === 4) { exited.current = true; sessionId.current = null; retryUntil.current = 0; setStatus('Shell exited') }
      }
      ws.onerror = () => setStatus('Connection error')
      ws.onclose = () => {
        if (socket.current !== ws) return
        if (socket.current === ws) socket.current = null
        if (intentionalClose.current || exited.current) {
          setStatus('Disconnected')
          return
        }
        if (!retryUntil.current) retryUntil.current = Date.now() + RETRY_GRACE
        if (Date.now() < retryUntil.current) {
          setStatus('Reconnecting…')
          retryTimer.current = window.setTimeout(() => void connectRef.current(true), 1000)
        } else {
          setStatus('Disconnected')
        }
      }
    } catch {
      if (intentionalClose.current || ticket !== connectTicket.current) return
      if (!retryUntil.current) retryUntil.current = Date.now() + RETRY_GRACE
      if (Date.now() < retryUntil.current) { setStatus('Reconnecting…'); retryTimer.current = window.setTimeout(() => void connectRef.current(resume), 1000) }
      else setStatus('Unable to start terminal')
    }
  }, [sendResize])

  const disconnect = useCallback(() => {
    intentionalClose.current = true
    connectTicket.current++
    if (retryTimer.current !== null) window.clearTimeout(retryTimer.current)
    retryTimer.current = null
    const ws = socket.current
    if (ws?.readyState === WebSocket.OPEN) ws.send(frame(3))
    ws?.close()
    socket.current = null
    sessionId.current = null
    setStatus('Disconnected')
  }, [])

  useEffect(() => {
    if (role !== 'ADMIN' || !container.current) return
    intentionalClose.current = false
    retryUntil.current = 0
    exited.current = false
    const t = new XTerm({ convertEol: true, cursorBlink: true, scrollback: 2000, theme: { background: '#111827' } })
    const addon = new FitAddon()
    t.loadAddon(addon)
    t.open(container.current)
    terminal.current = t
    fit.current = addon
    connectRef.current = connect
    const input = t.onData((value) => { const ws = socket.current; const payload = new TextEncoder().encode(value); if (ws?.readyState === WebSocket.OPEN && ws.bufferedAmount <= MAX_BUFFERED && payload.length <= MAX_FRAME) ws.send(frame(1, payload)) })
    const resized = t.onResize(() => sendResize())
    const observer = new ResizeObserver(() => {
      addon.fit()
      sendResize()
    })
    observer.observe(container.current)
    addon.fit()
    void connect(false)
    return () => {
      observer.disconnect()
      input.dispose()
      resized.dispose()
      disconnect()
      t.dispose()
      terminal.current = null
      fit.current = null
    }
  }, [connect, disconnect, role, sendResize])

  if (role !== 'ADMIN') {
    return <div className="rounded-xl border border-nexos-border bg-nexos-surface p-8 text-nexos-text-secondary">Terminal access is restricted to administrators.</div>
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-nexos-text-primary">Terminal</h1>
          <p className="mt-1 text-sm text-nexos-text-secondary">Restricted non-root shell · audit events enabled</p>
        </div>
        <span className="rounded-full border border-nexos-border px-3 py-1 text-xs text-nexos-text-secondary">{status}</span>
      </div>
      <section className="rounded-xl border border-nexos-border bg-nexos-surface p-4">
        <div className="mb-3 flex items-center justify-end gap-2">
          <button onClick={() => terminal.current?.clear()} className="rounded-lg p-2 text-nexos-text-secondary hover:bg-nexos-elevated hover:text-nexos-text-primary" title="Clear terminal" aria-label="Clear terminal"><Trash2 className="h-4 w-4" /></button>
          <button onClick={disconnect} className="rounded-lg p-2 text-nexos-text-secondary hover:bg-nexos-elevated hover:text-nexos-text-primary" title="Disconnect terminal" aria-label="Disconnect terminal"><Unplug className="h-4 w-4" /></button>
          <button onClick={() => { intentionalClose.current = false; exited.current = false; retryUntil.current = Date.now() + RETRY_GRACE; void connect(Boolean(sessionId.current)) }} className="rounded-lg p-2 text-nexos-text-secondary hover:bg-nexos-elevated hover:text-nexos-text-primary" title="Reconnect terminal" aria-label="Reconnect terminal"><Plug className="h-4 w-4" /></button>
        </div>
        <div ref={container} className="h-[60vh] min-h-80 overflow-hidden rounded-lg bg-[#111827] p-2 text-left" />
      </section>
    </div>
  )
}
