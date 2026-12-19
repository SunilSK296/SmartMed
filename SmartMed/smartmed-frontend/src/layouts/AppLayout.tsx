import { useState } from 'react'
import { NavLink, Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../features/auth/AuthContext'
import { NotificationBell } from '../features/notifications/NotificationBell'
import { useSocketStatus } from '../hooks/useRealtime'
import { cx } from '../components/ui'
import { roleLabel } from '../utils/format'
import { navGroups } from './nav'

export function AppLayout() {
  const { user, logout } = useAuth()
  const nav = useNavigate()
  const [open, setOpen] = useState(false)
  const live = useSocketStatus()
  if (!user) return null

  const groups = navGroups.map((g) => ({ ...g, items: g.items.filter((i) => i.roles.includes(user.role)) })).filter((g) => g.items.length)

  return (
    <div className="flex h-full">
      {open && <div className="fixed inset-0 z-30 bg-slate-900/40 lg:hidden" onClick={() => setOpen(false)} />}
      <aside className={cx('fixed inset-y-0 left-0 z-40 flex w-64 flex-col bg-navy-900 text-slate-200 transition-transform lg:static lg:translate-x-0', open ? 'translate-x-0' : '-translate-x-full')}>
        <div className="flex items-center gap-2.5 px-5 py-4">
          <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-white text-lg font-black text-navy-900">+</div>
          <div><div className="text-base font-bold leading-tight text-white">SmartMed</div><div className="text-[11px] text-navy-200">Pharmacy inventory</div></div>
        </div>
        <nav className="flex-1 overflow-y-auto px-3 pb-4" aria-label="Main navigation">
          {groups.map((g) => (
            <div key={g.title} className="mt-3">
              <div className="px-2 pb-1 text-[10px] font-semibold uppercase tracking-wider text-navy-300">{g.title}</div>
              {g.items.map((i) => (
                <NavLink key={i.to} to={i.to} end={i.end} onClick={() => setOpen(false)}
                  className={({ isActive }) => cx('flex items-center gap-2.5 rounded-lg px-2.5 py-2 text-sm transition', isActive ? 'bg-navy-700 font-semibold text-white' : 'text-slate-300 hover:bg-navy-800 hover:text-white')}>
                  <span className="inline-flex h-5 w-6 items-center justify-center rounded bg-navy-800/80 text-[10px] font-bold tracking-tight text-navy-200" aria-hidden>{i.icon}</span>{i.label}
                </NavLink>
              ))}
            </div>
          ))}
        </nav>
        <div className="border-t border-navy-800 px-4 py-3 text-xs text-navy-200">
          <div className="font-semibold text-white">{user.fullName}</div>
          <div>{roleLabel(user.role)}</div>
        </div>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex items-center justify-between gap-3 border-b border-slate-200 bg-white px-4 py-2.5">
          <button className="rounded-lg p-2 text-slate-600 hover:bg-slate-100 lg:hidden" onClick={() => setOpen(true)} aria-label="Open menu">
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><path d="M3 6h18M3 12h18M3 18h18" /></svg>
          </button>
          <div className="hidden text-sm text-slate-500 lg:block">Hospital pharmacy - real-time stock &amp; restock dispatcher</div>
          <div className="flex items-center gap-3">
            <span className={cx('hidden items-center gap-1.5 text-xs sm:flex', live ? 'text-emerald-700' : 'text-slate-400')} title="WebSocket connection for live updates">
              <span className={cx('h-2 w-2 rounded-full', live ? 'bg-emerald-500' : 'bg-slate-300')} />{live ? 'Live' : 'Offline'}
            </span>
            <NotificationBell />
            <button onClick={() => nav('/profile')} className="hidden rounded-lg px-2 py-1 text-left text-sm hover:bg-slate-100 sm:block">
              <div className="font-medium leading-tight text-slate-800">{user.username}</div>
              <div className="text-[11px] leading-tight text-slate-500">{roleLabel(user.role)}</div>
            </button>
            <button onClick={() => void logout().then(() => nav('/login'))} className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50">Sign out</button>
          </div>
        </header>
        <main className="flex-1 overflow-y-auto p-4 sm:p-6"><div className="mx-auto max-w-7xl"><Outlet /></div></main>
      </div>
    </div>
  )
}
