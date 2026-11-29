import { Fragment, useState } from 'react'
import { AuditApi } from '../services/endpoints'
import { useFetch } from '../hooks/useFetch'
import { useDebounce } from '../hooks/useDebounce'
import { useAuth } from '../features/auth/AuthContext'
import { Badge, Card, EmptyState, ErrorState, Field, Input, Loading, PageHeader, Pagination, Select } from '../components/ui'
import { fmtDateTime } from '../utils/format'

export default function AuditLogsPage() {
  const { hasRole } = useAuth()
  const pm = hasRole('PHARMACY_MANAGER')
  const [category, setCategory] = useState('')
  const [action, setAction] = useState('')
  const [username, setUsername] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)
  const [open, setOpen] = useState<string>()
  const da = useDebounce(action)
  const du = useDebounce(username)
  const list = useFetch(() => AuditApi.list({ category, action: da, username: du, page, size: 25, from: from ? new Date(`${from}T00:00:00`).toISOString() : undefined, to: to ? new Date(`${to}T23:59:59`).toISOString() : undefined }), [category, da, du, from, to, page])
  const cats = pm ? ['STOCK', 'MEDICINE', 'RESTOCK', 'PROCUREMENT', 'SECURITY', 'SYSTEM'] : ['STOCK', 'RESTOCK', 'PROCUREMENT']
  const tone = (c: string) => (c === 'STOCK' ? 'blue' : c === 'RESTOCK' ? 'purple' : c === 'SECURITY' ? 'red' : c === 'PROCUREMENT' ? 'green' : 'slate')

  return (
    <>
      <PageHeader title="Audit log" subtitle={pm ? 'Every stock-changing and administrative operation: who, when, what, which medicine' : 'Stock, restock and procurement records'} />
      <Card>
        <div className="mb-4 grid gap-3 md:grid-cols-5">
          <Field label="Category"><Select value={category} onChange={(e) => { setCategory(e.target.value); setPage(0) }}><option value="">All</option>{cats.map((c) => <option key={c}>{c}</option>)}</Select></Field>
          <Field label="Action contains"><Input value={action} onChange={(e) => { setAction(e.target.value); setPage(0) }} placeholder="e.g. CONSUMPTION" /></Field>
          <Field label="User"><Input value={username} onChange={(e) => { setUsername(e.target.value); setPage(0) }} /></Field>
          <Field label="From"><Input type="date" value={from} onChange={(e) => { setFrom(e.target.value); setPage(0) }} /></Field>
          <Field label="To"><Input type="date" value={to} onChange={(e) => { setTo(e.target.value); setPage(0) }} /></Field>
        </div>
        {list.loading && !list.data ? <Loading /> : list.error ? <ErrorState message={list.error} onRetry={list.reload} /> : (list.data?.content.length ?? 0) === 0 ? <EmptyState title="No audit records" /> : (
          <>
            <div className="overflow-x-auto"><table className="min-w-full divide-y divide-slate-100"><thead className="bg-slate-50"><tr><th className="th">Time</th><th className="th">User</th><th className="th">Category</th><th className="th">Action</th><th className="th">Medicine</th><th className="th" /></tr></thead>
              <tbody className="divide-y divide-slate-100">
                {list.data!.content.map((a) => (
                  <Fragment key={a.id}>
                    <tr className="cursor-pointer hover:bg-navy-50/60" onClick={() => setOpen(open === a.id ? undefined : a.id)}>
                      <td className="td whitespace-nowrap">{fmtDateTime(a.timestamp)}</td><td className="td">{a.username}<div className="text-xs text-slate-400">{a.role}</div></td>
                      <td className="td"><Badge tone={tone(a.category)}>{a.category}</Badge></td><td className="td font-mono text-xs">{a.action}</td><td className="td">{a.medicineName ?? '-'}</td><td className="td text-xs text-brand-600">{open === a.id ? 'Hide' : 'Details'}</td>
                    </tr>
                    {open === a.id && <tr><td colSpan={6} className="bg-slate-50 px-4 py-3"><pre className="whitespace-pre-wrap text-xs text-slate-700">{JSON.stringify({ entity: `${a.entityType ?? ''} ${a.entityId ?? ''}`.trim(), ...a.details }, null, 2)}</pre></td></tr>}
                  </Fragment>))}
              </tbody></table></div>
            <Pagination page={list.data!.page} totalPages={list.data!.totalPages} total={list.data!.totalElements} onPage={setPage} />
          </>
        )}
      </Card>
    </>
  )
}
