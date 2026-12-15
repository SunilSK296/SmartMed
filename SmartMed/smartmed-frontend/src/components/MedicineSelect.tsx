import { useEffect, useRef, useState } from 'react'
import { MedicineApi } from '../services/endpoints'
import { useDebounce } from '../hooks/useDebounce'
import type { Medicine } from '../types'
import { StatusBadge, Spinner } from './ui'
import { fmtNumber } from '../utils/format'

/** Type-ahead medicine picker backed by the search API (never loads the full catalogue). */
export function MedicineSelect({ value, onChange, placeholder = 'Search medicine by name or code...', activeOnly = true }: {
  value: Medicine | null; onChange: (m: Medicine | null) => void; placeholder?: string; activeOnly?: boolean
}) {
  const [text, setText] = useState('')
  const [open, setOpen] = useState(false)
  const [rows, setRows] = useState<Medicine[]>([])
  const [busy, setBusy] = useState(false)
  const q = useDebounce(text, 250)
  const box = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return
    let live = true
    setBusy(true)
    MedicineApi.search({ q, size: 8, active: activeOnly ? true : undefined, sort: 'name,asc' })
      .then((p) => { if (live) setRows(p.content) })
      .catch(() => { if (live) setRows([]) })
      .finally(() => { if (live) setBusy(false) })
    return () => { live = false }
  }, [q, open, activeOnly])

  useEffect(() => {
    const close = (e: MouseEvent) => { if (box.current && !box.current.contains(e.target as Node)) setOpen(false) }
    document.addEventListener('mousedown', close)
    return () => document.removeEventListener('mousedown', close)
  }, [])

  if (value) {
    return (
      <div className="flex items-center justify-between rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm">
        <span><span className="font-medium text-slate-900">{value.name}</span> <span className="text-slate-400">{value.code}</span></span>
        <button type="button" className="text-xs font-medium text-brand-600 hover:underline" onClick={() => { onChange(null); setText('') }}>Change</button>
      </div>
    )
  }
  return (
    <div className="relative" ref={box}>
      <input className="input" value={text} placeholder={placeholder} onFocus={() => setOpen(true)} onChange={(e) => { setText(e.target.value); setOpen(true) }} aria-label="Search medicine" autoComplete="off" />
      {open && (
        <ul className="absolute z-30 mt-1 max-h-64 w-full overflow-y-auto rounded-lg border border-slate-200 bg-white shadow-lg" role="listbox">
          {busy && <li className="flex items-center gap-2 px-3 py-2 text-xs text-slate-500"><Spinner size={12} /> Searching...</li>}
          {!busy && rows.length === 0 && <li className="px-3 py-2 text-xs text-slate-500">No medicines found</li>}
          {rows.map((m) => (
            <li key={m.id} role="option" aria-selected="false" className="flex cursor-pointer items-center justify-between gap-2 px-3 py-2 text-sm hover:bg-navy-50" onClick={() => { onChange(m); setOpen(false) }}>
              <span><span className="font-medium">{m.name}</span> <span className="text-xs text-slate-400">{m.code}</span></span>
              <span className="flex items-center gap-2 text-xs text-slate-500">{fmtNumber(m.totalQuantity)} {m.unit ?? ''}<StatusBadge value={m.stockStatus} /></span>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
