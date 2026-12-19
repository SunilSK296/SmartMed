import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { RestockApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useRealtime } from '../hooks/useRealtime'
import { useToast } from '../components/Toast'
import { PriorityBreakdown } from '../features/restock/PriorityBreakdown'
import { Badge, Button, Card, ConfirmDialog, EmptyState, ErrorState, Field, Loading, Modal, PageHeader, StatusBadge, Textarea } from '../components/ui'
import type { ReorderTask } from '../types'
import { fmtNumber } from '../utils/format'

export default function ApprovalsPage() {
  const toast = useToast()
  const nav = useNavigate()
  const queue = useFetch(() => RestockApi.priority(), [])
  const approved = useFetch(() => RestockApi.list({ status: 'APPROVED', size: 20 }), [])
  const [rejecting, setRejecting] = useState<ReorderTask | null>(null)
  const [approving, setApproving] = useState<ReorderTask | null>(null)
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  useRealtime(['stock-update'], () => queue.reload())

  const act = async (fn: () => Promise<unknown>, msg: string) => {
    setBusy(true)
    try { await fn(); toast.success(msg); setRejecting(null); setApproving(null); setNote(''); queue.reload(); approved.reload() } catch (e) { toast.error(errorMessage(e)); queue.reload() } finally { setBusy(false) }
  }

  const open = queue.data ?? []
  return (
    <>
      <PageHeader title="Restock approvals" subtitle="Review open requests, most urgent first" actions={
        <Button disabled={open.length === 0} onClick={() => setApproving(open[0].task)}>Serve highest priority</Button>} />
      {queue.loading && !queue.data ? <Loading /> : queue.error ? <ErrorState message={queue.error} onRetry={queue.reload} /> : open.length === 0 ? (
        <Card><EmptyState title="Nothing waiting for approval" hint="New requests appear here automatically." /></Card>
      ) : (
        <div className="space-y-3">
          {open.map(({ rank, task: t }) => (
            <Card key={t.id} title={<span className="flex items-center gap-2"><span className="text-slate-400">#{rank}</span>{t.medicineName}{t.emergency && <Badge tone="red">EMERGENCY</Badge>}</span>}
              actions={<><span className="mr-2 text-sm text-slate-500">Priority <b className="text-navy-900">{fmtNumber(t.priorityScore, 1)}</b></span>
                <Button small variant="success" onClick={() => { setApproving(t); setNote('') }}>Approve</Button><Button small variant="danger" onClick={() => { setRejecting(t); setNote('') }}>Reject</Button></>}>
              <PriorityBreakdown task={t} />
            </Card>
          ))}
        </div>
      )}
      <Card className="mt-6" title="Approved - waiting for a purchase order">
        {(approved.data?.content ?? []).length === 0 ? <EmptyState title="No approved requests waiting" /> : (
          <ul className="divide-y divide-slate-100">
            {approved.data!.content.map((t) => (
              <li key={t.id} className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm"><span><b>{t.medicineName}</b> - suggested {fmtNumber(t.suggestedQuantity)} <StatusBadge value={t.status} /></span>
                <Button small onClick={() => nav(`/purchase-orders?taskId=${t.id}`)}>Create purchase order</Button></li>
            ))}
          </ul>
        )}
      </Card>

      <ConfirmDialog open={!!approving} loading={busy} title="Approve restock request" confirmLabel="Approve" onCancel={() => setApproving(null)}
        onConfirm={() => approving && void act(() => RestockApi.approve(approving.id, note || undefined), `Approved ${approving.medicineName}`)}
        message={<>Approve the request for <b>{approving?.medicineName}</b> (suggested {fmtNumber(approving?.suggestedQuantity)} units)? It leaves the heap and can then be ordered.</>}>
        <Field label="Note (optional)" className="mt-3"><Textarea rows={2} maxLength={300} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
      </ConfirmDialog>
      <Modal open={!!rejecting} title="Reject restock request" onClose={() => setRejecting(null)}
        footer={<><Button variant="secondary" onClick={() => setRejecting(null)}>Cancel</Button><Button variant="danger" loading={busy} disabled={note.trim().length === 0} onClick={() => rejecting && void act(() => RestockApi.reject(rejecting.id, note.trim()), `Rejected ${rejecting.medicineName}`)}>Reject</Button></>}>
        <p className="mb-3 text-sm text-slate-600">Reject <b>{rejecting?.medicineName}</b>. The request will not be re-created automatically for 24 hours.</p>
        <Field label="Reason *"><Textarea rows={3} maxLength={300} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
      </Modal>
    </>
  )
}
