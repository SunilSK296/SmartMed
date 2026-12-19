import { Fragment, useState } from 'react'
import { Link } from 'react-router-dom'
import { RestockApi } from '../services/endpoints'
import { useFetch } from '../hooks/useFetch'
import { useRealtime } from '../hooks/useRealtime'
import { PriorityBreakdown } from '../features/restock/PriorityBreakdown'
import { Badge, Card, DataTable, EmptyState, ErrorState, Loading, Meter, PageHeader, Pagination, Select, StatusBadge } from '../components/ui'
import type { TaskStatus } from '../types'
import { fmtDateTime, fmtNumber } from '../utils/format'

export default function RestockQueuePage() {
  const queue = useFetch(() => RestockApi.priority(), [])
  const [status, setStatus] = useState<TaskStatus | ''>('')
  const [page, setPage] = useState(0)
  const all = useFetch(() => RestockApi.list({ status, page, size: 10, sort: 'priorityScore,desc' }), [status, page])
  const [open, setOpen] = useState<string>()
  useRealtime(['stock-update'], () => { queue.reload(); all.reload() })

  return (
    <>
      <PageHeader title="Restock queue" subtitle="Open requests in the exact order served by the Indexed Max-Heap (highest priority first)"
        actions={<Link to="/restock/heap" className="text-sm font-medium text-brand-600 hover:underline">See the heap →</Link>} />
      <Card title="Priority queue" pad={false}>
        {queue.loading && !queue.data ? <Loading /> : queue.error ? <div className="p-4"><ErrorState message={queue.error} onRetry={queue.reload} /></div> : (
          <DataTable rows={queue.data ?? []} rowKey={(t) => t.task.id} empty={<EmptyState title="The restock queue is empty" hint="Requests appear automatically when stock falls to the reorder level or stock is about to expire." />}
            onRowClick={(t) => setOpen(open === t.task.id ? undefined : t.task.id)}
            columns={[
              { header: '#', cell: (t) => <span className="font-semibold">{t.rank}</span> },
              { header: 'Medicine', cell: (t) => <div><span className="font-medium">{t.task.medicineName}</span>{t.task.emergency && <span className="ml-2"><Badge tone="red">EMERGENCY</Badge></span>}</div> },
              { header: 'Priority', cell: (t) => <span className="font-semibold tabular-nums text-navy-800">{fmtNumber(t.task.priorityScore, 1)}</span> },
              { header: 'Stock urgency', hideBelow: 'lg', cell: (t) => <Meter value={t.task.stockUrgency} tone="bg-red-500" /> },
              { header: 'Consumption', hideBelow: 'lg', cell: (t) => <Meter value={t.task.consumptionUrgency} tone="bg-amber-500" /> },
              { header: 'Expiry risk', hideBelow: 'lg', cell: (t) => <Meter value={t.task.expiryRisk} tone="bg-blue-500" /> },
              { header: 'Stock', hideBelow: 'md', cell: (t) => <span className="tabular-nums">{fmtNumber(t.task.currentStock)} / {fmtNumber(t.task.reorderLevel)}</span> },
              { header: 'Suggested', hideBelow: 'md', cell: (t) => fmtNumber(t.task.suggestedQuantity) },
              { header: 'Details', cell: (t) => <span className="text-xs text-brand-600">{open === t.task.id ? 'Hide' : 'Show'}</span> },
            ]} />
        )}
        {(queue.data ?? []).filter((t) => t.task.id === open).map((t) => (
          <Fragment key={t.task.id}><div className="border-t border-slate-100 bg-slate-50/60 px-5 py-4"><PriorityBreakdown task={t.task} /></div></Fragment>
        ))}
      </Card>

      <Card className="mt-5" title="All restock requests" actions={<Select className="!w-44" value={status} onChange={(e) => { setStatus(e.target.value as TaskStatus | ''); setPage(0) }} aria-label="Status"><option value="">Any status</option>{['OPEN', 'APPROVED', 'ORDERED', 'FULFILLED', 'REJECTED', 'CANCELLED'].map((s) => <option key={s}>{s}</option>)}</Select>} pad={false}>
        <DataTable rows={all.data?.content ?? []} rowKey={(t) => t.id} empty={<EmptyState title="No requests" />}
          columns={[
            { header: 'Medicine', cell: (t) => <span className="font-medium">{t.medicineName}</span> },
            { header: 'Status', cell: (t) => <StatusBadge value={t.status} /> },
            { header: 'Score', cell: (t) => <span className="tabular-nums">{fmtNumber(t.priorityScore, 1)}</span> },
            { header: 'Created', hideBelow: 'md', cell: (t) => fmtDateTime(t.createdAt) },
            { header: 'Decision', hideBelow: 'lg', cell: (t) => (t.decidedBy ? `${t.decidedBy}${t.decisionNote ? ' - ' + t.decisionNote : ''}` : '-') },
          ]} />
        <div className="px-4 pb-3"><Pagination page={all.data?.page ?? 0} totalPages={all.data?.totalPages ?? 0} total={all.data?.totalElements ?? 0} onPage={setPage} /></div>
      </Card>
    </>
  )
}
