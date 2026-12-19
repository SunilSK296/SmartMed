import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from '../features/auth/AuthContext'
import { Loading } from './ui'
import type { Role } from '../types'

/** Redirects anonymous visitors to the login page. */
export function RequireAuth() {
  const { user, loading } = useAuth()
  const loc = useLocation()
  if (loading) return <div className="h-full pt-24"><Loading label="Restoring session..." /></div>
  return user ? <Outlet /> : <Navigate to="/login" replace state={{ from: loc.pathname }} />
}

/** Shows a "not allowed" page when the role is missing (the API would answer 403 anyway). */
export function RequireRole({ roles }: { roles: Role[] }) {
  const { user } = useAuth()
  if (user && !roles.includes(user.role)) {
    return (
      <div className="mx-auto mt-16 max-w-md rounded-xl border border-amber-200 bg-amber-50 p-6 text-center">
        <div className="text-3xl">🔒</div>
        <h2 className="mt-2 text-lg font-semibold text-amber-900">Not available for your role</h2>
        <p className="mt-1 text-sm text-amber-800">This screen is restricted. Ask a manager if you need access.</p>
      </div>
    )
  }
  return <Outlet />
}
