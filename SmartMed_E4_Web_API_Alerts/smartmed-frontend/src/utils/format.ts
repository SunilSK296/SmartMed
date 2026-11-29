export const fmtNumber = (n: number | undefined | null, digits = 0) =>
  n === undefined || n === null || Number.isNaN(n) ? '-' : n.toLocaleString(undefined, { maximumFractionDigits: digits, minimumFractionDigits: digits })

export const fmtDate = (iso?: string) => (iso ? new Date(iso.length === 10 ? `${iso}T00:00:00` : iso).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: '2-digit' }) : '-')

export const fmtDateTime = (iso?: string) => (iso ? new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : '-')

export const fmtMoney = (n: number) => n.toLocaleString(undefined, { style: 'currency', currency: 'INR', maximumFractionDigits: 2 })

export const pct = (v: number) => `${Math.round(v * 100)}%`

export const roleLabel = (r?: string) => (r ?? '').split('_').map((w) => w.charAt(0) + w.slice(1).toLowerCase()).join(' ')

export const titleCase = (s?: string) => (s ?? '').toLowerCase().split('_').map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')

export const relativeDays = (days: number) => (days < 0 ? `expired ${Math.abs(days)}d ago` : days === 0 ? 'expires today' : `in ${days}d`)

/** Collision-safe idempotency key for one logical user action (survives double clicks and retries). */
export const newKey = (prefix: string) => `${prefix}-${crypto.randomUUID()}`

export const toIsoDate = (d: Date) => d.toISOString().slice(0, 10)
export const daysAgoIso = (n: number) => { const d = new Date(); d.setDate(d.getDate() - n); return toIsoDate(d) }
