#!/usr/bin/env node
// HTTP load test of the stock engine through the real REST API and MongoDB.
//   node load-tests/http-load.mjs --events 10000 --concurrency 100
// Measures: success rate (NFR-14 >= 99.5 %), average latency (NFR-01 < 1 s), simultaneous requests (NFR-02 >= 100),
// stock conservation (NFR-03/04: nothing lost, duplicated or negative). Every request carries an Idempotency-Key; every
// 50th request is sent twice to prove duplicate rejection under load.
import { args, call, fmt, login, pool, saveReport, stats } from './lib.mjs'

const o = args({ base: 'http://localhost:8081/api/v1', events: 10000, concurrency: 100, units: 1 })
const t0 = Date.now()
console.log(`SmartMed HTTP load test -> ${o.base}  events=${o.events} concurrency=${o.concurrency}`)

const manager = await login(o.base, 'manager', 'Manager@12345')
const inventory = await login(o.base, 'inventory', 'Inventory@12345')
const staff = await login(o.base, 'staff', 'Staff@12345')

// dedicated medicine with plenty of stock so that business failures cannot distort the success rate
const code = `LOAD-${t0}`
const created = await call(o.base, 'POST', '/medicines', { token: manager, body: { code, name: `Load test ${t0}`, reorderLevel: 10, criticalLevel: 5, criticality: 'LOW', unitCost: 1 } })
if (created.status !== 201) throw new Error(`cannot create load-test medicine: ${created.status} ${JSON.stringify(created.json)}`)
const medicineId = created.json.id
const initial = o.events * o.units * 2
const batch = await call(o.base, 'POST', '/batches', { token: inventory, body: { medicineId, batchNumber: `LOAD-B1`, quantity: initial, expiryDate: new Date(Date.now() + 400 * 86400000).toISOString().slice(0, 10) } })
if (batch.status !== 201) throw new Error(`cannot create batch: ${batch.status} ${JSON.stringify(batch.json)}`)
console.log(`created ${code} with ${initial} units`)

const departments = ['Emergency', 'ICU', 'Surgery', 'Pediatrics', 'General Ward', 'Oncology', 'Outpatient']
const latencies = []
const byStatus = {}
let applied = 0
let duplicatesSent = 0
let duplicatesRejected = 0
let inflight = 0
let maxInflight = 0

const started = performance.now()
await pool(o.events, o.concurrency, async (i) => {
  const key = `${code}-${i}`
  const body = { medicineId, quantity: o.units, department: departments[i % departments.length] }
  inflight++; maxInflight = Math.max(maxInflight, inflight)
  const r = await call(o.base, 'POST', '/consumption', { token: staff, body, headers: { 'Idempotency-Key': key } })
  inflight--
  latencies.push(r.ms)
  byStatus[r.status] = (byStatus[r.status] ?? 0) + 1
  if (r.status === 201) applied += o.units
  if (i % 50 === 0 && (r.status === 201 || r.status === 200)) {
    duplicatesSent++
    const d = await call(o.base, 'POST', '/consumption', { token: staff, body, headers: { 'Idempotency-Key': key } })
    if (d.status === 200 && d.json?.duplicate === true) duplicatesRejected++
  }
})
const seconds = (performance.now() - started) / 1000

const final = await call(o.base, 'GET', `/medicines/${medicineId}`, { token: staff })
const finalStock = final.json?.totalQuantity
const ok = (byStatus[201] ?? 0) + (byStatus[200] ?? 0)
const successRate = (100 * ok) / o.events
const s = stats(latencies)
const conserved = finalStock === initial - applied
const metrics = (await call(o.base, 'GET', '/engines/os/metrics', { token: manager })).json

const checks = [
  ['NFR-14 success rate >= 99.5 %', successRate >= 99.5, `${fmt(successRate, 2)} %`],
  ['NFR-01 average latency < 1000 ms', s.avg < 1000, `${fmt(s.avg)} ms`],
  ['NFR-02 >= 100 simultaneous requests', maxInflight >= Math.min(100, o.concurrency) && o.concurrency >= 100, `max in flight ${maxInflight}`],
  ['NFR-03 no lost / duplicated update (conservation)', conserved, `expected ${initial - applied}, actual ${finalStock}`],
  ['NFR-04 no negative stock', finalStock >= 0, `${finalStock}`],
  ['Duplicate requests rejected', duplicatesRejected === duplicatesSent, `${duplicatesRejected}/${duplicatesSent}`],
]
const text = [
  `SmartMed HTTP load test  ${new Date().toISOString()}`,
  `target: ${o.base}   events: ${o.events}   concurrency: ${o.concurrency}   wall-clock: ${fmt(seconds)} s   throughput: ${fmt(o.events / seconds, 0)} req/s`,
  `HTTP status counts: ${JSON.stringify(byStatus)}`,
  `latency ms: avg ${fmt(s.avg)}  p50 ${fmt(s.p50)}  p95 ${fmt(s.p95)}  p99 ${fmt(s.p99)}  max ${fmt(s.max)}`,
  metrics ? `engine: completed ${metrics.completed}, failed ${metrics.failed}, duplicates rejected ${metrics.duplicatesRejected}, avg ${fmt(metrics.avgLatencyMs)} ms, p95 ${fmt(metrics.p95LatencyMs)} ms, lock contentions ${metrics.lockContentions}` : 'engine metrics unavailable',
  '',
  ...checks.map(([n, pass, v]) => `${pass ? 'PASS' : 'FAIL'}  ${n}  (${v})`),
].join('\n')
console.log('\n' + text)
saveReport('http-load', text, { options: o, byStatus, latency: s, throughput: o.events / seconds, checks: checks.map(([n, pass, v]) => ({ n, pass, v })) })
process.exit(checks.every((c) => c[1]) ? 0 : 1)
