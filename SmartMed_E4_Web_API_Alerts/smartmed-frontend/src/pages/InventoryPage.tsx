import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Cell, Pie, PieChart, ResponsiveContainer, Tooltip, Legend } from 'recharts'
import { BatchApi, DashboardApi, MedicineApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useRealtime } from '../hooks/useRealtime'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { Button, Card, ConfirmDialog, DataTable, EmptyState, ErrorState, Loading, PageHeader, StatCard, StatusBadge } from '../components/ui'
import { fmtDate, fmtNumber, relativeDays } from '../utils/format'

const COLORS: Record<string, string> = { OK: '#10b981', LOW: '#f59e0b', CRITICAL: '#ef4444', OUT: '#7f1d1d' }

export default function InventoryPage() {
  const nav = useNavigate()
  const toast = useToast()
  const { hasRole } = useAuth()
  const summary = useFetch(() => DashboardApi.summary(), [])
  const analytics = useFetch(() => DashboardApi.analytics(7), [])
  const attention = useFetch(async () => {
    const [crit, low, out] = await Promise.all([
      MedicineApi.search({ stockStatus: 'CRITICAL', size: 8, sort: 'totalQuantity,asc', active: true }),
      MedicineApi.search({ stockStatus: 'LOW', size: 8, sort: 'totalQuantity,asc', active: true }),
      MedicineApi.search({ stockStatus: 'OUT', size: 8, active: true }),
    ])
    return [...out.content, ...crit.content, ...low.content]
  }, [])
  const expiring = useFetch(() => BatchApi.list({ expiringWithinDays: 30, size: 8, sort: 'expiryDate,asc' }), [])
  const expired = useFetch(() => BatchApi.list({ status: 'EXPIRED', size: 8 }), [])
  const [confirm, setConfirm] = useState(false)
  const [busy, setBusy] = useState(false)

  useRealtime(['stock-update'], () => { summary.reload(); attention.reload(); expiring.reload(); expired.reload(); analytics.reload() })

  const sweep = async () => {
    setBusy(true)
    try { const r = await DashboardApi.expirySweep(); toast.success(`${r.writeOffEventsSubmitted} write-off event(s) submitted to the stock engine`); setConfirm(false); setTimeout(() => { expired.reload(); summary.reload() }, 1500) } catch (e) { toast.error(errorMessage(e)) } finally { setBusy(false) }
  }

  const s = summary.data
  const pie = Object.entries(analytics.data?.stockStatus ?? {}).map(([name, value]) => ({ name, value })).filter((x) => x.value > 0)

  return (
    <>
      <PageHeader title="Inventory dashboard" subtitle="Stock levels, expiry and items needing attention" />
      {summary.error ? <ErrorState message={summary.error} onRetry={summary.reload} /> : !s ? <Loading /> : (
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-5">
          <StatCard label="Medicines" value={fmtNumber(s.activeMedicines)} hint={`${fmtNumber(s.totalUnits)} units`} />
          <StatCard label="Out of stock" value={s.outOfStock} tone={s.outOfStock ? 'red' : 'green'} />
          <StatCard label="Critical" value={s.criticalStock} tone={s.criticalStock ? 'red' : 'green'} />
          <StatCard label="Low" value={s.lowStock} tone={s.lowStock ? 'amber' : 'green'} />
          <StatCard label="Expiring ≤ 30d" value={s.expiringSoon} tone={s.expiringSoon ? 'amber' : 'green'} hint={`${s.expired} expired`} />
        </div>
      )}
      <div className="mt-5 grid gap-5 lg:grid-cols-3">
        <Card title="Stock status distribution">
          {pie.length === 0 ? <EmptyState title="No data" /> : (
            <div className="h-60"><ResponsiveContainer width="100%" height="100%"><PieChart><Pie data={pie} dataKey="value" nameKey="name" innerRadius={45} outerRadius={80} paddingAngle={2}>{pie.map((p) => <Cell key={p.name} fill={COLORS[p.name] ?? '#64748b'} />)}</Pie><Tooltip /><Legend /></PieChart></ResponsiveContainer></div>
          )}
        </Card>
        <Card title="Needs attention (lowest stock first)" className="lg:col-span-2" pad={false}>
          <DataTable rows={attention.data ?? []} rowKey={(m) => m.id} onRowClick={(m) => nav(`/medicines/${m.id}`)} empty={<EmptyState title="All medicines are above their reorder level" />}
            columns={[{ header: 'Medicine', cell: (m) => <span className="font-medium">{m.name}</span> }, { header: 'Stock', cell: (m) => <span className="tabular-nums">{fmtNumber(m.totalQuantity)} / {fmtNumber(m.reorderLevel)}</span> }, { header: 'Status', cell: (m) => <StatusBadge value={m.stockStatus} /> }]} />
        </Card>
        <Card title="Expiring within 30 days" className="lg:col-span-2" pad={false}>
          <DataTable rows={expiring.data?.content ?? []} rowKey={(b) => b.id} onRowClick={(b) => nav(`/medicines/${b.medicineId}`)} empty={<EmptyState title="No batches expire within 30 days" />}
            columns={[{ header: 'Medicine', cell: (b) => <span className="font-medium">{b.medicineName}</span> }, { header: 'Batch', cell: (b) => b.batchNumber }, { header: 'Qty', cell: (b) => fmtNumber(b.quantity) }, { header: 'Expiry', cell: (b) => `${fmtDate(b.expiryDate)} (${relativeDays(b.daysToExpiry)})` }]} />
        </Card>
        <Card title="Expired stock awaiting write-off" actions={hasRole('INVENTORY_MANAGER') && <Button small variant="danger" onClick={() => setConfirm(true)}>Run expiry sweep</Button>} pad={false}>
          <DataTable rows={expired.data?.content ?? []} rowKey={(b) => b.id} empty={<EmptyState title="No expired stock" />}
            columns={[{ header: 'Medicine', cell: (b) => b.medicineName }, { header: 'Qty', cell: (b) => fmtNumber(b.quantity) }, { header: 'Expired', cell: (b) => fmtDate(b.expiryDate) }]} />
        </Card>
      </div>
      <ConfirmDialog open={confirm} danger loading={busy} title="Write off expired stock" confirmLabel="Write off" onCancel={() => setConfirm(false)} onConfirm={() => void sweep()}
        message="Every batch that is past its expiry date and still holds stock will be written off through the stock engine (audited, idempotent). This cannot be undone." />
    </>
  )
}
