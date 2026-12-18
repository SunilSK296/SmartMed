import { tokenStore } from './api'

export interface RealtimeMessage { type: string; payload: Record<string, unknown> }
type Listener = (m: RealtimeMessage) => void

/** One shared WebSocket (JWT in the query string) with automatic reconnect and fan-out to subscribers. */
class SocketManager {
  private ws: WebSocket | null = null
  private listeners = new Set<Listener>()
  private statusListeners = new Set<(connected: boolean) => void>()
  private retry = 0
  private timer: number | undefined
  private wanted = false

  private url(): string {
    const override = import.meta.env.VITE_WS_URL as string | undefined
    const base = override ?? `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`
    return `${base}?token=${encodeURIComponent(tokenStore.get() ?? '')}`
  }

  connect() {
    this.wanted = true
    if (this.ws && (this.ws.readyState === WebSocket.OPEN || this.ws.readyState === WebSocket.CONNECTING)) return
    if (!tokenStore.get()) return
    const ws = new WebSocket(this.url())
    this.ws = ws
    ws.onopen = () => { this.retry = 0; this.statusListeners.forEach((l) => l(true)) }
    ws.onmessage = (e) => {
      try { const m = JSON.parse(e.data as string) as RealtimeMessage; this.listeners.forEach((l) => l(m)) } catch { /* ignore malformed frame */ }
    }
    ws.onclose = () => {
      this.statusListeners.forEach((l) => l(false))
      this.ws = null
      if (this.wanted) {
        const delay = Math.min(15000, 1000 * 2 ** this.retry++)
        this.timer = window.setTimeout(() => this.connect(), delay)
      }
    }
    ws.onerror = () => ws.close()
  }

  disconnect() {
    this.wanted = false
    this.retry = 0
    window.clearTimeout(this.timer)
    this.ws?.close()
    this.ws = null
  }

  subscribe(l: Listener) { this.listeners.add(l); return () => { this.listeners.delete(l) } }
  onStatus(l: (c: boolean) => void) { this.statusListeners.add(l); return () => { this.statusListeners.delete(l) } }
  get connected() { return this.ws?.readyState === WebSocket.OPEN }
}

export const socket = new SocketManager()
