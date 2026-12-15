import { useEffect, useState, type FormEvent } from 'react'
import { PoApi, ReceiptApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useToast } from '../components/Toast'
import { Button, Card, DataTable, EmptyState, Field, Input, Loading, PageHeader, Select, StatusBadge } from '../components/ui'
import type { PurchaseOrder, PurchaseOrderDetail } from '../types'
import { fmtDate, fmtDateTime, fmtNumber, newKey, toIsoDate } from '../utils/format'

interface Row { medicineId: string; name: string; remaining: number; include: boolean; batchNumber: string; quantity: number; expiryDate: string }

export default function StockReceiptPage() {
  const toast = useToast()
  const orders = useFetch(async () => {
    const [a, b, c] = await Promise.all(['CREATED', 'SENT', 'PARTIALLY_RECEIVED'].map((s) => PoApi.list({ status: s, size: 50 })))
    return [...a.content, ...b.content, ...c.content] as PurchaseOrder[]
  }, [])
  const receipts = useFetch(() => ReceiptApi.list({ size: 10, sort: 'receivedAt,desc' }), [])
  const [poId, setPoId] = useState('')
  const [detail, setDetail] = useState<PurchaseOrderDetail>()
  const [rows, setRows] = useState<Row[]>([])
  const [busy, setBusy] = useState(false)
  const [key, setKey] = useState(() => newKey('rcpt'))

  useEffect(() => {
    if (!poId) { setDetail(undefined); setRows([]); return }
    PoApi.get(poId).then((d) => {
      setDetail(d)
      setRows(d.items.filter((i) => i.quantityOrdered > i.quantityReceived).map((i) => ({ medicineId: i.medicineId, name: i.medicineName, remaining: i.quantityOrdered - i.quantityReceived, include: true, batchNumber: '', quantity: i.quantityOrdered - i.quantityReceived, expiryDate: '' })))
    }).catch((e) => toast.error(errorMessage(e)))
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [poId])

  const upd = (i: number, patch: Partial<Row>) => setRows((s) => s.map((r, j) => (j === i ? { ...r, ...patch } : r)))
  const chosen = rows.filter((r) => r.include)

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (chosen.length === 0) { toast.error('Select at least one line'); return }
    setBusy(true)
    try {
      await ReceiptApi.receive({ purchaseOrderId: poId, idempotencyKey: key, lines: chosen.map((r) => ({ medicineId: r.medicineId, batchNumber: r.batchNumber.trim(), quantity: r.quantity, expiryDate: r.expiryDate })) })
      toast.success('Stock received and added to inventory')
      setKey(newKey('rcpt')); setPoId(''); orders.reload(); receipts.reload()
    } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }

  return (
    <>
      <PageHeader title="Stock receipt" subtitle="Record a supplier delivery against a purchase order - each line becomes a batch through the stock engine" />
      <Card title="Receive delivery">
        {orders.loading && !orders.data ? <Loading /> : (
          <form onSubmit={submit} className="space-y-4">
            <Field label="Purchase order *"><Select value={poId} onChange={(e) => setPoId(e.target.value)}><option value="">Select an open order...</option>{orders.data?.map((p) => <option key={p.id} value={p.id}>{p.poNumber} - {p.supplierName} ({p.status})</option>)}</Select></Field>
            {poId && detail && (
              rows.length === 0 ? <EmptyState title="This order is fully received" /> : (
                <div className="overflow-x-auto">
                  <table className="w-full text-sm"><thead><tr><th className="th" /><th className="th">Medicine</th><th className="th">Still expected</th><th className="th">Batch number *</th><th className="th w-28">Quantity *</th><th className="th">Expiry *</th></tr></thead><tbody>
                    {rows.map((r, i) => (
                      <tr key={r.medicineId} className={r.include ? '' : 'opacity-50'}>
                        <td className="td"><input type="checkbox" checked={r.include} onChange={(e) => upd(i, { include: e.target.checked })} aria-label={`Include ${r.name}`} /></td>
                        <td className="td font-medium">{r.name}</td><td className="td tabular-nums">{fmtNumber(r.remaining)}</td>
                        <td className="td"><Input required={r.include} disabled={!r.include} maxLength={60} value={r.batchNumber} onChange={(e) => upd(i, { batchNumber: e.target.value })} /></td>
                        <td className="td"><Input type="number" min={1} max={r.remaining} required={r.include} disabled={!r.include} value={r.quantity} onChange={(e) => upd(i, { quantity: Number(e.target.value) })} /></td>
                        <td className="td"><Input type="date" required={r.include} disabled={!r.include} min={toIsoDate(new Date(Date.now() + 86400000))} value={r.expiryDate} onChange={(e) => upd(i, { expiryDate: e.target.value })} /></td>
                      </tr>))}
                  </tbody></table>
                </div>
              )
            )}
            <Button type="submit" loading={busy} disabled={!poId || chosen.length === 0}>Record receipt</Button>
          </form>
        )}
      </Card>
      <Card className="mt-5" title="Recent receipts" pad={false}>
        <DataTable rows={receipts.data?.content ?? []} rowKey={(r) => r.id} empty={<EmptyState title="No receipts yet" />}
          columns={[
            { header: 'Receipt', cell: (r) => <span className="font-medium">{r.receiptNumber}</span> },
            { header: 'Order', cell: (r) => r.poNumber },
            { header: 'Medicine', cell: (r) => r.medicineName },
            { header: 'Batch', hideBelow: 'md', cell: (r) => r.batchNumber },
            { header: 'Qty', cell: (r) => fmtNumber(r.quantity) },
            { header: 'Expiry', hideBelow: 'lg', cell: (r) => fmtDate(r.expiryDate) },
            { header: 'Received', hideBelow: 'md', cell: (r) => `${fmtDateTime(r.receivedAt)} by ${r.receivedBy}` },
          ]} />
      </Card>
      {detail && <p className="mt-3 text-xs text-slate-400">Order status: <StatusBadge value={detail.order.status} /></p>}
    </>
  )
}
