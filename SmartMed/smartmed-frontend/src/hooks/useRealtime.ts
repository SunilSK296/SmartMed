import { useEffect, useRef, useState } from 'react'
import { socket, type RealtimeMessage } from '../services/socket'

/** Subscribes to WebSocket messages of the given types (e.g. 'stock-update', 'notification'). */
export function useRealtime(types: string[], handler: (m: RealtimeMessage) => void) {
  const h = useRef(handler)
  h.current = handler
  const key = types.join('|')
  useEffect(() => socket.subscribe((m) => { if (types.includes(m.type)) h.current(m) }),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [key])
}

export function useSocketStatus(): boolean {
  const [on, setOn] = useState(socket.connected)
  useEffect(() => socket.onStatus(setOn), [])
  return on
}
