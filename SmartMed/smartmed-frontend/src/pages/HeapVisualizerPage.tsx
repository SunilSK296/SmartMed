import { useEffect, useState } from 'react'
import { EngineApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useRealtime } from '../hooks/useRealtime'
import { useAuth } from '../features/auth/AuthContext'
import { useToast } from '../components/Toast'
import { HeapTree } from '../features/heap/HeapTree'
import { Badge, Button, Card, DataTable, EmptyState, ErrorState, Loading, PageHeader, StatCard, cx } from '../components/ui'
import { fmtNumber } from '../utils/format'

const opTone = (t: string) => (t === 'INSERT' ? 'text-emerald-700' : t === 'EXTRACT_MAX' ? 'text-red-700' : t === 'DELETE' ? 'text-slate-600' : t === 'EMERGENCY_OVERRIDE' ? 'text-red-700 font-bold' : t === 'REBUILD' ? 'text-purple-700' : 'text-blue-700')

export default function HeapVisualizerPage() {
  const toast = useToast()
  const { hasRole } = useAuth()
  const heap = useFetch(() => EngineApi.heap(), [])
  const [busy, setBusy] = useState(false)
  const [auto, setAuto] = useState(true)

  useRealtime(['stock-update'], () => heap.reload())
  useEffect(() => {
    if (!auto) return
    const t = window.setInterval(() => heap.reload(), 5000)
    return () => window.clearInterval(t)
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [auto])

  const run = async (fn: () => Promise<unknown>, msg: string) => {
    setBusy(true)
    try { await fn(); toast.success(msg); heap.reload() } catch (e) { toast.error(errorMessage(e)) } finally { setBusy(false) }
  }

  const h = heap.data
  return (
    <>
      <PageHeader title="Indexed 4-ary Max-Heap visualizer" subtitle="Live state of the restock scheduler: 4-ary tree, backing array and the real operation log from the backend"
        actions={<>
          <label className="flex items-center gap-1.5 text-xs text-slate-500"><input type="checkbox" checked={auto} onChange={(e) => setAuto(e.target.checked)} /> auto-refresh (5 s)</label>
          <Button variant="secondary" onClick={heap.reload}>Refresh</Button>
          {hasRole('INVENTORY_MANAGER', 'PHARMACY_MANAGER') && <>
            <Button variant="secondary" loading={busy} onClick={() => void run(() => EngineApi.recalc(), 'Priorities recalculated (updatePriority per task)')}>Recalculate priorities</Button>
            <Button variant="secondary" loading={busy} onClick={() => void run(() => EngineApi.rebuild(), 'Heap rebuilt from the database (Floyd O(n))')}>Rebuild from DB</Button>
          </>}
        </>} />
      {heap.loading && !h ? <Loading /> : heap.error || !h ? <ErrorState message={heap.error ?? 'No data'} onRetry={heap.reload} /> : (
        <>
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-6">
            <StatCard label="Heap size" value={h.size} />
            <StatCard label="Valid heap" value={h.validHeap ? 'Yes' : 'NO'} tone={h.validHeap ? 'green' : 'red'} hint="parent ≥ children" />
            <StatCard label="Index map" value={h.indexConsistent ? 'Consistent' : 'BROKEN'} tone={h.indexConsistent ? 'green' : 'red'} hint="id → array index" />
            <StatCard label="Comparisons" value={fmtNumber(h.stats.comparisons)} />
            <StatCard label="Swaps" value={fmtNumber(h.stats.swaps)} />
            <StatCard label="Ops (ins/ext/upd/del)" value={`${h.stats.inserts}/${h.stats.extracts}/${h.stats.updates}/${h.stats.deletes}`} />
          </div>

          <Card className="mt-5" title="Current highest-priority task (peekMax, O(1))">
            {h.highest ? (
              <div className="flex flex-wrap items-center gap-3 text-sm"><span className="text-lg font-bold text-navy-900">{h.highest.medicineName}</span>
                <Badge tone="blue">priority {fmtNumber(h.highest.priority, 2)}</Badge>{h.highest.emergency && <Badge tone="red">EMERGENCY - {h.highest.emergencyReason}</Badge>}</div>
            ) : <EmptyState title="The heap is empty" hint="No restock requests are open." />}
          </Card>

          <Card className="mt-5" title="Heap tree (blue = root / max, red = emergency override)">
            {h.size === 0 ? <EmptyState title="Nothing to draw" /> : <HeapTree nodes={h.array} highlightId={h.highest?.taskId} />}
          </Card>

          <Card className="mt-5" title="Backing array (level order) - index → task, with the id-to-index hash map" pad={false}>
            <div className="flex gap-2 overflow-x-auto p-4">
              {h.array.length === 0 && <span className="text-sm text-slate-400">[]</span>}
              {h.array.map((n) => (
                <div key={n.task.taskId} className={cx('min-w-[92px] rounded-lg border px-2 py-1.5 text-center', n.task.emergency ? 'border-red-300 bg-red-50' : n.index === 0 ? 'border-blue-300 bg-blue-50' : 'border-slate-200 bg-white')}>
                  <div className="text-[10px] font-semibold text-slate-400">[{n.index}]</div>
                  <div className="text-sm font-bold tabular-nums text-navy-900">{fmtNumber(n.task.priority, 1)}</div>
                  <div className="truncate text-[11px] text-slate-600" title={n.task.medicineName}>{n.task.medicineName}</div>
                  <div className="text-[10px] text-slate-400">p:{n.parent} c:{[n.child1 ?? n.left, n.child2 ?? n.right, n.child3, n.child4].filter((c) => c !== undefined && c >= 0).join(',')}</div>
                </div>
              ))}
            </div>
          </Card>

          <Card className="mt-5" title="Operation log (real backend operations, newest first)" pad={false}>
            <DataTable rows={h.operations.slice(0, 40)} rowKey={(o) => String(o.seq)} empty={<EmptyState title="No operations yet" />}
              columns={[
                { header: '#', cell: (o) => o.seq },
                { header: 'Time', hideBelow: 'md', cell: (o) => new Date(o.at).toLocaleTimeString() },
                { header: 'Operation', cell: (o) => <span className={opTone(o.type)}>{o.type}</span> },
                { header: 'Medicine', cell: (o) => o.medicineName ?? '-' },
                { header: 'Priority', cell: (o) => <span className="tabular-nums">{o.priorityBefore !== undefined && o.priorityBefore !== null ? fmtNumber(o.priorityBefore, 1) : '·'} → {o.priorityAfter !== undefined && o.priorityAfter !== null ? fmtNumber(o.priorityAfter, 1) : '·'}</span> },
                { header: 'Size', hideBelow: 'md', cell: (o) => o.heapSizeAfter },
                { header: 'Detail', hideBelow: 'lg', cell: (o) => <span className="text-xs text-slate-500">{o.detail}</span> },
              ]} />
          </Card>
        </>
      )}
    </>
  )
}
