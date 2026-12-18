#!/usr/bin/env node
// NFR-13: API response time with >= 10,000 medicine and batch records. Load the data first:
//   mongosh smartmed --file database/scripts/bulk-data.js
//   node load-tests/api-latency.mjs --rounds 20
import { args, call, fmt, login, saveReport, stats } from './lib.mjs'

const o = args({ base: 'http://localhost:8081/api/v1', rounds: 20, limitMs: 2000 })
const manager = await login(o.base, 'manager', 'Manager@12345')
const staff = await login(o.base, 'staff', 'Staff@12345')

const count = (await call(o.base, 'GET', '/medicines?size=1&active=true', { token: manager })).json?.totalElements ?? 0
const batches = (await call(o.base, 'GET', '/batches?size=1&status=ACTIVE', { token: manager })).json?.totalElements ?? 0
console.log(`dataset: ${count} active medicines, ${batches} active batches`)

const probes = [
  ['GET /medicines (page 1)', staff, '/medicines?page=0&size=20&sort=name,asc'],
  ['GET /medicines (deep page 400)', staff, '/medicines?page=400&size=20&sort=name,asc'],
  ['GET /medicines?q=Bulk Medicine 99 (search)', staff, '/medicines?q=Bulk%20Medicine%2099&size=20'],
  ['GET /medicines?stockStatus=LOW', staff, '/medicines?stockStatus=LOW&size=20'],
  ['GET /batches?status=ACTIVE', staff, '/batches?status=ACTIVE&size=20'],
  ['GET /batches?expiringWithinDays=30', staff, '/batches?expiringWithinDays=30&size=20'],
  ['GET /dashboard/summary', manager, '/dashboard/summary'],
  ['GET /dashboard/analytics', manager, '/dashboard/analytics?days=30'],
  ['GET /dashboard/stock-alerts', staff, '/dashboard/stock-alerts?size=50'],
  ['GET /restock/tasks/priority', manager, '/restock/tasks/priority'],
  ['GET /reports/stock (all medicines)', manager, '/reports/stock'],
  ['GET /reports/stock?format=pdf', manager, '/reports/stock?format=pdf'],
]
const rows = []
let allOk = true
for (const [name, token, path] of probes) {
  const ms = []
  let bad = 0
  for (let i = 0; i < o.rounds; i++) {
    const r = await call(o.base, 'GET', path, { token })
    ms.push(r.ms)
    if (r.status !== 200) bad++
  }
  const s = stats(ms)
  const pass = bad === 0 && s.p95 < o.limitMs
  allOk &&= pass
  rows.push(`${pass ? 'PASS' : 'FAIL'}  ${name.padEnd(46)} avg ${fmt(s.avg).padStart(8)}  p95 ${fmt(s.p95).padStart(8)}  max ${fmt(s.max).padStart(8)} ms${bad ? `  (${bad} non-200)` : ''}`)
}
const text = [`SmartMed API latency  ${new Date().toISOString()}`, `dataset: ${count} medicines, ${batches} active batches; limit: p95 < ${o.limitMs} ms; rounds per endpoint: ${o.rounds}`, '', ...rows].join('\n')
console.log('\n' + text)
saveReport('api-latency', text)
process.exit(allOk && count >= 10000 ? 0 : count >= 10000 ? 1 : 2)   // exit 2: dataset smaller than 10,000
