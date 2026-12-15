import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { BatchApi, SupplierApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { MedicineSelect } from '../components/MedicineSelect'
import { Button, Card, DataTable, EmptyState, ErrorState, Field, Input, Loading, Modal, PageHeader, Pagination, Select, StatusBadge } from '../components/ui'
import type { Batch, Medicine } from '../types'
import { fmtDate, fmtNumber, relativeDays, toIsoDate } from '../utils/format'

export default function BatchesPage() {
  const { hasRole } = useAuth()
  const canManage = hasRole('INVENTORY_MANAGER')
  const toast = useToast()
  const nav = useNavigate()
  const [medicine, setMedicine] = useState<Medicine | null>(null)
  const [status, setStatus] = useState('ACTIVE')
  const [expiring, setExpiring] = useState('')
  const [page, setPage] = useState(0)
  const list = useFetch(() => BatchApi.list({ medicineId: medicine?.id, status: expiring ? undefined : status, expiringWithinDays: expiring ? Number(expiring) : undefined, page, size: 15, sort: 'expiryDate,asc' }), [medicine, status, expiring, page])
  const suppliers = useFetch(() => (canManage ? SupplierApi.list({ size: 100, active: true }) : Promise.resolve(undefined)), [canManage])

  const [add, setAdd] = useState(false)
  const [edit, setEdit] = useState<Batch | null>(null)

  return (
    <>
      <PageHeader title="Stock batches" subtitle="Batch-level inventory - dispensing follows First-Expiry-First-Out" actions={canManage && <Button onClick={() => setAdd(true)}>Add batch</Button>} />
      <Card>
        <div className="mb-4 grid gap-3 md:grid-cols-3">
          <div><span className="label">Medicine</span><MedicineSelect value={medicine} onChange={(m) => { setMedicine(m); setPage(0) }} placeholder="All medicines (type to filter)" activeOnly={false} /></div>
          <Field label="Status"><Select value={status} disabled={!!expiring} onChange={(e) => { setStatus(e.target.value); setPage(0) }}><option value="">Any</option><option value="ACTIVE">Active</option><option value="EXPIRED">Expired (with stock)</option><option value="DEPLETED">Depleted</option></Select></Field>
          <Field label="Expiring within"><Select value={expiring} onChange={(e) => { setExpiring(e.target.value); setPage(0) }}><option value="">Not filtered</option><option value="7">7 days</option><option value="30">30 days</option><option value="60">60 days</option><option value="90">90 days</option></Select></Field>
        </div>
        {list.loading && !list.data ? <Loading /> : list.error ? <ErrorState message={list.error} onRetry={list.reload} /> : (
          <>
            <DataTable rows={list.data?.content ?? []} rowKey={(b) => b.id} empty={<EmptyState title="No batches match" />}
              onRowClick={(b) => nav(`/medicines/${b.medicineId}`)}
              columns={[
                { header: 'Medicine', cell: (b) => <span className="font-medium">{b.medicineName}</span> },
                { header: 'Batch', cell: (b) => b.batchNumber },
                { header: 'Supplier', hideBelow: 'lg', cell: (b) => b.supplierName ?? '-' },
                { header: 'Quantity', cell: (b) => <span className="tabular-nums">{fmtNumber(b.quantity)} <span className="text-xs text-slate-400">/ {fmtNumber(b.initialQuantity)}</span></span> },
                { header: 'Expiry', cell: (b) => <span>{fmtDate(b.expiryDate)} <span className={`text-xs ${b.daysToExpiry <= 30 ? 'font-semibold text-amber-700' : 'text-slate-400'}`}>({relativeDays(b.daysToExpiry)})</span></span> },
                { header: 'Status', cell: (b) => <StatusBadge value={b.status} /> },
                ...(canManage ? [{ header: '', cell: (b: Batch) => <span onClick={(e) => e.stopPropagation()}><Button small variant="secondary" onClick={() => setEdit(b)}>Edit</Button></span> }] : []),
              ]} />
            <Pagination page={list.data?.page ?? 0} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} />
          </>
        )}
      </Card>
      {add && <AddBatch onClose={() => setAdd(false)} suppliers={suppliers.data?.content ?? []} onDone={() => { setAdd(false); list.reload(); toast.success('Batch added through the stock engine') }} />}
      {edit && <EditBatch batch={edit} suppliers={suppliers.data?.content ?? []} onClose={() => setEdit(null)} onDone={() => { setEdit(null); list.reload(); toast.success('Batch updated') }} />}
    </>
  )
}

function AddBatch({ onClose, onDone, suppliers }: { onClose: () => void; onDone: () => void; suppliers: { id: string; name: string }[] }) {
  const toast = useToast()
  const [medicine, setMedicine] = useState<Medicine | null>(null)
  const [batchNumber, setBatchNumber] = useState('')
  const [supplierId, setSupplierId] = useState('')
  const [quantity, setQuantity] = useState(100)
  const [expiryDate, setExpiryDate] = useState('')
  const [busy, setBusy] = useState(false)
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!medicine) { toast.error('Select a medicine'); return }
    setBusy(true)
    try { await BatchApi.create({ medicineId: medicine.id, batchNumber, supplierId: supplierId || undefined, quantity, expiryDate }); onDone() } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }
  return (
    <Modal open title="Add stock batch" onClose={onClose} footer={<><Button variant="secondary" onClick={onClose}>Cancel</Button><Button type="submit" form="add-batch" loading={busy}>Add batch</Button></>}>
      <form id="add-batch" onSubmit={submit} className="space-y-3">
        <div><span className="label">Medicine *</span><MedicineSelect value={medicine} onChange={setMedicine} /></div>
        <Field label="Batch number *"><Input required maxLength={60} value={batchNumber} onChange={(e) => setBatchNumber(e.target.value)} /></Field>
        <Field label="Supplier"><Select value={supplierId} onChange={(e) => setSupplierId(e.target.value)}><option value="">-</option>{suppliers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</Select></Field>
        <div className="grid grid-cols-2 gap-3">
          <Field label="Quantity *"><Input type="number" min={1} required value={quantity} onChange={(e) => setQuantity(Number(e.target.value))} /></Field>
          <Field label="Expiry date *"><Input type="date" required min={toIsoDate(new Date(Date.now() + 86400000))} value={expiryDate} onChange={(e) => setExpiryDate(e.target.value)} /></Field>
        </div>
      </form>
    </Modal>
  )
}

function EditBatch({ batch, suppliers, onClose, onDone }: { batch: Batch; suppliers: { id: string; name: string }[]; onClose: () => void; onDone: () => void }) {
  const toast = useToast()
  const [batchNumber, setBatchNumber] = useState(batch.batchNumber)
  const [supplierId, setSupplierId] = useState(batch.supplierId ?? '')
  const [expiryDate, setExpiryDate] = useState(batch.expiryDate)
  const [quantity, setQuantity] = useState(batch.quantity)
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const qtyChanged = quantity !== batch.quantity
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (qtyChanged && !reason.trim()) { toast.error('Enter a reason for the quantity correction'); return }
    setBusy(true)
    try { await BatchApi.update(batch.id, { batchNumber, supplierId, expiryDate, quantity: qtyChanged ? quantity : undefined, reason: reason || undefined, version: batch.version }); onDone() } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }
  return (
    <Modal open title={`Edit batch ${batch.batchNumber}`} onClose={onClose} footer={<><Button variant="secondary" onClick={onClose}>Cancel</Button><Button type="submit" form="edit-batch" loading={busy}>Save</Button></>}>
      <form id="edit-batch" onSubmit={submit} className="space-y-3">
        <p className="text-sm text-slate-500">{batch.medicineName}</p>
        <Field label="Batch number"><Input value={batchNumber} onChange={(e) => setBatchNumber(e.target.value)} /></Field>
        <Field label="Supplier"><Select value={supplierId} onChange={(e) => setSupplierId(e.target.value)}><option value="">-</option>{suppliers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</Select></Field>
        <Field label="Expiry date"><Input type="date" value={expiryDate} onChange={(e) => setExpiryDate(e.target.value)} /></Field>
        <Field label="Quantity on hand" hint="Changing it creates an audited ADJUSTMENT event"><Input type="number" min={0} value={quantity} onChange={(e) => setQuantity(Number(e.target.value))} /></Field>
        {qtyChanged && <Field label="Reason for correction *"><Input value={reason} maxLength={200} onChange={(e) => setReason(e.target.value)} placeholder="e.g. physical count mismatch" /></Field>}
      </form>
    </Modal>
  )
}
