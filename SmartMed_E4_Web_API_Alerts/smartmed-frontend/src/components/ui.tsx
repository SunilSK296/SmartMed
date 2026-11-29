import { useEffect, useRef, type ButtonHTMLAttributes, type ReactNode, type SelectHTMLAttributes, type InputHTMLAttributes, type TextareaHTMLAttributes } from 'react'

export const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ')

// ---------------------------------------------------------------- Button
type Variant = 'primary' | 'secondary' | 'danger' | 'ghost' | 'success'
const variants: Record<Variant, string> = {
  primary: 'bg-navy-700 text-white hover:bg-navy-800 focus-visible:ring-navy-500',
  secondary: 'bg-white text-slate-700 border border-slate-300 hover:bg-slate-50 focus-visible:ring-slate-400',
  danger: 'bg-red-600 text-white hover:bg-red-700 focus-visible:ring-red-500',
  success: 'bg-emerald-600 text-white hover:bg-emerald-700 focus-visible:ring-emerald-500',
  ghost: 'text-slate-600 hover:bg-slate-100 focus-visible:ring-slate-400',
}
interface BtnProps extends ButtonHTMLAttributes<HTMLButtonElement> { variant?: Variant; loading?: boolean; small?: boolean }
export function Button({ variant = 'primary', loading, small, className, children, disabled, ...rest }: BtnProps) {
  return (
    <button
      {...rest}
      disabled={disabled || loading}
      className={cx('inline-flex items-center justify-center gap-2 rounded-lg font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-offset-1 disabled:cursor-not-allowed disabled:opacity-50', small ? 'px-2.5 py-1.5 text-xs' : 'px-4 py-2 text-sm', variants[variant], className)}
    >
      {loading && <Spinner size={14} />}
      {children}
    </button>
  )
}

export function Spinner({ size = 20 }: { size?: number }) {
  return <svg className="animate-spin" width={size} height={size} viewBox="0 0 24 24" fill="none" aria-label="loading"><circle cx="12" cy="12" r="10" stroke="currentColor" strokeWidth="3" opacity=".25" /><path d="M22 12a10 10 0 0 0-10-10" stroke="currentColor" strokeWidth="3" strokeLinecap="round" /></svg>
}

// ---------------------------------------------------------------- layout atoms
export function Card({ title, actions, children, className, pad = true }: { title?: ReactNode; actions?: ReactNode; children: ReactNode; className?: string; pad?: boolean }) {
  return (
    <section className={cx('rounded-xl border border-slate-200 bg-white shadow-card', className)}>
      {(title || actions) && (
        <header className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 px-4 py-3">
          <h2 className="text-sm font-semibold text-navy-900">{title}</h2>
          <div className="flex items-center gap-2">{actions}</div>
        </header>
      )}
      <div className={pad ? 'p-4' : ''}>{children}</div>
    </section>
  )
}

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: string; actions?: ReactNode }) {
  return (
    <div className="mb-5 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-xl font-bold text-navy-900">{title}</h1>
        {subtitle && <p className="mt-0.5 text-sm text-slate-500">{subtitle}</p>}
      </div>
      <div className="flex flex-wrap items-center gap-2">{actions}</div>
    </div>
  )
}

type Tone = 'slate' | 'blue' | 'green' | 'amber' | 'red' | 'purple'
const tones: Record<Tone, string> = {
  slate: 'bg-slate-100 text-slate-700', blue: 'bg-blue-100 text-blue-800', green: 'bg-emerald-100 text-emerald-800',
  amber: 'bg-amber-100 text-amber-800', red: 'bg-red-100 text-red-800', purple: 'bg-purple-100 text-purple-800',
}
export function Badge({ tone = 'slate', children }: { tone?: Tone; children: ReactNode }) {
  return <span className={cx('inline-flex items-center rounded-full px-2 py-0.5 text-xs font-semibold', tones[tone])}>{children}</span>
}

const statusTone: Record<string, Tone> = {
  OK: 'green', LOW: 'amber', CRITICAL: 'red', OUT: 'red', ACTIVE: 'green', DEPLETED: 'slate', EXPIRED: 'red',
  OPEN: 'blue', APPROVED: 'green', REJECTED: 'red', ORDERED: 'purple', FULFILLED: 'green', CANCELLED: 'slate',
  CREATED: 'slate', SENT: 'blue', PARTIALLY_RECEIVED: 'amber', RECEIVED: 'green',
  LOW_STOCK: 'amber', CRITICAL_STOCK: 'red', EXPIRY_SOON: 'amber',
  COMPLETED: 'green', FAILED: 'red', QUEUED: 'slate', PROCESSING: 'blue', UP: 'green', DEGRADED: 'red', DELIVERED: 'green', PENDING: 'amber',
  INFO: 'blue', WARNING: 'amber', MEDIUM: 'blue', HIGH: 'amber',
}
export function StatusBadge({ value }: { value: string }) {
  const tone = statusTone[value] ?? 'slate'
  return <Badge tone={tone}>{value.replace(/_/g, ' ')}</Badge>
}

export function CriticalityBadge({ value }: { value: string }) {
  const tone: Tone = value === 'CRITICAL' ? 'red' : value === 'HIGH' ? 'amber' : value === 'MEDIUM' ? 'blue' : 'slate'
  return <Badge tone={tone}>{value}</Badge>
}

export function DemoTag() {
  return <span title="Generated demonstration data" className="ml-1 rounded bg-slate-200 px-1 text-[10px] font-bold uppercase text-slate-600">demo</span>
}

export function StatCard({ label, value, hint, tone = 'slate', onClick }: { label: string; value: ReactNode; hint?: string; tone?: Tone; onClick?: () => void }) {
  const ring: Record<Tone, string> = { slate: 'border-slate-200', blue: 'border-blue-200', green: 'border-emerald-200', amber: 'border-amber-300', red: 'border-red-300', purple: 'border-purple-200' }
  const Tag = onClick ? 'button' : 'div'
  return (
    <Tag onClick={onClick} className={cx('rounded-xl border bg-white p-4 text-left shadow-card', ring[tone], onClick && 'transition hover:shadow-md')}>
      <div className="text-xs font-semibold uppercase tracking-wide text-slate-500">{label}</div>
      <div className="mt-1 text-2xl font-bold text-navy-900">{value}</div>
      {hint && <div className="mt-0.5 text-xs text-slate-500">{hint}</div>}
    </Tag>
  )
}

// ---------------------------------------------------------------- states
export function Loading({ label = 'Loading...' }: { label?: string }) {
  return <div className="flex items-center justify-center gap-2 py-10 text-sm text-slate-500"><Spinner /> {label}</div>
}
export function EmptyState({ title, hint, action }: { title: string; hint?: string; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-1 py-10 text-center">
      <div className="text-3xl" aria-hidden>🗂️</div>
      <div className="text-sm font-semibold text-slate-700">{title}</div>
      {hint && <div className="max-w-sm text-xs text-slate-500">{hint}</div>}
      {action && <div className="mt-2">{action}</div>}
    </div>
  )
}
export function ErrorState({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div role="alert" className="flex flex-col items-center gap-2 rounded-lg border border-red-200 bg-red-50 px-4 py-6 text-center">
      <div className="text-sm font-semibold text-red-800">Something went wrong</div>
      <div className="text-xs text-red-700">{message}</div>
      {onRetry && <Button variant="secondary" small onClick={onRetry}>Try again</Button>}
    </div>
  )
}

// ---------------------------------------------------------------- forms
export function Field({ label, error, hint, children, className }: { label: string; error?: string; hint?: string; children: ReactNode; className?: string }) {
  return (
    <label className={cx('block', className)}>
      <span className="label">{label}</span>
      {children}
      {hint && !error && <span className="mt-1 block text-xs text-slate-400">{hint}</span>}
      {error && <span className="mt-1 block text-xs text-red-600">{error}</span>}
    </label>
  )
}
export const Input = (p: InputHTMLAttributes<HTMLInputElement>) => <input {...p} className={cx('input', p.className)} />
export const Select = (p: SelectHTMLAttributes<HTMLSelectElement>) => <select {...p} className={cx('input', p.className)} />
export const Textarea = (p: TextareaHTMLAttributes<HTMLTextAreaElement>) => <textarea {...p} className={cx('input', p.className)} />

// ---------------------------------------------------------------- dialogs
export function Modal({ open, title, onClose, children, footer, wide }: { open: boolean; title: string; onClose: () => void; children: ReactNode; footer?: ReactNode; wide?: boolean }) {
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!open) return
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose() }
    document.addEventListener('keydown', onKey)
    ref.current?.focus()
    return () => document.removeEventListener('keydown', onKey)
  }, [open, onClose])
  if (!open) return null
  return (
    <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto bg-slate-900/50 p-4 sm:items-center" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose() }}>
      <div ref={ref} tabIndex={-1} role="dialog" aria-modal="true" aria-label={title} className={cx('w-full rounded-xl bg-white shadow-xl outline-none', wide ? 'max-w-3xl' : 'max-w-lg')}>
        <header className="flex items-center justify-between border-b border-slate-100 px-5 py-3">
          <h3 className="text-base font-semibold text-navy-900">{title}</h3>
          <button onClick={onClose} className="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700" aria-label="Close">✕</button>
        </header>
        <div className="max-h-[70vh] overflow-y-auto px-5 py-4">{children}</div>
        {footer && <footer className="flex justify-end gap-2 border-t border-slate-100 px-5 py-3">{footer}</footer>}
      </div>
    </div>
  )
}

export function ConfirmDialog({ open, title, message, confirmLabel = 'Confirm', danger, loading, onConfirm, onCancel, children }: {
  open: boolean; title: string; message: ReactNode; confirmLabel?: string; danger?: boolean; loading?: boolean; onConfirm: () => void; onCancel: () => void; children?: ReactNode
}) {
  return (
    <Modal open={open} title={title} onClose={onCancel}
      footer={<><Button variant="secondary" onClick={onCancel}>Cancel</Button><Button variant={danger ? 'danger' : 'primary'} loading={loading} onClick={onConfirm}>{confirmLabel}</Button></>}>
      <div className="text-sm text-slate-600">{message}</div>
      {children}
    </Modal>
  )
}

// ---------------------------------------------------------------- table + pagination
export interface Column<T> { header: string; cell: (row: T) => ReactNode; className?: string; hideBelow?: 'md' | 'lg' }
export function DataTable<T>({ columns, rows, rowKey, onRowClick, empty }: { columns: Column<T>[]; rows: T[]; rowKey: (r: T) => string; onRowClick?: (r: T) => void; empty?: ReactNode }) {
  if (rows.length === 0) return <>{empty ?? <EmptyState title="Nothing to show" />}</>
  const hide = (h?: 'md' | 'lg') => (h === 'md' ? 'hidden md:table-cell' : h === 'lg' ? 'hidden lg:table-cell' : '')
  return (
    <div className="overflow-x-auto">
      <table className="min-w-full divide-y divide-slate-100">
        <thead className="bg-slate-50"><tr>{columns.map((c) => <th key={c.header} className={cx('th', hide(c.hideBelow))}>{c.header}</th>)}</tr></thead>
        <tbody className="divide-y divide-slate-100">
          {rows.map((r) => (
            <tr key={rowKey(r)} onClick={onRowClick ? () => onRowClick(r) : undefined} className={cx(onRowClick && 'cursor-pointer hover:bg-navy-50/60')}>
              {columns.map((c) => <td key={c.header} className={cx('td', c.className, hide(c.hideBelow))}>{c.cell(r)}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export function Pagination({ page, totalPages, total, onPage }: { page: number; totalPages: number; total: number; onPage: (p: number) => void }) {
  if (totalPages <= 1) return <div className="px-1 pt-3 text-xs text-slate-400">{total} record{total === 1 ? '' : 's'}</div>
  return (
    <div className="flex items-center justify-between pt-3 text-sm">
      <span className="text-xs text-slate-500">{total} records - page {page + 1} of {totalPages}</span>
      <div className="flex gap-2">
        <Button variant="secondary" small disabled={page === 0} onClick={() => onPage(page - 1)}>Previous</Button>
        <Button variant="secondary" small disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>Next</Button>
      </div>
    </div>
  )
}

/** Horizontal 0..1 bar used for the four priority factors. */
export function Meter({ value, tone = 'bg-navy-500', label }: { value: number; tone?: string; label?: string }) {
  return (
    <div className="flex items-center gap-2" title={label}>
      <div className="h-2 w-20 overflow-hidden rounded-full bg-slate-200"><div className={cx('h-full rounded-full', tone)} style={{ width: `${Math.max(0, Math.min(1, value)) * 100}%` }} /></div>
      <span className="w-8 text-right text-xs tabular-nums text-slate-500">{Math.round(value * 100)}</span>
    </div>
  )
}
