import { useState, type FormEvent } from 'react'
import { UserApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { Badge, Button, Card, Field, Input, PageHeader } from '../components/ui'
import type { Role } from '../types'
import { fmtDateTime, roleLabel } from '../utils/format'

const PERMISSIONS: Record<Role, string[]> = {
  PHARMACY_STAFF: ['Log in and search medicines', 'View stock and permitted alerts', 'Record consumption (FEFO allocated automatically)', 'View their own consumption history'],
  INVENTORY_MANAGER: ['Manage stock batches and monitor inventory', 'View low / critical stock and expiry', 'View and approve / reject prioritised restock requests', 'Manage suppliers, purchase orders and stock receipts', 'View inventory transactions and relevant audit records'],
  PHARMACY_MANAGER: ['Manage medicine master records and categories', 'View consumption analytics and department-wise reports', 'Raise emergency restock requests', 'Monitor overall pharmacy performance and engines', 'View the full audit log'],
}

export default function ProfilePage() {
  const { user, setUser } = useAuth()
  const toast = useToast()
  const [fullName, setFullName] = useState(user?.fullName ?? '')
  const [email, setEmail] = useState(user?.email ?? '')
  const [department, setDepartment] = useState(user?.department ?? '')
  const [cur, setCur] = useState('')
  const [next, setNext] = useState('')
  const [confirm, setConfirm] = useState('')
  const [busy, setBusy] = useState('')
  if (!user) return null

  const saveProfile = async (e: FormEvent) => {
    e.preventDefault(); setBusy('profile')
    try { setUser(await UserApi.update({ fullName, email, department: department || undefined })); toast.success('Profile updated') } catch (err) { toast.error(errorMessage(err)) } finally { setBusy('') }
  }
  const savePassword = async (e: FormEvent) => {
    e.preventDefault()
    if (next !== confirm) { toast.error('The new passwords do not match'); return }
    setBusy('pw')
    try { await UserApi.changePassword({ currentPassword: cur, newPassword: next }); toast.success('Password changed'); setCur(''); setNext(''); setConfirm('') } catch (err) { toast.error(errorMessage(err)) } finally { setBusy('') }
  }

  return (
    <>
      <PageHeader title="Profile & settings" subtitle={`Signed in as ${user.username}`} />
      <div className="grid gap-5 lg:grid-cols-2">
        <Card title="Profile">
          <form onSubmit={saveProfile} className="space-y-3">
            <Field label="Full name"><Input required maxLength={100} value={fullName} onChange={(e) => setFullName(e.target.value)} /></Field>
            <Field label="E-mail"><Input required type="email" value={email} onChange={(e) => setEmail(e.target.value)} /></Field>
            <Field label="Department"><Input maxLength={60} value={department} onChange={(e) => setDepartment(e.target.value)} /></Field>
            <Button type="submit" loading={busy === 'profile'}>Save profile</Button>
          </form>
        </Card>
        <Card title="Change password">
          <form onSubmit={savePassword} className="space-y-3">
            <Field label="Current password"><Input required type="password" autoComplete="current-password" value={cur} onChange={(e) => setCur(e.target.value)} /></Field>
            <Field label="New password" hint="At least 8 characters"><Input required minLength={8} type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} /></Field>
            <Field label="Repeat new password"><Input required type="password" autoComplete="new-password" value={confirm} onChange={(e) => setConfirm(e.target.value)} /></Field>
            <Button type="submit" loading={busy === 'pw'}>Change password</Button>
          </form>
        </Card>
        <Card title="Your role" className="lg:col-span-2">
          <div className="mb-2 flex items-center gap-2"><Badge tone="blue">{roleLabel(user.role)}</Badge><span className="text-xs text-slate-400">Last sign-in {fmtDateTime(user.lastLoginAt)}</span></div>
          <ul className="list-inside list-disc space-y-1 text-sm text-slate-600">{PERMISSIONS[user.role].map((p) => <li key={p}>{p}</li>)}</ul>
          <p className="mt-3 text-xs text-slate-400">Permissions are enforced by the server on every request; hiding a menu entry is only a convenience.</p>
        </Card>
      </div>
    </>
  )
}
