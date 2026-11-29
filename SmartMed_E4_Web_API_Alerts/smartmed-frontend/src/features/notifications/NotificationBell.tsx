import { useEffect, useRef, useState } from 'react'
import { NotificationApi } from '../../services/endpoints'
import { useFetch } from '../../hooks/useFetch'
import { useRealtime } from '../../hooks/useRealtime'
import { useToast } from '../../components/Toast'
import { Badge, cx } from '../../components/ui'
import { fmtDateTime } from '../../utils/format'

/** Bell with unread counter; new notifications arrive over the WebSocket and raise a toast (FR-20). */
export function NotificationBell() {
  const toast = useToast()
  const [open, setOpen] = useState(false)
  const box = useRef<HTMLDivElement>(null)
  const list = useFetch(() => NotificationApi.list(), [])
  const unread = useFetch(() => NotificationApi.unread(), [])

  const refresh = () => { list.reload(); unread.reload() }

  useRealtime(['notification'], (m) => {
    const p = m.payload as { title?: string; message?: string; severity?: string }
    const text = `${p.title ?? 'Notification'}${p.message ? ' - ' + p.message : ''}`
    if (p.severity === 'CRITICAL') toast.error(text); else if (p.severity === 'WARNING') toast.warning(text); else toast.info(text)
    refresh()
  })

  useEffect(() => {
    const close = (e: MouseEvent) => { if (box.current && !box.current.contains(e.target as Node)) setOpen(false) }
    document.addEventListener('mousedown', close)
    return () => document.removeEventListener('mousedown', close)
  }, [])

  const count = unread.data?.unread ?? 0
  const sev = (s: string) => (s === 'CRITICAL' ? 'red' : s === 'WARNING' ? 'amber' : 'blue')

  return (
    <div className="relative" ref={box}>
      <button onClick={() => setOpen((o) => !o)} className="relative rounded-lg p-2 text-slate-500 hover:bg-slate-100" aria-label={`Notifications (${count} unread)`}>
        <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" /><path d="M13.7 21a2 2 0 0 1-3.4 0" /></svg>
        {count > 0 && <span className="absolute -right-0.5 -top-0.5 flex h-4 min-w-4 items-center justify-center rounded-full bg-red-600 px-1 text-[10px] font-bold text-white">{count > 99 ? '99+' : count}</span>}
      </button>
      {open && (
        <div className="absolute right-0 z-40 mt-2 w-96 max-w-[90vw] rounded-xl border border-slate-200 bg-white shadow-xl">
          <div className="flex items-center justify-between border-b border-slate-100 px-4 py-2.5">
            <span className="text-sm font-semibold text-navy-900">Notifications</span>
            <button className="text-xs font-medium text-brand-600 hover:underline disabled:text-slate-400" disabled={count === 0}
              onClick={async () => { await NotificationApi.readAll(); refresh() }}>Mark all read</button>
          </div>
          <ul className="max-h-96 divide-y divide-slate-100 overflow-y-auto">
            {(list.data ?? []).length === 0 && <li className="px-4 py-8 text-center text-sm text-slate-400">No notifications</li>}
            {(list.data ?? []).map((n) => {
              const isNew = !n.readBy.length
              return (
                <li key={n.id} className={cx('cursor-pointer px-4 py-2.5 hover:bg-slate-50', isNew && 'bg-blue-50/40')}
                  onClick={async () => { await NotificationApi.read(n.id); refresh() }}>
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-sm font-medium text-slate-800">{n.title}</span>
                    <Badge tone={sev(n.severity)}>{n.severity}</Badge>
                  </div>
                  <p className="mt-0.5 text-xs text-slate-600">{n.message}</p>
                  <p className="mt-0.5 text-[11px] text-slate-400">{fmtDateTime(n.createdAt)}</p>
                </li>
              )
            })}
          </ul>
        </div>
      )}
    </div>
  )
}
