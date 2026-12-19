import { Link, useParams } from 'react-router-dom'
import { BatchApi, ConsumptionApi, DashboardApi, MedicineApi, RestockApi } from '../services/endpoints'
import { useFetch } from '../hooks/useFetch'
import { Badge, Card, CriticalityBadge, DataTable, DemoTag, EmptyState, ErrorState, Loading, PageHeader, StatusBadge } from '../components/ui'
import { fmtDate, fmtDateTime, fmtMoney, fmtNumber, relativeDays } from '../utils/format'

export default function MedicineDetailPage() {
  const { id = '' } = useParams()
  const med = useFetch(() => MedicineApi.get(id), [id])
  const batches = useFetch(() => BatchApi.list({ medicineId: id, size: 50, sort: 'expiryDate,asc' }), [id])
  const history = useFetch(() => ConsumptionApi.history({ medicineId: id, size: 8 }), [id])
  const alerts = useFetch(() => DashboardApi.alerts({ size: 50 }), [id])
  const tasks = useFetch(() => RestockApi.list({ size: 5 }).catch(() => undefined), [id])

  if (med.loading && !med.data) return <Loading />
  if (med.error || !med.data) return <ErrorState message={med.error ?? 'Not found'} onRetry={med.reload} />
  const m = med.data
  const myAlerts = (alerts.data?.content ?? []).filter((a) => a.medicineId === id)
  const myTasks = (tasks.data?.content ?? []).filter((t) => t.medicineId === id)
  const pctFull = Math.min(100, (m.totalQuantity / Math.max(1, m.reorderLevel * 2)) * 100)

  return (
    <>
      <PageHeader title={m.name} subtitle={`${m.code} - ${[m.genericName, m.strength, m.form].filter(Boolean).join(' - ')}`}
        actions={<Link to="/medicines" className="text-sm font-medium text-brand-600 hover:underline">← All medicines</Link>} />
      <div className="grid gap-5 lg:grid-cols-3">
        <Card title="Stock position" className="lg:col-span-1">
          <div className="flex items-end justify-between"><div className="text-3xl font-bold text-navy-900">{fmtNumber(m.totalQuantity)} <span className="text-base font-normal text-slate-500">{m.unit}</span></div><StatusBadge value={m.stockStatus} /></div>
          <div className="mt-3 h-2 overflow-hidden rounded-full bg-slate-200"><div className={`h-full ${m.stockStatus === 'OK' ? 'bg-emerald-500' : m.stockStatus === 'LOW' ? 'bg-amber-500' : 'bg-red-500'}`} style={{ width: `${pctFull}%` }} /></div>
          <dl className="mt-4 grid grid-cols-2 gap-y-2 text-sm">
            <dt className="text-slate-500">Reorder level</dt><dd className="text-right tabular-nums">{fmtNumber(m.reorderLevel)}</dd>
            <dt className="text-slate-500">Critical level</dt><dd className="text-right tabular-nums">{fmtNumber(m.criticalLevel)}</dd>
            <dt className="text-slate-500">Avg daily use</dt><dd className="text-right tabular-nums">{fmtNumber(m.avgDailyConsumption, 1)}</dd>
            <dt className="text-slate-500">Days of cover</dt><dd className="text-right tabular-nums">{m.avgDailyConsumption > 0 ? fmtNumber(m.totalQuantity / m.avgDailyConsumption, 1) : '-'}</dd>
            <dt className="text-slate-500">Criticality</dt><dd className="text-right"><CriticalityBadge value={m.criticality} /></dd>
            <dt className="text-slate-500">Category</dt><dd className="text-right">{m.typeName ?? '-'}</dd>
            <dt className="text-slate-500">Unit cost</dt><dd className="text-right">{fmtMoney(m.unitCost)}</dd>
          </dl>
          {m.demo && <p className="mt-3 text-xs text-slate-400">Generated demonstration data <DemoTag /></p>}
        </Card>

        <Card title="Open alerts & restock" className="lg:col-span-2">
          {myAlerts.length === 0 && myTasks.length === 0 ? <EmptyState title="No open alerts or restock requests for this medicine" /> : (
            <ul className="space-y-2 text-sm">
              {myAlerts.map((a) => <li key={a.id} className="flex items-start gap-2"><StatusBadge value={a.type} /><span className="text-slate-700">{a.message}</span></li>)}
              {myTasks.map((t) => <li key={t.id} className="flex items-start gap-2"><Badge tone="blue">RESTOCK</Badge><span className="text-slate-700">{t.status} - priority {fmtNumber(t.priorityScore, 1)} - suggested {fmtNumber(t.suggestedQuantity)} {m.unit}{t.emergency ? ' - EMERGENCY' : ''}</span></li>)}
            </ul>
          )}
        </Card>

        <Card title="Batches (FEFO: earliest expiry is dispensed first)" className="lg:col-span-3" pad={false}>
          <DataTable rows={batches.data?.content ?? []} rowKey={(b) => b.id}
            empty={<EmptyState title="No batches recorded" />}
            columns={[
              { header: 'Batch', cell: (b) => <span className="font-medium">{b.batchNumber}</span> },
              { header: 'Supplier', hideBelow: 'md', cell: (b) => b.supplierName ?? '-' },
              { header: 'Quantity', cell: (b) => <span className="tabular-nums">{fmtNumber(b.quantity)} / {fmtNumber(b.initialQuantity)}</span> },
              { header: 'Expiry', cell: (b) => <span>{fmtDate(b.expiryDate)} <span className="text-xs text-slate-400">({relativeDays(b.daysToExpiry)})</span></span> },
              { header: 'Status', cell: (b) => <StatusBadge value={b.status} /> },
            ]} />
        </Card>

        <Card title="Recent consumption" className="lg:col-span-3" pad={false}>
          <DataTable rows={history.data?.content ?? []} rowKey={(c) => c.id}
            empty={<EmptyState title="No consumption recorded yet" />}
            columns={[
              { header: 'When', cell: (c) => fmtDateTime(c.consumedAt) },
              { header: 'Quantity', cell: (c) => <span className="tabular-nums">{fmtNumber(c.quantity)}</span> },
              { header: 'Department', cell: (c) => c.department },
              { header: 'Recorded by', hideBelow: 'md', cell: (c) => c.username },
            ]} />
        </Card>
      </div>
    </>
  )
}
