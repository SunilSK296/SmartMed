// Shared helpers for the SmartMed load / availability tests (Node 18+, no dependencies).
import { mkdirSync, writeFileSync } from 'node:fs'
import { performance } from 'node:perf_hooks'

export function args(defaults) {
  const out = { ...defaults }
  const a = process.argv.slice(2)
  for (let i = 0; i < a.length; i++) {
    if (a[i].startsWith('--')) {
      const k = a[i].slice(2)
      const v = a[i + 1] && !a[i + 1].startsWith('--') ? a[++i] : 'true'
      out[k] = typeof defaults[k] === 'number' ? Number(v) : v
    }
  }
  return out
}

export async function call(base, method, path, { token, body, headers } = {}) {
  const t0 = performance.now()
  try {
    const res = await fetch(base + path, {
      method,
      headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}), ...(headers ?? {}) },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
    const text = await res.text()
    let json
    try { json = text ? JSON.parse(text) : undefined } catch { /* not json */ }
    return { status: res.status, json, ms: performance.now() - t0 }
  } catch (e) {
    return { status: 0, error: String(e), ms: performance.now() - t0 }
  }
}

export async function login(base, username, password) {
  const r = await call(base, 'POST', '/auth/login', { body: { username, password } })
  if (r.status !== 200) throw new Error(`login ${username} failed: ${r.status} ${JSON.stringify(r.json ?? r.error)}`)
  return r.json.token
}

export const percentile = (sorted, p) => (sorted.length === 0 ? 0 : sorted[Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1)])

export function stats(values) {
  const s = [...values].sort((a, b) => a - b)
  const avg = s.reduce((x, y) => x + y, 0) / (s.length || 1)
  return { count: s.length, avg, p50: percentile(s, 50), p95: percentile(s, 95), p99: percentile(s, 99), max: s[s.length - 1] ?? 0 }
}

export const fmt = (n, d = 1) => Number(n).toFixed(d)

export function saveReport(name, text, json) {
  mkdirSync(new URL('./results/', import.meta.url), { recursive: true })
  writeFileSync(new URL(`./results/${name}.txt`, import.meta.url), text)
  if (json) writeFileSync(new URL(`./results/${name}.json`, import.meta.url), JSON.stringify(json, null, 2))
}

/** Runs `total` jobs with at most `concurrency` in flight. */
export async function pool(total, concurrency, job) {
  let next = 0
  const workers = Array.from({ length: Math.min(concurrency, total) }, async () => {
    while (true) {
      const i = next++
      if (i >= total) return
      await job(i)
    }
  })
  await Promise.all(workers)
}
