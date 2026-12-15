import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { DashboardApi } from '../services/endpoints'
import { useFetch } from '../hooks/useFetch'
import { useRealtime } from '../hooks/useRealtime'
import { Card, DataTable, EmptyState, ErrorState, Loading, PageHeader, Pagination, StatusBadge, cx } from '../components/ui'
import { fmtDate, fmtDateTime, fmtNumber, relativeDays } from '../utils/format'

const TABS = [
  { key: '', label: 'All open' }, { key: 'CRITICAL_STOCK', label: 'Critical stock' }, { key: 'LOW_STOCK', label: 'Low stock' },
  { key: 'EXPIRY_SOON', label: 'Expiring ≤ 30 days' }, { key: 'EXPIRED', label: 'Expired' },
]

export default function AlertsPage() {
  const nav = useNavigate()
  const [type, setType] = useState('')
  const [page, setPage] = useState(0)
  const list = useFetch(() => DashboardApi.alerts({ type, status: 'OPEN', page, size: 20, sort: 'createdAt,desc' }), [type, page])
  useRealtime(['stock-update'], () => list.reload())

  return (
    <>
      <PageHeader title="Stock & expiry alerts" subtitle="Generated automatically after every stock change and by the hourly expiry sweep" />
      <div className="mb-3 flex flex-wrap gap-2" role="tablist">
        {TABS.map((t) => (
          <button key={t.key} role="tab" aria-selected={type === t.key} onClick={() => { setType(t.key); setPage(0) }}
            className={cx('rounded-full border px-3 py-1 text-sm', type === t.key ? 'border-navy-700 bg-navy-700 text-white' : 'border-slate-300 bg-white text-slate-600 hover:bg-slate-50')}>{t.label}</button>
        ))}
      </div>
      <Card pad={false}>
        {list.loading && !list.data ? <Loading /> : list.error ? <div className="p-4"><ErrorState message={list.error} onRetry={list.reload} /></div> : (
          <>
            <DataTable rows={list.data?.content ?? []} rowKey={(a) => a.id} onRowClick={(a) => nav(`/medicines/${a.medicineId}`)}
              empty={<EmptyState title="No open alerts" hint="Everything is within limits for this filter." />}
              columns={[
                { header: 'Medicine', cell: (a) => <span className="font-medium">{a.medicineName}</span> },
                { header: 'Type', cell: (a) => <StatusBadge value={a.type} /> },
                { header: 'Detail', cell: (a) => a.message },
                { header: 'Quantity', hideBelow: 'md', cell: (a) => <span className="tabular-nums">{fmtNumber(a.currentQuantity)}</span> },
                { header: 'Expiry', hideBelow: 'lg', cell: (a) => (a.expiryDate ? `${fmtDate(a.expiryDate)} (${relativeDays(a.daysToExpiry ?? 0)})` : '-') },
                { header: 'Raised', hideBelow: 'lg', cell: (a) => fmtDateTime(a.createdAt) },
              ]} />
            <div className="px-4 pb-3"><Pagination page={list.data?.page ?? 0} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} /></div>
          </>
        )}
      </Card>
    </>
  )
}
