import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { AuthApi } from '../../services/endpoints'
import { setUnauthorizedHandler, tokenStore } from '../../services/api'
import { socket } from '../../services/socket'
import type { Role, User } from '../../types'

interface AuthState { user: User | null; loading: boolean; login: (u: string, p: string) => Promise<void>; logout: () => Promise<void>; setUser: (u: User) => void; hasRole: (...r: Role[]) => boolean }
const Ctx = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null)
  const [loading, setLoading] = useState(true)

  const clear = useCallback(() => { tokenStore.clear(); socket.disconnect(); setUser(null) }, [])

  useEffect(() => {
    setUnauthorizedHandler(clear)
    if (!tokenStore.get()) { setLoading(false); return }
    AuthApi.me().then((u) => { setUser(u); socket.connect() }).catch(clear).finally(() => setLoading(false))
  }, [clear])

  const login = useCallback(async (username: string, password: string) => {
    const r = await AuthApi.login(username, password)
    tokenStore.set(r.token)
    setUser(r.user)
    socket.connect()
  }, [])

  const logout = useCallback(async () => {
    try { await AuthApi.logout() } catch { /* token may already be invalid */ }
    clear()
  }, [clear])

  const value = useMemo<AuthState>(() => ({ user, loading, login, logout, setUser, hasRole: (...r) => !!user && r.includes(user.role) }), [user, loading, login, logout])
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>
}

export function useAuth(): AuthState {
  const c = useContext(Ctx)
  if (!c) throw new Error('useAuth must be used inside AuthProvider')
  return c
}
