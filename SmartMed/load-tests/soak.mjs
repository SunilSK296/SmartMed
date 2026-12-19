#!/usr/bin/env node
// NFR-19 availability: probes the running system for a given time (default 8 hours) and reports availability.
//   node load-tests/soak.mjs --hours 8 --interval 5
// Every cycle: GET /actuator/health and an authenticated GET /dashboard/summary; once a minute a real consumption.
// Availability = successful probes / all probes. Target >= 99 %. Run it while the stack is up (docker compose / VS Code).
import { args, call, fmt, login, saveReport, stats } from './lib.mjs'

const o = args({ base: 'http://localhost:8081/api/v1', hours: 8, interval: 5 })
const root = o.base.replace(/\/api\/v\d+.*$/, '')               // http://host:port
const end = Date.now() + o.hours * 3600 * 1000
let token = await login(o.base, 'staff', 'Staff@12345')
let total = 0
let failed = 0
let relogins = 0
const lat = []
const failures = []
let lastWrite = 0
let n = 0

const probe = async (label, fn) => {
  total++
  const r = await fn()
  lat.push(r.ms)
  if (!(r.status >= 200 && r.status < 300)) {
    failed++
    failures.push(`${new Date().toISOString()} ${label} -> ${r.status} ${r.error ?? ''}`)
    if (r.status === 401) { try { token = await login(o.base, 'staff', 'Staff@12345'); relogins++ } catch { /* backend down */ } }
  }
}

const report = (final) => {
  const avail = total === 0 ? 0 : (100 * (total - failed)) / total
  const s = stats(lat)
  const text = [`SmartMed soak / availability ${final ? '(final)' : '(progress)'}  ${new Date().toISOString()}`,
    `duration ${fmt((Date.now() - (end - o.hours * 3600000)) / 3600000, 2)} h of ${o.hours} h   probes ${total}   failed ${failed}   re-logins ${relogins}`,
    `availability ${fmt(avail, 3)} %   (target >= 99 %)  ${avail >= 99 ? 'PASS' : 'FAIL'}`,
    `latency ms: avg ${fmt(s.avg)} p95 ${fmt(s.p95)} max ${fmt(s.max)}`, ...failures.slice(-20)].join('\n')
  saveReport('soak', text)
  return { avail, text }
}

console.log(`soaking ${o.base} for ${o.hours} h (probe every ${o.interval} s) - Ctrl+C prints the report`)
process.on('SIGINT', () => { const r = report(true); console.log('\n' + r.text); process.exit(r.avail >= 99 ? 0 : 1) })
while (Date.now() < end) {
  await probe('health', () => call(root, 'GET', '/actuator/health'))
  await probe('summary', () => call(o.base, 'GET', '/dashboard/summary', { token }))
  if (n++ % Math.max(1, Math.round(60 / o.interval)) === 0) {
    const meds = await call(o.base, 'GET', '/medicines?size=1&q=Paracetamol', { token })
    const id = meds.json?.content?.[0]?.id
    if (id) await probe('consume', () => call(o.base, 'POST', '/consumption', { token, body: { medicineId: id, quantity: 1, department: 'ICU' }, headers: { 'Idempotency-Key': `soak-${Date.now()}` } }))
  }
  if (Date.now() - lastWrite > 60000) { report(false); lastWrite = Date.now() }
  await new Promise((r) => setTimeout(r, o.interval * 1000))
}
const r = report(true)
console.log('\n' + r.text)
process.exit(r.avail >= 99 ? 0 : 1)
