import { useEffect, useState, type FormEvent } from 'react'
import { ConsumptionApi, MedicineApi, MetaApi } from '../services/endpoints'
import { errorCode, errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useToast } from '../components/Toast'
import { MedicineSelect } from '../components/MedicineSelect'
import { Badge, Button, Card, DataTable, EmptyState, Field, Input, PageHeader, Select, StatusBadge } from '../components/ui'
import type { ConsumptionResponse, Medicine } from '../types'
import { fmtDateTime, fmtNumber, newKey } from '../utils/format'

export default function ConsumptionEntryPage() {
  const toast = useToast()
  const meta = useFetch(() => MetaApi.get(), [])
  const recent = useFetch(() => ConsumptionApi.history({ size: 6 }), [])
  const [medicine, setMedicine] = useState<Medicine | null>(null)
  const [quantity, setQuantity] = useState(1)
  const [department, setDepartment] = useState('')
  const [when, setWhen] = useState('')
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState<ConsumptionResponse>()
  const [error, setError] = useState<string>()
  // one idempotency key per logical entry: a double click or network retry can never deduct twice
  const [key, setKey] = useState(() => newKey('ui'))

  useEffect(() => { if (!department && meta.data?.departments.length) setDepartment(meta.data.departments[0]) }, [meta.data, department])

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!medicine) { setError('Select a medicine first'); return }
    setBusy(true); setError(undefined); setResult(undefined)
    try {
      const r = await ConsumptionApi.record({ medicineId: medicine.id, quantity, department, consumedAt: when ? new Date(when).toISOString() : undefined }, key)
      setResult(r)
      if (r.status === 'COMPLETED') {
        toast.success(`${fmtNumber(r.quantity)} units of ${medicine.name} recorded`)
        setKey(newKey('ui')); setQuantity(1)
        setMedicine(await MedicineApi.get(medicine.id))
        recent.reload()
      } else toast.info('Entry accepted and still being processed')
    } catch (err) {
      setError(errorMessage(err))
      if (errorCode(err) === 'INSUFFICIENT_STOCK') setMedicine(await MedicineApi.get(medicine.id))
    } finally { setBusy(false) }
  }

  return (
    <>
      <PageHeader title="Record consumption" subtitle="Dispense medicine to a department - allocated First-Expiry-First-Out across batches" />
      <div className="grid gap-5 lg:grid-cols-5">
        <Card className="lg:col-span-3" title="New entry">
          <form onSubmit={submit} className="space-y-4">
            <div><span className="label">Medicine *</span><MedicineSelect value={medicine} onChange={(m) => { setMedicine(m); setResult(undefined); setError(undefined) }} /></div>
            {medicine && (
              <div className="flex items-center justify-between rounded-lg bg-navy-50 px-3 py-2 text-sm">
                <span>Available: <b className="tabular-nums">{fmtNumber(medicine.totalQuantity)}</b> {medicine.unit}</span><StatusBadge value={medicine.stockStatus} />
              </div>
            )}
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Quantity *"><Input type="number" min={1} step={1} required value={quantity} onChange={(e) => setQuantity(Number(e.target.value))} /></Field>
              <Field label="Department *"><Select required value={department} onChange={(e) => setDepartment(e.target.value)}>{meta.data?.departments.map((d) => <option key={d}>{d}</option>)}</Select></Field>
            </div>
            <Field label="Date & time" hint="Leave empty for the current time"><Input type="datetime-local" max={new Date().toISOString().slice(0, 16)} value={when} onChange={(e) => setWhen(e.target.value)} /></Field>
            {error && <div role="alert" className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{error}</div>}
            <Button type="submit" loading={busy} disabled={!medicine || quantity < 1}>Record consumption</Button>
          </form>
        </Card>

        <div className="space-y-5 lg:col-span-2">
          {result && (
            <Card title="Result">
              <div className="mb-2 flex items-center gap-2"><StatusBadge value={result.status} />{result.duplicate && <Badge tone="amber">DUPLICATE - not applied again</Badge>}</div>
              <dl className="grid grid-cols-2 gap-y-1 text-sm">
                <dt className="text-slate-500">Quantity</dt><dd className="text-right tabular-nums">{fmtNumber(result.quantity)}</dd>
                <dt className="text-slate-500">Stock now</dt><dd className="text-right tabular-nums">{result.resultingTotal !== undefined ? fmtNumber(result.resultingTotal) : '-'}</dd>
                <dt className="text-slate-500">Latency</dt><dd className="text-right tabular-nums">{result.latencyMs} ms</dd>
                <dt className="text-slate-500">Worker thread</dt><dd className="truncate text-right text-xs">{result.worker ?? '-'}</dd>
              </dl>
              {result.allocations.length > 0 && <div className="mt-3"><div className="label">FEFO allocation</div><ul className="text-sm">{result.allocations.map((a) => <li key={a} className="rounded bg-slate-50 px-2 py-1">{a}</li>)}</ul></div>}
            </Card>
          )}
          <Card title="Your latest entries" pad={false}>
            <DataTable rows={recent.data?.content ?? []} rowKey={(c) => c.id} empty={<EmptyState title="No entries yet" />}
              columns={[{ header: 'Medicine', cell: (c) => c.medicineName }, { header: 'Qty', cell: (c) => fmtNumber(c.quantity) }, { header: 'When', hideBelow: 'md', cell: (c) => fmtDateTime(c.consumedAt) }]} />
          </Card>
        </div>
      </div>
    </>
  )
}
