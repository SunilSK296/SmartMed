import { useState, type FormEvent } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../features/auth/AuthContext'
import { Button, Field, Input } from '../components/ui'
import { errorMessage } from '../services/api'

const DEMO = [
  { u: 'staff', p: 'Staff@12345', r: 'Pharmacy Staff' },
  { u: 'inventory', p: 'Inventory@12345', r: 'Inventory Manager' },
  { u: 'manager', p: 'Manager@12345', r: 'Pharmacy Manager' },
]

export default function LoginPage() {
  const { user, login } = useAuth()
  const nav = useNavigate()
  const loc = useLocation() as { state?: { from?: string } }
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()

  if (user) return <Navigate to={loc.state?.from ?? '/'} replace />

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true); setError(undefined)
    try { await login(username.trim(), password); nav(loc.state?.from ?? '/', { replace: true }) } catch (err) { setError(errorMessage(err)) } finally { setBusy(false) }
  }

  return (
    <div className="flex min-h-full items-center justify-center bg-gradient-to-br from-navy-900 via-navy-800 to-navy-600 p-4">
      <div className="w-full max-w-md">
        <div className="mb-6 text-center text-white">
          <div className="mx-auto mb-3 flex h-14 w-14 items-center justify-center rounded-2xl bg-white text-3xl font-black text-navy-900">+</div>
          <h1 className="text-2xl font-bold">SmartMed</h1>
          <p className="text-sm text-navy-200">Real-time medicine tracking &amp; intelligent restock dispatcher</p>
        </div>
        <form onSubmit={submit} className="space-y-4 rounded-2xl bg-white p-6 shadow-2xl" aria-label="Sign in">
          <h2 className="text-lg font-semibold text-navy-900">Sign in</h2>
          {error && <div role="alert" className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{error}</div>}
          <Field label="Username"><Input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" autoFocus required /></Field>
          <Field label="Password"><Input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required /></Field>
          <Button type="submit" className="w-full" loading={busy}>Sign in</Button>
        </form>
        <div className="mt-4 rounded-xl bg-white/10 p-4 text-xs text-navy-100 backdrop-blur">
          <div className="mb-2 font-semibold text-white">Demo accounts (development data only)</div>
          <ul className="space-y-1">
            {DEMO.map((d) => (
              <li key={d.u} className="flex items-center justify-between">
                <span>{d.r}: <code className="text-white">{d.u}</code> / <code className="text-white">{d.p}</code></span>
                <button type="button" className="rounded bg-white/20 px-2 py-0.5 text-white hover:bg-white/30" onClick={() => { setUsername(d.u); setPassword(d.p) }}>Fill</button>
              </li>
            ))}
          </ul>
        </div>
      </div>
    </div>
  )
}
