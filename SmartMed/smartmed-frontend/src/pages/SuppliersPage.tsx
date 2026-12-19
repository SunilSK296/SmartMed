import { useState, type FormEvent } from 'react'
import { SupplierApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useDebounce } from '../hooks/useDebounce'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { Badge, Button, Card, DataTable, DemoTag, EmptyState, ErrorState, Field, Input, Loading, Modal, PageHeader, Pagination, Select } from '../components/ui'
import type { Supplier, SupplierInput } from '../types'

const blank: SupplierInput = { name: '', contactPerson: '', email: '', phone: '', address: '', leadTimeDays: 3, active: true }

export default function SuppliersPage() {
  const { hasRole } = useAuth()
  const canEdit = hasRole('INVENTORY_MANAGER')
  const toast = useToast()
  const [q, setQ] = useState('')
  const [page, setPage] = useState(0)
  const dq = useDebounce(q)
  const list = useFetch(() => SupplierApi.list({ q: dq, page, size: 15, sort: 'name,asc' }), [dq, page])
  const [edit, setEdit] = useState<{ id?: string; data: SupplierInput } | null>(null)
  const [busy, setBusy] = useState(false)
  const set = <K extends keyof SupplierInput>(k: K, v: SupplierInput[K]) => setEdit((s) => (s ? { ...s, data: { ...s.data, [k]: v } } : s))

  const save = async (e: FormEvent) => {
    e.preventDefault()
    if (!edit) return
    setBusy(true)
    try { if (edit.id) await SupplierApi.update(edit.id, edit.data); else await SupplierApi.create(edit.data); toast.success('Supplier saved'); setEdit(null); list.reload() } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }

  return (
    <>
      <PageHeader title="Suppliers" subtitle="External suppliers receive purchase orders and deliver stock" actions={canEdit && <Button onClick={() => setEdit({ data: { ...blank } })}>Add supplier</Button>} />
      <Card>
        <Input className="mb-4 max-w-sm" placeholder="Search suppliers..." value={q} onChange={(e) => { setQ(e.target.value); setPage(0) }} aria-label="Search suppliers" />
        {list.loading && !list.data ? <Loading /> : list.error ? <ErrorState message={list.error} onRetry={list.reload} /> : (
          <>
            <DataTable rows={list.data?.content ?? []} rowKey={(s) => s.id} empty={<EmptyState title="No suppliers" />}
              columns={[
                { header: 'Supplier', cell: (s) => <div><span className="font-medium">{s.name}</span>{s.demo && <DemoTag />}<div className="text-xs text-slate-400">{s.address}</div></div> },
                { header: 'Contact', hideBelow: 'md', cell: (s) => <div>{s.contactPerson}<div className="text-xs text-slate-400">{s.email} {s.phone}</div></div> },
                { header: 'Lead time', hideBelow: 'md', cell: (s) => `${s.leadTimeDays} days` },
                { header: 'Status', cell: (s) => <Badge tone={s.active ? 'green' : 'slate'}>{s.active ? 'ACTIVE' : 'INACTIVE'}</Badge> },
                ...(canEdit ? [{ header: '', cell: (s: Supplier) => <Button small variant="secondary" onClick={() => setEdit({ id: s.id, data: { name: s.name, contactPerson: s.contactPerson, email: s.email, phone: s.phone, address: s.address, leadTimeDays: s.leadTimeDays, active: s.active, version: s.version } })}>Edit</Button> }] : []),
              ]} />
            <Pagination page={list.data?.page ?? 0} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} />
          </>
        )}
      </Card>
      <Modal open={!!edit} title={edit?.id ? 'Edit supplier' : 'Add supplier'} onClose={() => setEdit(null)} footer={<><Button variant="secondary" onClick={() => setEdit(null)}>Cancel</Button><Button type="submit" form="sup-form" loading={busy}>Save</Button></>}>
        {edit && (
          <form id="sup-form" onSubmit={save} className="grid gap-3 sm:grid-cols-2">
            <Field label="Name *" className="sm:col-span-2"><Input required maxLength={120} value={edit.data.name} onChange={(e) => set('name', e.target.value)} /></Field>
            <Field label="Contact person"><Input value={edit.data.contactPerson ?? ''} onChange={(e) => set('contactPerson', e.target.value)} /></Field>
            <Field label="Phone"><Input value={edit.data.phone ?? ''} onChange={(e) => set('phone', e.target.value)} /></Field>
            <Field label="E-mail" className="sm:col-span-2"><Input type="email" value={edit.data.email ?? ''} onChange={(e) => set('email', e.target.value)} /></Field>
            <Field label="Address" className="sm:col-span-2"><Input value={edit.data.address ?? ''} onChange={(e) => set('address', e.target.value)} /></Field>
            <Field label="Lead time (days)" hint="Informational - not part of the priority score"><Input type="number" min={0} value={edit.data.leadTimeDays} onChange={(e) => set('leadTimeDays', Number(e.target.value))} /></Field>
            <Field label="Status"><Select value={edit.data.active ? 'true' : 'false'} onChange={(e) => set('active', e.target.value === 'true')}><option value="true">Active</option><option value="false">Inactive</option></Select></Field>
          </form>
        )}
      </Modal>
    </>
  )
}
