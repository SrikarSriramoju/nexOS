import { useEffect, useRef, useCallback, useState } from 'react'
import { useAuthStore } from '../../stores/auth.js'

export function useWebSocket(url, options = {}) {
  const { onMessage, onOpen, onClose, onError, reconnect = true, reconnectInterval = 1000, maxReconnectInterval = 30000 } = options
  const wsRef = useRef(null)
  const reconnectTimeoutRef = useRef(null)
  const reconnectAttemptsRef = useRef(0)
  const [status, setStatus] = useState('disconnected')
  const { getAccessToken } = useAuthStore()

  const connect = useCallback(() => {
    if (wsRef.current?.readyState === WebSocket.OPEN) return

    const token = getAccessToken()
    const wsUrl = token ? `${url}?ticket=${token}` : url

    try {
      const ws = new WebSocket(wsUrl)
      wsRef.current = ws

      ws.onopen = (event) => {
        setStatus('connected')
        reconnectAttemptsRef.current = 0
        onOpen?.(event)
      }

      ws.onmessage = (event) => {
        try {
          const data = JSON.parse(event.data)
          onMessage?.(data)
        } catch (error) {
          console.error('Failed to parse WebSocket message:', error)
        }
      }

      ws.onclose = (event) => {
        setStatus('disconnected')
        onClose?.(event)

        if (reconnect && !event.wasClean) {
          const delay = Math.min(
            reconnectInterval * Math.pow(2, reconnectAttemptsRef.current),
            maxReconnectInterval
          )
          reconnectAttemptsRef.current += 1

          reconnectTimeoutRef.current = setTimeout(() => {
            setStatus('reconnecting')
            connect()
          }, delay)
        }
      }

      ws.onerror = (event) => {
        onError?.(event)
      }
    } catch (error) {
      console.error('WebSocket connection error:', error)
      setStatus('error')
    }
  }, [url, getAccessToken, onMessage, onOpen, onClose, onError, reconnect, reconnectInterval, maxReconnectInterval])

  const disconnect = useCallback(() => {
    if (reconnectTimeoutRef.current) {
      clearTimeout(reconnectTimeoutRef.current)
    }
    if (wsRef.current) {
      wsRef.current.close(1000, 'Client disconnect')
      wsRef.current = null
    }
    setStatus('disconnected')
  }, [])

  const send = useCallback((data) => {
    if (wsRef.current?.readyState === WebSocket.OPEN) {
      wsRef.current.send(JSON.stringify(data))
    }
  }, [])

  useEffect(() => {
    connect()
    return () => disconnect()
  }, [connect, disconnect])

  return { status, send, connect, disconnect }
}