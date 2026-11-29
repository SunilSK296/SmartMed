import { Link, useNavigate } from 'react-router-dom'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { DashboardApi, RestockApi } from '../services/endpoints'
import { useFetch } from '../hooks/useFetch'
import { useRealtime } from '../hooks/useRealtime'
import { useAuth } from '../features/auth/AuthContext'
import { Badge, Button, Card, DataTable, EmptyState, ErrorState, Loading, PageHeader, StatCard, StatusBadge } from '../components/ui'
import { fmtNumber, relativeDays, roleLabel, titleCase } from '../utils/format'

export default function DashboardPage() {
  const { user, hasRole } = useAuth()
  const nav = useNavigate()
  const manager = hasRole('INVENTORY_MANAGER', 'PHARMACY_MANAGER')
  const summary = useFetch(() => DashboardApi.summary(), [])
  const alerts = useFetch(() => DashboardApi.alerts({ size: 6, status: 'OPEN' }), [])
  const analytics = useFetch(() => (manager ? DashboardApi.analytics(14) : Promise.resolve(undefined)), [manager])
  const queue = useFetch(() => (manager ? RestockApi.priority() : Promise.resolve([])), [manager])

  let timer: number | undefined
  useRealtime(['stock-update'], () => {
    window.clearTimeout(timer)
    timer = window.setTimeout(() => { summary.reload(); alerts.reload(); if (manager) queue.reload() }, 800)
  })

  const s = summary.data
  return (
    <>
      <PageHeader title={`Welcome, ${user?.fullName.split(' ')[0] ?? ''}`} subtitle={`${roleLabel(user?.role)} dashboard - live stock position`}
        actions={hasRole('PHARMACY_STAFF') ? <Button onClick={() => nav('/consumption/new')}>Record consumption</Button> : undefined} />
      {summary.loading && !s ? <Loading /> : summary.error ? <ErrorState message={summary.error} onRetry={summary.reload} /> : s && (
        <>
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <StatCard label="Active medicines" value={fmtNumber(s.activeMedicines)} hint={`${fmtNumber(s.totalUnits)} units on hand`} onClick={() => nav('/medicines')} />
            <StatCard label="Critical / out of stock" value={fmtNumber(s.criticalStock + s.outOfStock)} tone={s.criticalStock + s.outOfStock ? 'red' : 'green'} hint={`${s.outOfStock} out of stock`} onClick={() => nav('/medicines?stockStatus=CRITICAL')} />
            <StatCard label="Low stock" value={fmtNumber(s.lowStock)} tone={s.lowStock ? 'amber' : 'green'} hint="below reorder level" onClick={() => nav('/medicines?stockStatus=LOW')} />
            <StatCard label="Expiring ≤ 30 days" value={fmtNumber(s.expiringSoon)} tone={s.expiringSoon ? 'amber' : 'green'} hint={`${s.expired} expired batch(es)`} onClick={() => nav('/alerts')} />
            <StatCard label="Consumed today" value={fmtNumber(s.consumptionToday)} hint={`${s.consumptionEventsToday} dispensing events`} />
            {manager && <>
              <StatCard label="Open restock requests" value={fmtNumber(s.openRestockTasks)} tone={s.emergencyTasks ? 'red' : 'blue'} hint={`${s.emergencyTasks ?? 0} emergency`} onClick={() => nav('/restock')} />
              <StatCard label="Open purchase orders" value={fmtNumber(s.openPurchaseOrders)} onClick={() => nav('/purchase-orders')} />
              <StatCard label="Stock queue" value={fmtNumber(s.queueLength)} hint={`${s.failedEvents ?? 0} failed events`} tone={s.failedEvents ? 'amber' : 'slate'} onClick={() => nav('/engines')} />
            </>}
          </div>

          <div className="mt-5 grid gap-5 lg:grid-cols-2">
            <Card title="Open alerts" actions={<Link className="text-xs font-medium text-brand-600 hover:underline" to="/alerts">View all</Link>} pad={false}>
              {alerts.error ? <div className="p-4"><ErrorState message={alerts.error} onRetry={alerts.reload} /></div> : (
                <DataTable rows={alerts.data?.content ?? []} rowKey={(a) => a.id} onRowClick={(a) => nav(`/medicines/${a.medicineId}`)}
                  empty={<EmptyState title="No open alerts" hint="Stock levels and expiry dates are within limits." />}
                  columns={[
                    { header: 'Medicine', cell: (a) => <span className="font-medium">{a.medicineName}</span> },
                    { header: 'Alert', cell: (a) => <StatusBadge value={a.type} /> },
                    { header: 'Detail', hideBelow: 'md', cell: (a) => a.daysToExpiry !== undefined && a.daysToExpiry !== null ? `batch ${a.batchNumber} ${relativeDays(a.daysToExpiry)}` : `${fmtNumber(a.currentQuantity)} left (level ${fmtNumber(a.threshold)})` },
                  ]} />
              )}
            </Card>

            {manager ? (
              <Card title="Highest-priority restock requests" actions={<Link className="text-xs font-medium text-brand-600 hover:underline" to="/restock">Open queue</Link>} pad={false}>
                <DataTable rows={(queue.data ?? []).slice(0, 5)} rowKey={(t) => t.task.id}
                  empty={<EmptyState title="Restock queue is empty" />}
                  columns={[
                    { header: '#', cell: (t) => t.rank },
                    { header: 'Medicine', cell: (t) => <span className="font-medium">{t.task.medicineName}</span> },
                    { header: 'Score', cell: (t) => <span className="tabular-nums">{fmtNumber(t.task.priorityScore, 1)}</span> },
                    { header: '', cell: (t) => (t.task.emergency ? <Badge tone="red">EMERGENCY</Badge> : <StatusBadge value={t.task.status} />) },
                  ]} />
              </Card>
            ) : (
              <Card title="Your role">
                <p className="text-sm text-slate-600">As Pharmacy Staff you can search medicines, view stock, record consumption and review the alerts above. FEFO allocation, locking and audit are handled automatically for every entry.</p>
                <div className="mt-3 flex gap-2"><Button onClick={() => nav('/consumption/new')}>Record consumption</Button><Button variant="secondary" onClick={() => nav('/medicines')}>Search medicines</Button></div>
              </Card>
            )}
          </div>

          {manager && analytics.data && (
            <Card className="mt-5" title="Consumption - last 14 days (units per day)">
              <div className="h-64">
                <ResponsiveContainer width="100%" height="100%">
                  <LineChart data={analytics.data.consumptionByDay} margin={{ left: 0, right: 12, top: 8 }}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                    <XAxis dataKey="date" tick={{ fontSize: 11 }} tickFormatter={(d: string) => d.slice(5)} />
                    <YAxis tick={{ fontSize: 11 }} />
                    <Tooltip />
                    <Line type="monotone" dataKey="quantity" name="Units" stroke="#1f4a82" strokeWidth={2} dot={false} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
              <p className="mt-1 text-xs text-slate-400">Top department: {analytics.data.byDepartment[0] ? `${titleCase(analytics.data.byDepartment[0].name)} (${fmtNumber(analytics.data.byDepartment[0].quantity)} units)` : '-'}</p>
            </Card>
          )}
        </>
      )}
    </>
  )
}
