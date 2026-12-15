import { useState, type FormEvent } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { MedicineApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useDebounce } from '../hooks/useDebounce'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { Button, Card, ConfirmDialog, CriticalityBadge, DataTable, DemoTag, EmptyState, ErrorState, Field, Input, Loading, Modal, PageHeader, Pagination, Select, StatusBadge } from '../components/ui'
import type { Criticality, Medicine, MedicineInput, MedicineType } from '../types'
import { fmtNumber } from '../utils/format'

const CRITS: Criticality[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL']
const blank: MedicineInput = { code: '', name: '', genericName: '', form: '', strength: '', unit: '', reorderLevel: 100, criticalLevel: 40, criticality: 'MEDIUM', unitCost: 0 }

export default function MedicinesPage() {
  const { hasRole } = useAuth()
  const canEdit = hasRole('PHARMACY_MANAGER')
  const toast = useToast()
  const nav = useNavigate()
  const [sp, setSp] = useSearchParams()
  const [q, setQ] = useState(sp.get('q') ?? '')
  const [typeId, setTypeId] = useState('')
  const [stockStatus, setStockStatus] = useState(sp.get('stockStatus') ?? '')
  const [criticality, setCriticality] = useState('')
  const [showInactive, setShowInactive] = useState(false)
  const [page, setPage] = useState(0)
  const dq = useDebounce(q, 300)

  const types = useFetch(() => MedicineApi.types(), [])
  const list = useFetch(() => MedicineApi.search({ q: dq, typeId, stockStatus, criticality, active: showInactive ? undefined : true, page, size: 15, sort: 'name,asc' }), [dq, typeId, stockStatus, criticality, showInactive, page])

  const [edit, setEdit] = useState<{ id?: string; data: MedicineInput } | null>(null)
  const [del, setDel] = useState<Medicine | null>(null)
  const [catOpen, setCatOpen] = useState(false)
  const [busy, setBusy] = useState(false)

  const changeFilter = (fn: () => void) => { fn(); setPage(0); setSp({}) }

  const save = async (e: FormEvent) => {
    e.preventDefault()
    if (!edit) return
    setBusy(true)
    try {
      if (edit.id) await MedicineApi.update(edit.id, edit.data); else await MedicineApi.create(edit.data)
      toast.success(edit.id ? 'Medicine updated' : 'Medicine created')
      setEdit(null); list.reload()
    } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }

  const remove = async () => {
    if (!del) return
    setBusy(true)
    try {
      const r = await MedicineApi.remove(del.id)
      toast.success(r && typeof r === 'object' && r.deactivated ? 'Medicine has history - it was deactivated instead of deleted' : 'Medicine deleted')
      setDel(null); list.reload()
    } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }

  const set = <K extends keyof MedicineInput>(k: K, v: MedicineInput[K]) => setEdit((s) => (s ? { ...s, data: { ...s.data, [k]: v } } : s))

  return (
    <>
      <PageHeader title="Medicines" subtitle="Search the medicine master list and current stock"
        actions={canEdit && <><Button variant="secondary" onClick={() => setCatOpen(true)}>Categories</Button><Button onClick={() => setEdit({ data: { ...blank } })}>Add medicine</Button></>} />
      <Card>
        <div className="mb-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          <Input className="lg:col-span-2" placeholder="Search name, generic name or code..." value={q} onChange={(e) => changeFilter(() => setQ(e.target.value))} aria-label="Search medicines" />
          <Select value={typeId} onChange={(e) => changeFilter(() => setTypeId(e.target.value))} aria-label="Category"><option value="">All categories</option>{types.data?.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</Select>
          <Select value={stockStatus} onChange={(e) => changeFilter(() => setStockStatus(e.target.value))} aria-label="Stock status"><option value="">Any stock level</option><option value="OK">OK</option><option value="LOW">Low</option><option value="CRITICAL">Critical</option><option value="OUT">Out of stock</option></Select>
          <Select value={criticality} onChange={(e) => changeFilter(() => setCriticality(e.target.value))} aria-label="Criticality"><option value="">Any criticality</option>{CRITS.map((c) => <option key={c}>{c}</option>)}</Select>
        </div>
        <label className="mb-3 flex items-center gap-2 text-xs text-slate-500"><input type="checkbox" checked={showInactive} onChange={(e) => changeFilter(() => setShowInactive(e.target.checked))} /> Include inactive medicines</label>
        {list.loading && !list.data ? <Loading /> : list.error ? <ErrorState message={list.error} onRetry={list.reload} /> : (
          <>
            <DataTable rows={list.data?.content ?? []} rowKey={(m) => m.id} onRowClick={(m) => nav(`/medicines/${m.id}`)}
              empty={<EmptyState title="No medicines match" hint="Try clearing the filters." />}
              columns={[
                { header: 'Medicine', cell: (m) => <div><span className="font-medium text-slate-900">{m.name}</span>{m.demo && <DemoTag />}{!m.active && <span className="ml-2 text-xs text-slate-400">(inactive)</span>}<div className="text-xs text-slate-400">{m.code} - {m.strength} {m.form}</div></div> },
                { header: 'Category', hideBelow: 'md', cell: (m) => m.typeName ?? '-' },
                { header: 'Stock', cell: (m) => <span className="tabular-nums">{fmtNumber(m.totalQuantity)} {m.unit}</span> },
                { header: 'Reorder / critical', hideBelow: 'lg', cell: (m) => <span className="tabular-nums text-slate-500">{fmtNumber(m.reorderLevel)} / {fmtNumber(m.criticalLevel)}</span> },
                { header: 'Status', cell: (m) => <StatusBadge value={m.stockStatus} /> },
                { header: 'Criticality', hideBelow: 'md', cell: (m) => <CriticalityBadge value={m.criticality} /> },
                ...(canEdit ? [{ header: '', cell: (m: Medicine) => (
                  <div className="flex gap-1" onClick={(e) => e.stopPropagation()}>
                    <Button small variant="secondary" onClick={() => setEdit({ id: m.id, data: { code: m.code, name: m.name, genericName: m.genericName, typeId: m.typeId, form: m.form, strength: m.strength, unit: m.unit, reorderLevel: m.reorderLevel, criticalLevel: m.criticalLevel, criticality: m.criticality, unitCost: m.unitCost, preferredSupplierId: m.preferredSupplierId, active: m.active, version: m.version } })}>Edit</Button>
                    <Button small variant="ghost" onClick={() => setDel(m)}>Delete</Button>
                  </div>) }] : []),
              ]} />
            <Pagination page={list.data?.page ?? 0} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} />
          </>
        )}
      </Card>

      <Modal open={!!edit} title={edit?.id ? 'Edit medicine' : 'Add medicine'} onClose={() => setEdit(null)} wide
        footer={<><Button variant="secondary" onClick={() => setEdit(null)}>Cancel</Button><Button type="submit" form="med-form" loading={busy}>Save</Button></>}>
        {edit && (
          <form id="med-form" onSubmit={save} className="grid gap-3 sm:grid-cols-2">
            <Field label="Code *"><Input required maxLength={40} value={edit.data.code} onChange={(e) => set('code', e.target.value)} /></Field>
            <Field label="Name *"><Input required maxLength={120} value={edit.data.name} onChange={(e) => set('name', e.target.value)} /></Field>
            <Field label="Generic name"><Input value={edit.data.genericName ?? ''} onChange={(e) => set('genericName', e.target.value)} /></Field>
            <Field label="Category"><Select value={edit.data.typeId ?? ''} onChange={(e) => set('typeId', e.target.value || undefined)}><option value="">-</option>{types.data?.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</Select></Field>
            <Field label="Form"><Input value={edit.data.form ?? ''} onChange={(e) => set('form', e.target.value)} placeholder="Tablet, Injection..." /></Field>
            <Field label="Strength"><Input value={edit.data.strength ?? ''} onChange={(e) => set('strength', e.target.value)} placeholder="500mg" /></Field>
            <Field label="Unit"><Input value={edit.data.unit ?? ''} onChange={(e) => set('unit', e.target.value)} placeholder="tablets" /></Field>
            <Field label="Unit cost"><Input type="number" min={0} step="0.01" value={edit.data.unitCost} onChange={(e) => set('unitCost', Number(e.target.value))} /></Field>
            <Field label="Reorder level *" hint="Low-stock threshold"><Input type="number" min={0} required value={edit.data.reorderLevel} onChange={(e) => set('reorderLevel', Number(e.target.value))} /></Field>
            <Field label="Critical level *" hint="Must not exceed the reorder level"><Input type="number" min={0} required value={edit.data.criticalLevel} onChange={(e) => set('criticalLevel', Number(e.target.value))} /></Field>
            <Field label="Criticality" hint="Clinical importance - raises restock priority"><Select value={edit.data.criticality} onChange={(e) => set('criticality', e.target.value as Criticality)}>{CRITS.map((c) => <option key={c}>{c}</option>)}</Select></Field>
            {edit.id && <Field label="Status"><Select value={edit.data.active ? 'true' : 'false'} onChange={(e) => set('active', e.target.value === 'true')}><option value="true">Active</option><option value="false">Inactive</option></Select></Field>}
          </form>
        )}
      </Modal>

      <ConfirmDialog open={!!del} danger loading={busy} title="Delete medicine" confirmLabel="Delete" onCancel={() => setDel(null)} onConfirm={() => void remove()}
        message={<>Delete <b>{del?.name}</b>? Medicines with stock cannot be deleted. Medicines that already have batches, consumption history or orders are deactivated instead, so history stays intact.</>} />
      <CategoriesModal open={catOpen} onClose={() => { setCatOpen(false); types.reload() }} types={types.data ?? []} />
    </>
  )
}

function CategoriesModal({ open, onClose, types }: { open: boolean; onClose: () => void; types: MedicineType[] }) {
  const toast = useToast()
  const [name, setName] = useState('')
  const [rows, setRows] = useState<MedicineType[] | null>(null)
  const list = rows ?? types
  const reload = async () => setRows(await MedicineApi.types())

  const add = async (e: FormEvent) => {
    e.preventDefault()
    try { await MedicineApi.createType({ name }); setName(''); await reload(); toast.success('Category added') } catch (err) { toast.error(errorMessage(err)) }
  }
  const rename = async (t: MedicineType) => {
    const n = window.prompt('New category name', t.name)
    if (!n || n === t.name) return
    try { await MedicineApi.updateType(t.id, { name: n, description: t.description, active: t.active }); await reload() } catch (err) { toast.error(errorMessage(err)) }
  }
  const remove = async (t: MedicineType) => {
    if (!window.confirm(`Delete category "${t.name}"?`)) return
    try { await MedicineApi.removeType(t.id); await reload(); toast.success('Category deleted') } catch (err) { toast.error(errorMessage(err)) }
  }
  return (
    <Modal open={open} title="Medicine categories" onClose={onClose}>
      <form onSubmit={add} className="mb-4 flex gap-2"><Input required maxLength={80} placeholder="New category name" value={name} onChange={(e) => setName(e.target.value)} /><Button type="submit">Add</Button></form>
      <ul className="divide-y divide-slate-100">
        {list.map((t) => (
          <li key={t.id} className="flex items-center justify-between py-2 text-sm"><span>{t.name}</span>
            <span className="flex gap-1"><Button small variant="secondary" onClick={() => void rename(t)}>Rename</Button><Button small variant="ghost" onClick={() => void remove(t)}>Delete</Button></span></li>
        ))}
      </ul>
    </Modal>
  )
}
