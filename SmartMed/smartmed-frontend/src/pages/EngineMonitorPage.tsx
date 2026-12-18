import { useEffect, useState } from 'react'
import { EngineApi } from '../services/endpoints'
import { errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useRealtime } from '../hooks/useRealtime'
import { useToast } from '../components/Toast'
import { Badge, Button, Card, DataTable, EmptyState, ErrorState, Loading, PageHeader, StatCard, StatusBadge } from '../components/ui'
import type { DemoReport, OsMetrics } from '../types'
import { fmtNumber } from '../utils/format'

const SCENARIOS: { key: string; label: string; hint: string }[] = [
  { key: 'concurrent', label: 'Concurrent 30 + 40 + 50 of 100', hint: 'Three departments dispense Paracetamol at the same instant' },
  { key: 'duplicate', label: 'Duplicate event flood', hint: 'The same event id is sent by 10 clients' },
  { key: 'insufficient', label: 'Insufficient stock', hint: 'Request 150 when 100 are available' },
  { key: 'fefo', label: 'FEFO allocation', hint: 'Four batches incl. one expired; 80 units allocated' },
  { key: 'rollback', label: 'Transaction rollback', hint: 'Failure injected after the first batch was decremented' },
  { key: 'notification-retry', label: 'Notification retry', hint: 'Channel fails once, outbox retries (≈ 6 s)' },
]

export default function EngineMonitorPage() {
  const toast = useToast()
  const status = useFetch(() => EngineApi.status(), [])
  const os = useFetch(() => EngineApi.os(), [])
  const [live, setLive] = useState<OsMetrics>()
  const [stamp, setStamp] = useState(Date.now())
  const [now, setNow] = useState(Date.now())
  const [running, setRunning] = useState('')
  const [report, setReport] = useState<DemoReport>()

  useRealtime(['engine-metrics'], (m) => { setLive((m.payload as { os: OsMetrics }).os); setStamp(Date.now()) })
  useEffect(() => { if (os.data) { setLive(os.data); setStamp(Date.now()) } }, [os.data])
  useEffect(() => {
    // NFR-20: metrics refreshed within 5 s - poll as a fallback if the WebSocket is not delivering
    const poll = window.setInterval(() => { os.reload(); status.reload() }, 4000)
    const tick = window.setInterval(() => setNow(Date.now()), 1000)
    return () => { window.clearInterval(poll); window.clearInterval(tick) }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const run = async (key: string) => {
    setRunning(key); setReport(undefined)
    try { const r = await EngineApi.demo(key); setReport(r); r.passed ? toast.success('Scenario passed') : toast.warning('Scenario finished - check the observations'); os.reload(); status.reload() } catch (e) { toast.error(errorMessage(e)) } finally { setRunning('') }
  }

  const m = live
  return (
    <>
      <PageHeader title="Engine monitoring" subtitle={`E1 OS · E2 DAA · E3 Database · E4 Web - metrics updated ${Math.max(0, Math.round((now - stamp) / 1000))} s ago`} actions={<Button variant="secondary" onClick={() => { os.reload(); status.reload() }}>Refresh</Button>} />
      {status.loading && !status.data ? <Loading /> : status.error ? <ErrorState message={status.error} onRetry={status.reload} /> : (
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-4">
          {status.data?.engines.map((e) => (
            <Card key={e.id} title={<span>{e.id} - {e.name}</span>} actions={<StatusBadge value={e.status} />}>
              <p className="mb-2 text-xs text-slate-400">{e.subject}</p>
              <dl className="space-y-0.5 text-xs">
                {Object.entries(e.details).filter(([, v]) => typeof v !== 'object').map(([k, v]) => <div key={k} className="flex justify-between gap-2"><dt className="text-slate-500">{k}</dt><dd className="truncate font-medium tabular-nums text-slate-800">{typeof v === 'number' ? fmtNumber(v, Number.isInteger(v) ? 0 : 1) : String(v)}</dd></div>)}
              </dl>
            </Card>
          ))}
        </div>
      )}

      <h2 className="mb-2 mt-6 text-sm font-semibold uppercase tracking-wide text-slate-500">E1 - Concurrency &amp; stock engine</h2>
      {!m ? <Loading /> : (
        <>
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4 xl:grid-cols-6">
            <StatCard label="Workers active" value={`${m.activeWorkers} / ${m.workerCount}`} tone={m.running ? 'green' : 'red'} />
            <StatCard label="Queue length" value={`${m.queueLength}`} hint={`capacity ${fmtNumber(m.queueCapacity)}`} tone={m.queueLength > m.queueCapacity * 0.8 ? 'red' : 'slate'} />
            <StatCard label="Processing" value={m.processing} />
            <StatCard label="Completed" value={fmtNumber(m.completed)} tone="green" />
            <StatCard label="Failed" value={fmtNumber(m.failed)} tone={m.failed ? 'amber' : 'slate'} hint={`${m.retried} retried`} />
            <StatCard label="Duplicates rejected" value={fmtNumber(m.duplicatesRejected)} />
            <StatCard label="Avg latency" value={`${fmtNumber(m.avgLatencyMs, 1)} ms`} tone={m.avgLatencyMs > 1000 ? 'red' : 'green'} hint="target < 1000 ms" />
            <StatCard label="p95 / max" value={`${fmtNumber(m.p95LatencyMs, 0)} / ${m.maxLatencyMs} ms`} />
            <StatCard label="Throughput" value={`${fmtNumber(m.throughputPerSec, 1)}/s`} />
            <StatCard label="Lock contention" value={`${fmtNumber(m.lockContentions)}`} hint={`of ${fmtNumber(m.lockAcquisitions)} acquisitions`} />
            <StatCard label="Active locks" value={m.activeLocks} hint={`${m.lockTimeouts} timeouts`} />
            <StatCard label="Recovered / rejected" value={`${m.recovered} / ${m.queueRejected}`} hint="restart recovery / queue full" />
            {m.mode && <StatCard label="Mode & batch" value={m.mode === 'SINGLE_WRITER' ? `SW (K=${m.batchSize ?? 16})` : 'Lock baseline'} hint={m.groupCommits !== undefined ? `${fmtNumber(m.groupCommits)} group commits · avg ${(m.avgBatchSize ?? 0).toFixed(1)}` : undefined} />}
          </div>
          {m.partitions && m.partitions.length > 0 && (
            <Card className="mt-4" title="Partition status (hash-sharded single writers)" pad={false}>
              <DataTable rows={m.partitions} rowKey={(p) => String(p.partition)} empty={<EmptyState title="No partitions" />}
                columns={[
                  { header: 'Partition', cell: (p) => `P${p.partition}` },
                  { header: 'State', cell: (p) => <Badge tone={p.halted ? 'red' : 'green'}>{p.halted ? 'HALTED' : 'HEALTHY'}</Badge> },
                  { header: 'Queue', cell: (p) => fmtNumber(p.queueLength) },
                  { header: 'Processed', cell: (p) => fmtNumber(p.processed) },
                  { header: 'Failed', cell: (p) => fmtNumber(p.failed) },
                  { header: 'Batches', hideBelow: 'md', cell: (p) => fmtNumber(p.batches) },
                  { header: 'Restarts', hideBelow: 'md', cell: (p) => p.restarts },
                ]} />
            </Card>
          )}
          <div className="mt-4 grid gap-5 lg:grid-cols-2">
            <Card title="Worker threads" pad={false}>
              <DataTable rows={m.workers} rowKey={(w) => w.name} empty={<EmptyState title="No workers" />}
                columns={[{ header: 'Thread', cell: (w) => <span className="font-mono text-xs">{w.name.replace('smartmed-stock-', '')}</span> }, { header: 'State', cell: (w) => <Badge tone={w.state === 'PROCESSING' ? 'blue' : 'slate'}>{w.state}</Badge> },
                  { header: 'Processed', cell: (w) => w.processed }, { header: 'Failed', cell: (w) => w.failed }, { header: 'Current event', hideBelow: 'lg', cell: (w) => <span className="font-mono text-[11px] text-slate-500">{w.currentEventId ?? '-'}</span> }]} />
            </Card>
            <Card title="Recent events" pad={false}>
              <DataTable rows={m.recent.slice(0, 10)} rowKey={(e) => e.eventId} empty={<EmptyState title="No events processed yet" />}
                columns={[{ header: 'Type', cell: (e) => e.type }, { header: 'Status', cell: (e) => <StatusBadge value={e.status} /> }, { header: 'Qty', cell: (e) => e.quantityRequested }, { header: 'Latency', cell: (e) => `${e.latencyMs} ms` }, { header: 'Attempts', hideBelow: 'md', cell: (e) => e.attempts }, { header: 'Error', hideBelow: 'lg', cell: (e) => e.errorCode ?? '' }]} />
            </Card>
          </div>
        </>
      )}

      <h2 className="mb-2 mt-6 text-sm font-semibold uppercase tracking-wide text-slate-500">Live demonstrations (run on the clearly labelled DEMO medicine)</h2>
      <Card>
        <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
          {SCENARIOS.map((s) => (
            <button key={s.key} disabled={!!running} onClick={() => void run(s.key)} className="rounded-lg border border-slate-200 p-3 text-left transition hover:border-navy-400 hover:bg-navy-50 disabled:opacity-50">
              <div className="flex items-center justify-between text-sm font-semibold text-navy-900">{s.label}{running === s.key && <span className="text-xs font-normal text-slate-500">running...</span>}</div>
              <div className="mt-0.5 text-xs text-slate-500">{s.hint}</div>
            </button>
          ))}
        </div>
        {report && (
          <div className="mt-5 border-t border-slate-100 pt-4">
            <div className="mb-2 flex items-center gap-2"><h3 className="font-semibold text-navy-900">{report.scenario}</h3><Badge tone={report.passed ? 'green' : 'red'}>{report.passed ? 'PASSED' : 'CHECK RESULT'}</Badge></div>
            <p className="mb-3 text-sm text-slate-600">{report.description}</p>
            <p className="mb-2 text-sm">Stock before: <b>{report.initialStock}</b> → after: <b>{report.finalStock}</b></p>
            <DataTable rows={report.events} rowKey={(e) => e.label + e.worker + e.latencyMs} empty={<span />}
              columns={[{ header: 'Request', cell: (e) => e.label }, { header: 'Submit', cell: (e) => e.submit }, { header: 'Result', cell: (e) => <StatusBadge value={e.status} /> }, { header: 'Error', cell: (e) => e.errorCode ?? '' }, { header: 'Worker', hideBelow: 'md', cell: (e) => <span className="font-mono text-[11px]">{e.worker?.replace('smartmed-stock-', '') ?? '-'}</span> }, { header: 'Latency', cell: (e) => `${e.latencyMs} ms` }, { header: 'Allocation', hideBelow: 'lg', cell: (e) => e.allocations.join(', ') }]} />
            <dl className="mt-3 grid gap-x-8 gap-y-1 text-sm sm:grid-cols-2">
              {Object.entries(report.observations).map(([k, v]) => <div key={k} className="flex justify-between gap-3 border-b border-slate-50 py-0.5"><dt className="text-slate-500">{k}</dt><dd className="text-right font-medium text-slate-800">{Array.isArray(v) ? v.join(', ') : String(v)}</dd></div>)}
            </dl>
          </div>
        )}
      </Card>
    </>
  )
}
