import { useState } from 'react'
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { DashboardApi, ReportApi } from '../services/endpoints'
import { downloadFile, errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { Button, Card, DataTable, EmptyState, ErrorState, Field, Input, Loading, PageHeader, StatusBadge } from '../components/ui'
import { daysAgoIso, fmtDate, fmtNumber, toIsoDate } from '../utils/format'

export default function ReportsPage() {
  const { hasRole } = useAuth()
  const pm = hasRole('PHARMACY_MANAGER')
  const toast = useToast()
  const [from, setFrom] = useState(daysAgoIso(30))
  const [to, setTo] = useState(toIsoDate(new Date()))
  const range = { from: new Date(`${from}T00:00:00`).toISOString(), to: new Date(`${to}T23:59:59`).toISOString() }
  const consumption = useFetch(() => (pm ? ReportApi.consumption(range) : Promise.resolve(undefined)), [pm, from, to])
  const analytics = useFetch(() => (pm ? DashboardApi.analytics(30) : Promise.resolve(undefined)), [pm])
  const stock = useFetch(() => ReportApi.stock(), [])
  const [busy, setBusy] = useState('')

  const dl = async (key: string, path: string, params: Record<string, unknown>, name: string) => {
    setBusy(key)
    try { await downloadFile(path, params, name) } catch (e) { toast.error(errorMessage(e)) } finally { setBusy('') }
  }

  const c = consumption.data
  return (
    <>
      <PageHeader title="Reports & analytics" subtitle="Medicine-wise and department-wise consumption, stock position, PDF/CSV export" />
      {pm && (
        <>
          <Card title="Consumption report" actions={<>
            <Button small variant="secondary" loading={busy === 'c-csv'} onClick={() => void dl('c-csv', '/reports/consumption', { ...range, format: 'csv' }, 'consumption-report.csv')}>Export CSV</Button>
            <Button small variant="secondary" loading={busy === 'c-pdf'} onClick={() => void dl('c-pdf', '/reports/consumption', { ...range, format: 'pdf' }, 'consumption-report.pdf')}>Export PDF</Button></>}>
            <div className="mb-4 flex flex-wrap items-end gap-3"><Field label="From"><Input type="date" max={to} value={from} onChange={(e) => setFrom(e.target.value)} /></Field><Field label="To"><Input type="date" min={from} max={toIsoDate(new Date())} value={to} onChange={(e) => setTo(e.target.value)} /></Field>
              {c && <div className="pb-2 text-sm text-slate-500">Total <b className="text-navy-900">{fmtNumber(c.totalQuantity)}</b> units in <b className="text-navy-900">{fmtNumber(c.totalEvents)}</b> events</div>}</div>
            {consumption.loading && !c ? <Loading /> : consumption.error ? <ErrorState message={consumption.error} onRetry={consumption.reload} /> : c && (
              <div className="grid gap-5 lg:grid-cols-2">
                <div><h3 className="mb-2 text-sm font-semibold text-slate-700">Department-wise</h3>
                  {c.byDepartment.length === 0 ? <EmptyState title="No consumption in this period" /> : <div className="h-60"><ResponsiveContainer width="100%" height="100%"><BarChart data={c.byDepartment}><CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" /><XAxis dataKey="label" tick={{ fontSize: 11 }} /><YAxis tick={{ fontSize: 11 }} /><Tooltip /><Bar dataKey="quantity" name="Units" fill="#1f4a82" radius={[4, 4, 0, 0]} /></BarChart></ResponsiveContainer></div>}</div>
                <div><h3 className="mb-2 text-sm font-semibold text-slate-700">Top medicines</h3>
                  <DataTable rows={c.byMedicine.slice(0, 8)} rowKey={(r) => r.key} empty={<EmptyState title="No data" />} columns={[{ header: 'Medicine', cell: (r) => r.label }, { header: 'Units', cell: (r) => fmtNumber(r.quantity) }, { header: 'Events', cell: (r) => r.events }]} /></div>
              </div>
            )}
          </Card>
          {analytics.data && (
            <Card className="mt-5" title="Restock priority distribution (open requests)">
              <div className="h-52"><ResponsiveContainer width="100%" height="100%"><BarChart data={Object.entries(analytics.data.priorityBuckets).map(([name, value]) => ({ name, value }))}><CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" /><XAxis dataKey="name" tick={{ fontSize: 11 }} /><YAxis allowDecimals={false} tick={{ fontSize: 11 }} /><Tooltip /><Bar dataKey="value" name="Requests" fill="#2563eb" radius={[4, 4, 0, 0]} /></BarChart></ResponsiveContainer></div>
            </Card>
          )}
        </>
      )}
      <Card className="mt-5" title="Stock report" actions={<>
        <Button small variant="secondary" loading={busy === 's-csv'} onClick={() => void dl('s-csv', '/reports/stock', { format: 'csv' }, 'stock-report.csv')}>Export CSV</Button>
        <Button small variant="secondary" loading={busy === 's-pdf'} onClick={() => void dl('s-pdf', '/reports/stock', { format: 'pdf' }, 'stock-report.pdf')}>Export PDF</Button></>} pad={false}>
        {stock.loading && !stock.data ? <Loading /> : stock.error ? <div className="p-4"><ErrorState message={stock.error} onRetry={stock.reload} /></div> : (
          <DataTable rows={(stock.data?.rows ?? []).slice(0, 100)} rowKey={(r) => r.code} empty={<EmptyState title="No medicines" />}
            columns={[
              { header: 'Code', cell: (r) => r.code }, { header: 'Medicine', cell: (r) => <span className="font-medium">{r.name}</span> },
              { header: 'Usable', cell: (r) => <span className="tabular-nums">{fmtNumber(r.usable)}</span> },
              { header: 'Expired', hideBelow: 'md', cell: (r) => <span className="tabular-nums">{fmtNumber(r.expired)}</span> },
              { header: 'Reorder / critical', hideBelow: 'lg', cell: (r) => `${fmtNumber(r.reorderLevel)} / ${fmtNumber(r.criticalLevel)}` },
              { header: 'Next expiry', hideBelow: 'md', cell: (r) => fmtDate(r.nextExpiry) }, { header: 'Status', cell: (r) => <StatusBadge value={r.status} /> },
            ]} />
        )}
        {(stock.data?.rows.length ?? 0) > 100 && <p className="px-4 pb-3 text-xs text-slate-400">Showing the first 100 of {stock.data?.rows.length} medicines - exports contain all of them.</p>}
      </Card>
    </>
  )
}
