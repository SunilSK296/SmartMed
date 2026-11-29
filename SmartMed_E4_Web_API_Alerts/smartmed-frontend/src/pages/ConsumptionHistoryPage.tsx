import { useState } from 'react'
import { ConsumptionApi, MetaApi } from '../services/endpoints'
import { useFetch } from '../hooks/useFetch'
import { useAuth } from '../features/auth/AuthContext'
import { MedicineSelect } from '../components/MedicineSelect'
import { Card, DataTable, EmptyState, ErrorState, Field, Input, Loading, PageHeader, Pagination, Select } from '../components/ui'
import type { Medicine } from '../types'
import { fmtDateTime, fmtNumber } from '../utils/format'

export default function ConsumptionHistoryPage() {
  const { hasRole } = useAuth()
  const staff = hasRole('PHARMACY_STAFF')
  const meta = useFetch(() => MetaApi.get(), [])
  const [medicine, setMedicine] = useState<Medicine | null>(null)
  const [department, setDepartment] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)
  const list = useFetch(() => ConsumptionApi.history({
    medicineId: medicine?.id, department, page, size: 20,
    from: from ? new Date(`${from}T00:00:00`).toISOString() : undefined, to: to ? new Date(`${to}T23:59:59`).toISOString() : undefined, sort: 'consumedAt,desc',
  }), [medicine, department, from, to, page])
  const reset = () => setPage(0)

  return (
    <>
      <PageHeader title="Consumption history" subtitle={staff ? 'Your recorded entries' : 'All recorded entries, with department and user'} />
      <Card>
        <div className="mb-4 grid gap-3 md:grid-cols-4">
          <div><span className="label">Medicine</span><MedicineSelect value={medicine} onChange={(m) => { setMedicine(m); reset() }} placeholder="All medicines" activeOnly={false} /></div>
          <Field label="Department"><Select value={department} onChange={(e) => { setDepartment(e.target.value); reset() }}><option value="">All</option>{meta.data?.departments.map((d) => <option key={d}>{d}</option>)}</Select></Field>
          <Field label="From"><Input type="date" value={from} onChange={(e) => { setFrom(e.target.value); reset() }} /></Field>
          <Field label="To"><Input type="date" value={to} onChange={(e) => { setTo(e.target.value); reset() }} /></Field>
        </div>
        {list.loading && !list.data ? <Loading /> : list.error ? <ErrorState message={list.error} onRetry={list.reload} /> : (
          <>
            <DataTable rows={list.data?.content ?? []} rowKey={(c) => c.id} empty={<EmptyState title="No consumption found" hint="Adjust the filters or record a new entry." />}
              columns={[
                { header: 'When', cell: (c) => fmtDateTime(c.consumedAt) },
                { header: 'Medicine', cell: (c) => <span className="font-medium">{c.medicineName}</span> },
                { header: 'Quantity', cell: (c) => <span className="tabular-nums">{fmtNumber(c.quantity)}</span> },
                { header: 'Department', cell: (c) => c.department },
                { header: 'Recorded by', hideBelow: 'md', cell: (c) => c.username },
                { header: 'Batches', hideBelow: 'lg', cell: (c) => c.allocationCount },
              ]} />
            <Pagination page={list.data?.page ?? 0} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} />
          </>
        )}
      </Card>
    </>
  )
}
