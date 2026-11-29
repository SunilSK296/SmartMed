import axios, { AxiosError } from 'axios'
import type { ApiErrorBody } from '../types'

const TOKEN_KEY = 'smartmed.token'
const BASE = (import.meta.env.VITE_API_URL as string | undefined) ?? '/api/v1'

/** The JWT lives in sessionStorage: it disappears when the tab is closed and is never sent to other origins. */
export const tokenStore = {
  get: () => sessionStorage.getItem(TOKEN_KEY),
  set: (t: string) => sessionStorage.setItem(TOKEN_KEY, t),
  clear: () => sessionStorage.removeItem(TOKEN_KEY),
}

let onUnauthorized: (() => void) | null = null
export const setUnauthorizedHandler = (fn: () => void) => { onUnauthorized = fn }

export const api = axios.create({ baseURL: BASE, timeout: 30000 })

api.interceptors.request.use((cfg) => {
  const t = tokenStore.get()
  if (t) cfg.headers.Authorization = `Bearer ${t}`
  return cfg
})

api.interceptors.response.use(
  (r) => r,
  (err: AxiosError<ApiErrorBody>) => {
    const isLogin = err.config?.url?.includes('/auth/login')
    if (err.response?.status === 401 && !isLogin) onUnauthorized?.()
    return Promise.reject(err)
  },
)

/** Human readable message from any API failure. */
export function errorMessage(e: unknown): string {
  if (axios.isAxiosError<ApiErrorBody>(e)) {
    if (!e.response) return 'Cannot reach the server. Is the backend running?'
    const b = e.response.data
    if (b?.details?.length) return `${b.message}: ${b.details.join('; ')}`
    return b?.message ?? `Request failed (${e.response.status})`
  }
  return e instanceof Error ? e.message : 'Unexpected error'
}

export function errorCode(e: unknown): string | undefined {
  return axios.isAxiosError<ApiErrorBody>(e) ? e.response?.data?.code : undefined
}

/** Downloads a binary/text endpoint with the auth header and saves it (a plain <a href> would miss the token). */
export async function downloadFile(path: string, params: Record<string, unknown>, fallbackName: string) {
  const r = await api.get(path, { params, responseType: 'blob' })
  const cd = (r.headers['content-disposition'] as string | undefined) ?? ''
  const m = /filename="?([^";]+)"?/.exec(cd)
  const url = URL.createObjectURL(r.data as Blob)
  const a = document.createElement('a')
  a.href = url
  a.download = m?.[1] ?? fallbackName
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}
