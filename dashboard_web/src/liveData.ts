import { useEffect, useRef, useState } from 'react'
import { ApiError } from './api'

const REFRESH_MS = 25_000
const FOCUS_REFRESH_MS = 5_000
const MAX_RETRY_MS = 100_000
const REQUEST_TIMEOUT_MS = 15_000

type Feed<T> = { snapshot: T | null; updatedAt: Date | null; failed: boolean; denied: boolean }
export function useLiveData<T>(load: (signal: AbortSignal) => Promise<T>, expire: () => void, paused = false) {
  const [feed, setFeed] = useState<Feed<T>>({ snapshot: null, updatedAt: null, failed: false, denied: false })
  const [refreshing, setRefreshing] = useState(false)
  const manualRefresh = useRef(() => {})
  const stopCurrent = useRef(() => {})

  useEffect(() => {
    if (paused) {
      setRefreshing(false)
      return
    }
    let timer: number | undefined
    let request: AbortController | undefined
    let disposed = false
    let stopped = false
    let delay = REFRESH_MS
    let lastAttempt = -Infinity

    function schedule() {
      window.clearTimeout(timer)
      if (!stopped && document.visibilityState === 'visible') {
        timer = window.setTimeout(() => void refresh(), Math.max(0, delay - (performance.now() - lastAttempt)))
      }
    }

    async function refresh() {
      if (disposed || stopped || request || document.visibilityState !== 'visible') return
      window.clearTimeout(timer)
      const controller = new AbortController()
      request = controller
      lastAttempt = performance.now()
      setRefreshing(true)
      let timedOut = false
      const requestTimeout = window.setTimeout(() => {
        timedOut = true
        controller.abort()
      }, REQUEST_TIMEOUT_MS)
      try {
        const snapshot = await load(controller.signal)
        if (disposed || controller.signal.aborted) return
        delay = REFRESH_MS
        setFeed({ snapshot, updatedAt: new Date(), failed: false, denied: false })
      } catch (failure) {
        if (disposed || (controller.signal.aborted && !timedOut)) return
        if (failure instanceof ApiError && failure.status === 401) {
          stopped = true
          expire()
        } else if (failure instanceof ApiError && failure.status === 403) {
          stopped = true
          setFeed({ snapshot: null, updatedAt: null, failed: false, denied: true })
        } else {
          delay = Math.min(delay * 2, MAX_RETRY_MS)
          setFeed((previous) => ({ ...previous, failed: true }))
        }
      } finally {
        window.clearTimeout(requestTimeout)
        request = undefined
        if (!disposed) {
          setRefreshing(false)
          schedule()
        }
      }
    }

    function catchUp() {
      if (document.visibilityState !== 'visible') {
        window.clearTimeout(timer)
        request?.abort()
      } else if (performance.now() - lastAttempt >= (delay === REFRESH_MS ? FOCUS_REFRESH_MS : delay)) {
        void refresh()
      } else {
        schedule()
      }
    }

    manualRefresh.current = () => void refresh()
    stopCurrent.current = () => {
      stopped = true
      window.clearTimeout(timer)
      request?.abort()
    }
    document.addEventListener('visibilitychange', catchUp)
    window.addEventListener('focus', catchUp)
    void refresh()
    return () => {
      disposed = true
      window.clearTimeout(timer)
      request?.abort()
      manualRefresh.current = () => {}
      stopCurrent.current = () => {}
      document.removeEventListener('visibilitychange', catchUp)
      window.removeEventListener('focus', catchUp)
    }
  }, [load, paused, expire])

  return {
    ...feed,
    refreshing,
    refresh: () => manualRefresh.current(),
    abortRead: () => stopCurrent.current(),
    updateSnapshot: (snapshot: T) => setFeed({ snapshot, updatedAt: new Date(), failed: false, denied: false }),
  }
}
