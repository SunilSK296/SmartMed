import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { RestockApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useToast } from '../components/Toast'
import { MedicineSelect } from '../components/MedicineSelect'
import { Badge, Button, Card, ConfirmDialog, DataTable, EmptyState, Field, Input, PageHeader, StatusBadge, Textarea } from '../components/ui'
import type { Medicine, ReorderTask } from '../types'
import { fmtDateTime, fmtNumber } from '../utils/format'

export default function EmergencyRestockPage() {
  const toast = useToast()
  const [medicine, setMedicine] = useState<Medicine | null>(null)
  const [reason, setReason] = useState('')
  const [override, setOverride] = useState('')
  const [confirm, setConfirm] = useState(false)
  const [busy, setBusy] = useState(false)
  const [created, setCreated] = useState<ReorderTask>()
  const mine = useFetch(() => RestockApi.list({ status: 'OPEN', size: 50, sort: 'priorityScore,desc' }), [])
  const emergencies = (mine.data?.content ?? []).filter((t) => t.emergency)
  const valid = !!medicine && reason.trim().length >= 10

  const submit = async () => {
    if (!medicine) return
    setBusy(true)
    try {
      const t = await RestockApi.emergency({ medicineId: medicine.id, reason: reason.trim(), overrideScore: override ? Number(override) : undefined })
      setCreated(t); setConfirm(false); setMedicine(null); setReason(''); setOverride(''); mine.reload()
      toast.success('Emergency restock raised - it now sits at the top of the priority queue')
    } catch (e) { toast.error(errorMessage(e)); setConfirm(false) } finally { setBusy(false) }
  }

  return (
    <>
      <PageHeader title="Emergency restock" subtitle="Override the computed priority for a medicine that is needed urgently. The reason and your name are recorded." />
      <div className="grid gap-5 lg:grid-cols-5">
        <Card title="Raise an emergency request" className="lg:col-span-3">
          <form onSubmit={(e: FormEvent) => { e.preventDefault(); if (valid) setConfirm(true) }} className="space-y-4">
            <div><span className="label">Medicine *</span><MedicineSelect value={medicine} onChange={setMedicine} /></div>
            <Field label="Reason *" hint={`${reason.trim().length}/10 characters minimum - e.g. “ICU outbreak, 3 days of cover left”`}><Textarea rows={3} maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} required /></Field>
            <Field label="Manual priority override (optional)" hint="Default 1000 - above every calculated score (0-100), so the request is served first. Enter a lower value to rank it relative to other emergencies."><Input type="number" min={1} max={100000} value={override} onChange={(e) => setOverride(e.target.value)} placeholder="1000" /></Field>
            <Button type="submit" variant="danger" disabled={!valid}>Raise emergency restock</Button>
          </form>
        </Card>
        <div className="space-y-5 lg:col-span-2">
          {created && (
            <Card title="Created"><p className="text-sm">Request for <b>{created.medicineName}</b> with priority <b>{fmtNumber(created.priorityScore, 0)}</b> is <StatusBadge value={created.status} />.</p>
              <Link to="/restock/heap" className="mt-2 inline-block text-sm font-medium text-brand-600 hover:underline">Watch it enter the heap →</Link></Card>
          )}
          <Card title="Open emergency requests" pad={false}>
            <DataTable rows={emergencies} rowKey={(t) => t.id} empty={<EmptyState title="No open emergencies" />}
              columns={[{ header: 'Medicine', cell: (t) => <div><span className="font-medium">{t.medicineName}</span><div className="text-xs text-slate-500">{t.emergencyBy} - {fmtDateTime(t.updatedAt ?? t.createdAt)}</div></div> }, { header: 'Score', cell: (t) => <Badge tone="red">{fmtNumber(t.priorityScore, 0)}</Badge> }]} />
          </Card>
        </div>
      </div>
      <ConfirmDialog open={confirm} danger loading={busy} title="Confirm emergency restock" confirmLabel="Raise emergency" onCancel={() => setConfirm(false)} onConfirm={() => void submit()}
        message={<>This jumps <b>{medicine?.name}</b> to the top of the restock queue and notifies the managers. Reason: “{reason.trim()}”.</>} />
    </>
  )
}
