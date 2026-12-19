import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react'
import { cx } from './ui'
/* kiran ece*/
type Kind = 'success' | 'error' | 'info' | 'warning'
interface Toast { id: number; kind: Kind; text: string }
interface Ctx { push: (kind: Kind, text: string) => void; success: (t: string) => void; error: (t: string) => void; info: (t: string) => void; warning: (t: string) => void }

const ToastCtx = createContext<Ctx | null>(null)
const styles: Record<Kind, string> = {
	success: 'border-emerald-300 bg-emerald-50 text-emerald-900', error: 'border-red-300 bg-red-50 text-red-900',
	info: 'border-blue-300 bg-blue-50 text-blue-900', warning: 'border-amber-300 bg-amber-50 text-amber-900',
}

export function ToastProvider({ children }: { children: ReactNode }) {
	const [items, setItems] = useState<Toast[]>([])
	const push = useCallback((kind: Kind, text: string) => {
		const id = Date.now() + Math.random()
		setItems((s) => [...s.slice(-3), { id, kind, text }])
		window.setTimeout(() => setItems((s) => s.filter((t) => t.id !== id)), kind === 'error' ? 7000 : 4500)
	}, [])
	const value = useMemo<Ctx>(() => ({ push, success: (t) => push('success', t), error: (t) => push('error', t), info: (t) => push('info', t), warning: (t) => push('warning', t) }), [push])
	return (
		<ToastCtx.Provider value={value}>
			{children}
			<div className="pointer-events-none fixed bottom-4 right-4 z-[60] flex w-[22rem] max-w-[calc(100vw-2rem)] flex-col gap-2" aria-live="polite">
				{items.map((t) => (
					<div key={t.id} role="status" className={cx('pointer-events-auto flex items-start justify-between gap-3 rounded-lg border px-3 py-2 text-sm shadow-lg', styles[t.kind])}>
						<span>{t.text}</span>
						<button className="opacity-60 hover:opacity-100" onClick={() => setItems((s) => s.filter((x) => x.id !== t.id))} aria-label="Dismiss"><svg className="h-3.5 w-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5"><path d="M6 6l12 12M18 6L6 18"/></svg></button>
					</div>
				))}
			</div>
		</ToastCtx.Provider>
	)
}

export function useToast(): Ctx {
	const c = useContext(ToastCtx)
	if (!c) throw new Error('useToast must be used inside ToastProvider')
	return c
}
