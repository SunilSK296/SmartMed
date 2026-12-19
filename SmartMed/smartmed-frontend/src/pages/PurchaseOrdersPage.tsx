import { useEffect, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { PoApi, RestockApi, SupplierApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { MedicineSelect } from '../components/MedicineSelect'
import { Button, Card, ConfirmDialog, DataTable, EmptyState, ErrorState, Field, Input, Loading, Modal, PageHeader, Pagination, Select, StatusBadge } from '../components/ui'
import type { Medicine, PurchaseOrder, PurchaseOrderDetail } from '../types'
import { fmtDate, fmtMoney, fmtNumber } from '../utils/format'

interface Line { medicine: Medicine | null; medicineId: string; label: string; quantity: number; unitCost: number }

export default function PurchaseOrdersPage() {
  const { hasRole } = useAuth()
  const canEdit = hasRole('INVENTORY_MANAGER')
  const toast = useToast()
  const [sp, setSp] = useSearchParams()
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(0)
  const list = useFetch(() => PoApi.list({ status, page, size: 12 }), [status, page])
  const [create, setCreate] = useState<{ taskId?: string } | null>(null)
  const [detail, setDetail] = useState<PurchaseOrderDetail | null>(null)
  const [confirm, setConfirm] = useState<{ kind: 'send' | 'cancel'; po: PurchaseOrder } | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => { const t = sp.get('taskId'); if (t && canEdit) { setCreate({ taskId: t }); setSp({}) } }, [sp, setSp, canEdit])

  const open = async (po: PurchaseOrder) => { try { setDetail(await PoApi.get(po.id)) } catch (e) { toast.error(errorMessage(e)) } }
  const doConfirm = async () => {
    if (!confirm) return
    setBusy(true)
    try { const d = confirm.kind === 'send' ? await PoApi.send(confirm.po.id) : await PoApi.cancel(confirm.po.id); toast.success(`Order ${d.order.poNumber} is now ${d.order.status}`); setConfirm(null); setDetail(null); list.reload() } catch (e) { toast.error(errorMessage(e)) } finally { setBusy(false) }
  }

  return (
    <>
      <PageHeader title="Purchase orders" subtitle="Orders placed with suppliers for approved restock requests" actions={canEdit && <Button onClick={() => setCreate({})}>New purchase order</Button>} />
      <Card title="Orders" actions={<Select className="!w-48" value={status} onChange={(e) => { setStatus(e.target.value); setPage(0) }} aria-label="Status"><option value="">Any status</option>{['CREATED', 'SENT', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED'].map((s) => <option key={s}>{s}</option>)}</Select>} pad={false}>
        {list.loading && !list.data ? <Loading /> : list.error ? <div className="p-4"><ErrorState message={list.error} onRetry={list.reload} /></div> : (
          <>
            <DataTable rows={list.data?.content ?? []} rowKey={(p) => p.id} onRowClick={(p) => void open(p)} empty={<EmptyState title="No purchase orders" hint="Approve a restock request, then create an order." />}
              columns={[
                { header: 'PO number', cell: (p) => <span className="font-medium">{p.poNumber}</span> },
                { header: 'Supplier', cell: (p) => p.supplierName },
                { header: 'Items', hideBelow: 'md', cell: (p) => p.itemCount },
                { header: 'Received / ordered', cell: (p) => <span className="tabular-nums">{fmtNumber(p.receivedQuantity)} / {fmtNumber(p.totalQuantity)}</span> },
                { header: 'Expected', hideBelow: 'lg', cell: (p) => fmtDate(p.expectedDate) },
                { header: 'Status', cell: (p) => <StatusBadge value={p.status} /> },
              ]} />
            <div className="px-4 pb-3"><Pagination page={list.data?.page ?? 0} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} /></div>
          </>
        )}
      </Card>

      {create && <CreateOrder taskId={create.taskId} onClose={() => setCreate(null)} onDone={(d) => { setCreate(null); list.reload(); setDetail(d); toast.success(`Purchase order ${d.order.poNumber} created`) }} />}

      <Modal open={!!detail} title={`Purchase order ${detail?.order.poNumber ?? ''}`} onClose={() => setDetail(null)} wide
        footer={detail && canEdit && <>
          {detail.order.status === 'CREATED' && <Button onClick={() => setConfirm({ kind: 'send', po: detail.order })}>Send to supplier</Button>}
          {['CREATED', 'SENT'].includes(detail.order.status) && detail.order.receivedQuantity === 0 && <Button variant="danger" onClick={() => setConfirm({ kind: 'cancel', po: detail.order })}>Cancel order</Button>}</>}>
        {detail && (
          <>
            <dl className="mb-4 grid grid-cols-2 gap-2 text-sm sm:grid-cols-4">
              <div><dt className="label">Supplier</dt><dd>{detail.order.supplierName}</dd></div><div><dt className="label">Status</dt><dd><StatusBadge value={detail.order.status} /></dd></div>
              <div><dt className="label">Expected</dt><dd>{fmtDate(detail.order.expectedDate)}</dd></div><div><dt className="label">Created by</dt><dd>{detail.order.createdBy}</dd></div>
            </dl>
            <DataTable rows={detail.items} rowKey={(i) => i.id} columns={[
              { header: 'Medicine', cell: (i) => i.medicineName }, { header: 'Ordered', cell: (i) => fmtNumber(i.quantityOrdered) },
              { header: 'Received', cell: (i) => fmtNumber(i.quantityReceived) }, { header: 'Unit cost', cell: (i) => fmtMoney(i.unitCost) },
              { header: 'Line total', cell: (i) => fmtMoney(i.unitCost * i.quantityOrdered) }]} />
            {detail.order.notes && <p className="mt-3 text-sm text-slate-500">Notes: {detail.order.notes}</p>}
          </>
        )}
      </Modal>
      <ConfirmDialog open={!!confirm} danger={confirm?.kind === 'cancel'} loading={busy} title={confirm?.kind === 'send' ? 'Send purchase order' : 'Cancel purchase order'} confirmLabel={confirm?.kind === 'send' ? 'Send' : 'Cancel order'}
        onCancel={() => setConfirm(null)} onConfirm={() => void doConfirm()}
        message={confirm?.kind === 'send' ? <>Mark <b>{confirm.po.poNumber}</b> as sent to {confirm.po.supplierName}?</> : <>Cancel <b>{confirm?.po.poNumber}</b>? Linked restock requests return to APPROVED.</>} />
    </>
  )
}

function CreateOrder({ taskId, onClose, onDone }: { taskId?: string; onClose: () => void; onDone: (d: PurchaseOrderDetail) => void }) {
  const toast = useToast()
  const suppliers = useFetch(() => SupplierApi.list({ size: 100, active: true, sort: 'name,asc' }), [])
  const approved = useFetch(() => RestockApi.list({ status: 'APPROVED', size: 50 }), [])
  const [supplierId, setSupplierId] = useState('')
  const [expected, setExpected] = useState('')
  const [notes, setNotes] = useState('')
  const [lines, setLines] = useState<Line[]>([])
  const [linked, setLinked] = useState<string | undefined>(taskId)
  const [adding, setAdding] = useState<Medicine | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!taskId || !approved.data) return
    const t = approved.data.content.find((x) => x.id === taskId)
    if (t && lines.length === 0) setLines([{ medicine: null, medicineId: t.medicineId, label: t.medicineName, quantity: Math.max(1, t.suggestedQuantity), unitCost: 0 }])
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [taskId, approved.data])

  const addApproved = () => {
    const rows = (approved.data?.content ?? []).filter((t) => !lines.some((l) => l.medicineId === t.medicineId))
    if (rows.length === 0) { toast.info('No more approved requests to add'); return }
    setLines((s) => [...s, ...rows.map((t) => ({ medicine: null, medicineId: t.medicineId, label: t.medicineName, quantity: Math.max(1, t.suggestedQuantity), unitCost: 0 }))])
    if (!linked) setLinked(rows[0].id)
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!supplierId) { toast.error('Select a supplier'); return }
    if (lines.length === 0) { toast.error('Add at least one medicine'); return }
    setBusy(true)
    try { onDone(await PoApi.create({ supplierId, expectedDate: expected || undefined, notes: notes || undefined, taskId: linked, items: lines.map((l) => ({ medicineId: l.medicineId, quantity: l.quantity, unitCost: l.unitCost })) })) } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }

  return (
    <Modal open title="New purchase order" onClose={onClose} wide footer={<><Button variant="secondary" onClick={onClose}>Cancel</Button><Button type="submit" form="po-form" loading={busy}>Create order</Button></>}>
      <form id="po-form" onSubmit={submit} className="space-y-4">
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Supplier *"><Select required value={supplierId} onChange={(e) => setSupplierId(e.target.value)}><option value="">Select...</option>{suppliers.data?.content.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</Select></Field>
          <Field label="Expected delivery"><Input type="date" value={expected} onChange={(e) => setExpected(e.target.value)} /></Field>
          <Field label="Notes"><Input maxLength={300} value={notes} onChange={(e) => setNotes(e.target.value)} /></Field>
        </div>
        <div>
          <div className="mb-1 flex items-center justify-between"><span className="label !mb-0">Items</span><Button type="button" small variant="secondary" onClick={addApproved}>Add approved restock requests</Button></div>
          <div className="mb-2"><MedicineSelect value={adding} onChange={(m) => { if (m && !lines.some((l) => l.medicineId === m.id)) setLines((s) => [...s, { medicine: m, medicineId: m.id, label: m.name, quantity: Math.max(1, m.reorderLevel * 3 - m.totalQuantity), unitCost: m.unitCost }]); setAdding(null) }} placeholder="Add another medicine..." /></div>
          {lines.length === 0 ? <p className="rounded-lg border border-dashed border-slate-300 p-4 text-center text-sm text-slate-400">No items yet</p> : (
            <table className="w-full text-sm"><thead><tr><th className="th">Medicine</th><th className="th w-28">Quantity</th><th className="th w-28">Unit cost</th><th /></tr></thead><tbody>
              {lines.map((l, i) => (
                <tr key={l.medicineId}><td className="td font-medium">{l.label}</td>
                  <td className="td"><Input type="number" min={1} required value={l.quantity} onChange={(e) => setLines((s) => s.map((x, j) => (j === i ? { ...x, quantity: Number(e.target.value) } : x)))} /></td>
                  <td className="td"><Input type="number" min={0} step="0.01" value={l.unitCost} onChange={(e) => setLines((s) => s.map((x, j) => (j === i ? { ...x, unitCost: Number(e.target.value) } : x)))} /></td>
                  <td className="td"><button type="button" className="text-slate-400 hover:text-red-600" onClick={() => setLines((s) => s.filter((_, j) => j !== i))} aria-label={`Remove ${l.label}`}>✕</button></td></tr>
              ))}
            </tbody></table>
          )}
        </div>
      </form>
    </Modal>
  )
}
