import { useCallback, useEffect, useRef, useState } from 'react'
import { errorMessage } from '../services/api'

export interface FetchState<T> { data: T | undefined; loading: boolean; error: string | undefined; reload: () => void; setData: (d: T) => void }

/** Loads data when the dependencies change; ignores responses of stale requests; exposes reload(). */
export function useFetch<T>(loader: () => Promise<T>, deps: unknown[] = []): FetchState<T> {
  const [data, setData] = useState<T>()
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string>()
  const seq = useRef(0)
  const loaderRef = useRef(loader)
  loaderRef.current = loader

  const run = useCallback(() => {
    const id = ++seq.current
    setLoading(true)
    loaderRef.current()
      .then((d) => { if (id === seq.current) { setData(d); setError(undefined) } })
      .catch((e) => { if (id === seq.current) setError(errorMessage(e)) })
      .finally(() => { if (id === seq.current) setLoading(false) })
  }, [])

  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(run, deps)
  return { data, loading, error, reload: run, setData }
}
