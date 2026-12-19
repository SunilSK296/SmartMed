import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from '../features/auth/AuthContext'
import { Loading } from './ui'
import type { Role } from '../types'

export function RequireAuth() {
  const { user, loading } = useAuth()
  const loc = useLocation()
  if (loading) return <div className="h-full pt-24"><Loading label="Restoring session..." /></div>
  return user ? <Outlet /> : <Navigate to="/login" replace state={{ from: loc.pathname }} />
}

export function RequireRole({ roles }: { roles: Role[] }) {
  const { user } = useAuth()
  if (user && !roles.includes(user.role)) {
    return (
      <div className="mx-auto mt-16 max-w-md rounded-xl border border-amber-200 bg-amber-50 p-6 text-center">
        <div className="mx-auto flex h-10 w-10 items-center justify-center rounded-full bg-amber-100 text-amber-700" aria-hidden>
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><rect x="3" y="11" width="18" height="11" rx="2" /><path d="M7 11V7a5 5 0 0 1 10 0v4" /></svg>
        </div>
        <h2 className="mt-2 text-lg font-semibold text-amber-900">Not available for your role</h2>
        <p className="mt-1 text-sm text-amber-800">This screen is restricted. Ask a manager if you need access.</p>
      </div>
    )
  }
  return <Outlet />
}
