import { useEffect, useRef, useState } from 'react'
import { Terminal } from 'xterm'
import { FitAddon } from 'xterm-addon-fit'
import { WebLinksAddon } from 'xterm-addon-web-links'
import { Loader2, X, Maximize2, Minimize2, Copy, Trash2, AlertCircle, CheckCircle } from 'lucide-react'

export function TerminalPage() {
  const terminalRef = useRef(null)
  const terminalInstance = useRef(null)
  const fitAddon = useRef(null)
  const websocketRef = useRef(null)
  const [connected, setConnected] = useState(false)
  const [connecting, setConnecting] = useState(false)
  const [error, setError] = useState('')
  const [fullscreen, setFullscreen] = useState(false)
  const [outputBuffer, setOutputBuffer] = useState('')
  const [inputBuffer, setInputBuffer] = useState('')

  useEffect(() => {
    if (!terminalRef.current) return

    // Initialize xterm.js
    const term = new Terminal({
      cursorBlink: true,
      fontSize: 14,
      fontFamily: 'JetBrains Mono, Menlo, monospace',
      theme: {
        background: '#0f1115',
        foreground: '#e8eaf0',
        cursor: '#4f7cff',
        selection: 'rgba(79, 124, 255, 0.3)',
        black: '#161923',
        red: '#f87171',
        green: '#34d399',
        yellow: '#fbbf24',
        blue: '#4f7cff',
        magenta: '#c084fc',
        cyan: '#22d3ee',
        white: '#e8eaf0',
        brightBlack: '#6b7280',
        brightRed: '#fca5a5',
        brightGreen: '#6ee7b7',
        brightYellow: '#fde047',
        brightBlue: '#93c5fd',
        brightMagenta: '#d8b4fe',
        brightCyan: '#67e8f9',
        brightWhite: '#f3f4f6',
      },
    })

    const fit = new FitAddon()
    const webLinks = new WebLinksAddon()

    term.loadAddon(fit)
    term.loadAddon(webLinks)

    term.open(terminalRef.current)
    fit.fit()

    terminalInstance.current = term
    fitAddon.current = fit

    // Handle resize
    const handleResize = () => {
      if (fitAddon.current) {
        fitAddon.current.fit()
        // Send resize to backend if connected
        if (websocketRef.current?.readyState === WebSocket.OPEN) {
          websocketRef.current.send(JSON.stringify({
            type: 'resize',
            cols: term.cols,
            rows: term.rows,
          }))
        }
      }
    }

    window.addEventListener('resize', handleResize)

    // Handle data from terminal (user input)
    term.onData((data) => {
      if (websocketRef.current?.readyState === WebSocket.OPEN) {
        websocketRef.current.send(JSON.stringify({
          type: 'data',
          data: data,
        }))
      }
    })

    // Cleanup
    return () => {
      window.removeEventListener('resize', handleResize)
      term.dispose()
      if (websocketRef.current) {
        websocketRef.current.close()
      }
    }
  }, [])

  const connect = async () => {
    if (connecting || connected) return

    setConnecting(true)
    setError('')

    try {
      // In a real implementation, we would:
      // 1. POST /api/terminal/ticket to get a one-time ticket
      // 2. Connect to wss://host/ws/terminal?ticket=<ticket>

      // For V0.1 placeholder, we simulate connection
      await new Promise(resolve => setTimeout(resolve, 1000))

      // Simulate WebSocket connection
      const ws = new WebSocket('ws://localhost:8080/ws/terminal')
      websocketRef.current = ws

      ws.onopen = () => {
        setConnected(true)
        setConnecting(false)
        terminalInstance.current?.write('\r\n\x1b[32mConnected to NexOS Terminal\x1b[0m\r\n')
        terminalInstance.current?.write('\x1b[90mThis is a placeholder. Full PTY implementation coming in V0.2.\x1b[0m\r\n')
        terminalInstance.current?.write('\x1b[90mType "help" for available commands.\x1b[0m\r\n\r\n')
        terminalInstance.current?.write('$ ')
      }

      ws.onmessage = (event) => {
        const message = JSON.parse(event.data)
        if (message.type === 'data') {
          terminalInstance.current?.write(message.data)
        } else if (message.type === 'error') {
          terminalInstance.current?.write(`\r\n\x1b[31mError: ${message.message}\x1b[0m\r\n$ `)
        }
      }

      ws.onclose = () => {
        setConnected(false)
        terminalInstance.current?.write('\r\n\x1b[33mDisconnected from terminal\x1b[0m\r\n')
      }

      ws.onerror = (err) => {
        setError('Failed to connect to terminal')
        setConnecting(false)
      }
    } catch (err) {
      setError(err.message || 'Failed to connect')
      setConnecting(false)
    }
  }

  const disconnect = () => {
    if (websocketRef.current) {
      websocketRef.current.close()
      websocketRef.current = null
    }
    setConnected(false)
  }

  const handleKeyDown = (e) => {
    if (e.key === 'Enter') {
      e.preventDefault()
      if (websocketRef.current?.readyState === WebSocket.OPEN && inputBuffer.trim()) {
        websocketRef.current.send(JSON.stringify({
          type: 'data',
          data: inputBuffer + '\r',
        }))
        setInputBuffer('')
      }
    }
  }

  const clearTerminal = () => {
    terminalInstance.current?.clear()
    terminalInstance.current?.write('$ ')
  }

  // For demonstration - simulate some commands
  const simulateCommand = (command) => {
    terminalInstance.current?.write(command + '\r\n')

    const responses = {
      'help': 'Available commands:\r\n  help     - Show this help\r\n  clear    - Clear terminal\r\n  echo     - Echo arguments\r\n  date     - Show current date\r\n  whoami   - Show current user\r\n',
      'clear': '',
      'date': new Date().toString(),
      'whoami': 'nexos-user',
      'echo': command.slice(5),
      'ls': 'Desktop  Documents  Downloads  Music  Pictures  Videos',
      'pwd': '/home/nexos-user',
    }

    const response = responses[command.split(' ')[0]] || `\x1b[31mCommand not found: ${command.split(' ')[0]}\x1b[0m`
    if (response) {
      terminalInstance.current?.write(response + '\r\n')
    }
    terminalInstance.current?.write('$ ')
  }

  return (
    <div className="h-full flex flex-col bg-nexos-base">
      {/* Terminal Header */}
      <div className="flex items-center justify-between p-3 bg-nexos-surface border-b border-nexos-border">
        <div className="flex items-center gap-3">
          <div className="flex items-center gap-2">
            <span className={`w-3 h-3 rounded-full ${connected ? 'bg-nexos-success' : 'bg-nexos-text-secondary'}`} />
            <span className="text-sm font-medium text-nexos-text-primary">
              {connected ? 'Connected' : 'Disconnected'}
            </span>
          </div>
          <span className="text-xs text-nexos-text-secondary px-2 py-0.5 bg-nexos-base rounded">
            {connected ? `Cols: ${terminalInstance.current?.cols || 0} Rows: ${terminalInstance.current?.rows || 0}` : 'Not connected'}
          </span>
        </div>

        <div className="flex items-center gap-2">
          {!connected && !connecting && (
            <button
              onClick={connect}
              disabled={connecting}
              className="flex items-center gap-2 px-3 py-1.5 bg-nexos-accent text-white text-sm rounded-lg hover:bg-nexos-accent/90 transition-colors"
            >
              <Loader2 className="w-4 h-4" />
              Connect
            </button>
          )}

          {connected && (
            <>
              <button
                onClick={clearTerminal}
                className="p-1.5 text-nexos-text-secondary hover:text-nexos-text-primary hover:bg-nexos-elevated rounded transition-colors"
                title="Clear terminal"
              >
                <Trash2 className="w-4 h-4" />
              </button>
              <button
                onClick={disconnect}
                className="p-1.5 text-nexos-text-secondary hover:text-nexos-danger hover:bg-nexos-elevated rounded transition-colors"
                title="Disconnect"
              >
                <X className="w-4 h-4" />
              </button>
            </>
          )}

          {connecting && (
            <div className="flex items-center gap-2 text-nexos-text-secondary">
              <Loader2 className="w-4 h-4 animate-spin" />
              Connecting...
            </div>
          )}
        </div>
      </div>

      {/* Terminal Area */}
      <div className="flex-1 relative overflow-hidden">
        <div
          ref={terminalRef}
          className="w-full h-full"
        />

        {!connected && (
          <div className="absolute inset-0 flex flex-col items-center justify-center bg-nexos-base/95 p-8">
            <div className="text-center max-w-md">
              <div className="w-20 h-20 rounded-full bg-nexos-accent/10 flex items-center justify-center mx-auto mb-6">
                <Terminal className="w-10 h-10 text-nexos-accent" />
              </div>
              <h2 className="text-xl font-semibold text-nexos-text-primary mb-2">Web Terminal</h2>
              <p className="text-nexos-text-secondary mb-6">
                Connect to a browser-based Linux terminal. This feature uses xterm.js
                and communicates via WebSocket to a PTY on the server.
              </p>
              <div className="bg-nexos-surface border border-nexos-border rounded-lg p-4 mb-6 text-left">
                <h3 className="font-medium text-nexos-text-primary mb-2">V0.1 Placeholder</h3>
                <ul className="text-sm text-nexos-text-secondary space-y-1">
                  <li>• Full PTY implementation requires the nexos-agent (Go binary)</li>
                  <li>• Agent communicates via Unix socket with Spring Boot</li>
                  <li>• Shell runs as restricted user (not root)</li>
                  <li>• Session recording and audit logging planned</li>
                </ul>
              </div>
              <button
                onClick={connect}
                disabled={connecting}
                className="px-6 py-2.5 bg-nexos-accent text-white rounded-lg hover:bg-nexos-accent/90 transition-colors"
              >
                {connecting ? 'Connecting...' : 'Connect to Terminal'}
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Status Bar */}
      <div className="px-3 py-1.5 bg-nexos-surface border-t border-nexos-border flex items-center justify-between text-xs">
        <span className="text-nexos-text-secondary">
          NexOS Terminal • {connected ? 'Live PTY' : 'Disconnected'}
        </span>
        <span className="text-nexos-text-secondary">
          F11: Fullscreen • Ctrl+C: Interrupt
        </span>
      </div>

      {error && (
        <div className="fixed bottom-20 right-4 z-50 bg-nexos-danger/90 text-white px-4 py-3 rounded-lg shadow-lg flex items-center gap-2">
          <AlertCircle className="w-5 h-5" />
          <span>{error}</span>
          <button onClick={() => setError('')} className="ml-2 p-1 hover:bg-white/20 rounded">
            <X className="w-4 h-4" />
          </button>
        </div>
      )}
    </div>
  )
}