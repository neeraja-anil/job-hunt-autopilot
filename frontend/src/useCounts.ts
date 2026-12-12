import { createContext, useContext, useEffect, useState } from 'react'
import { api } from './api/client'
import { terminalStatus } from './format'

/** The sidebar's counts; a count that has not loaded, or failed to, is undefined and simply not shown. */
export type Counts = { today?: number; week?: number; tracker?: number; reply?: number }

/** Qualifying postings in a morning view (today or the last 7 days). */
async function postings(view: 'today' | 'week'): Promise<number | undefined> {
  const result = await api.GET('/api/inbox/postings', { params: { query: { view } } })
  return result.data?.postings.length
}

/** Open applications (status not terminal), or with `reply` every application in Got reply. */
async function applications(reply: boolean): Promise<number | undefined> {
  const result = await api.GET('/api/tracking/applications', { params: { query: { reply: reply || undefined } } })
  if (!result.data) return undefined
  const list = result.data.applications
  return reply ? list.length : list.filter((application) => !terminalStatus(application.status)).length
}

/**
 * Loads the sidebar counts (CAP-16): Today and Last 7 days count the inbox's qualifying postings, Tracker the open
 * applications, Got reply the replied ones. Reloads whenever `reloadKey` changes (every route change and nav click,
 * and every saved posting action through {@link RefreshCountsContext}),
 * keeping the previous counts until the new ones arrive; each count loads on its own, so one failing hides only
 * itself.
 */
export function useCounts(reloadKey: unknown): Counts {
  const [counts, setCounts] = useState<Counts>({})

  useEffect(() => {
    let cancelled = false
    function settle(key: keyof Counts, load: () => Promise<number | undefined>) {
      void load()
        .catch(() => undefined)
        .then((value) => {
          if (!cancelled) setCounts((current) => ({ ...current, [key]: value }))
        })
    }
    settle('today', () => postings('today'))
    settle('week', () => postings('week'))
    settle('tracker', () => applications(false))
    settle('reply', () => applications(true))
    return () => {
      cancelled = true
    }
  }, [reloadKey])

  return counts
}

/**
 * Reloads the sidebar counts after an in-page change (a Track, Dismiss or Restore saved), which no route change
 * follows. Provided by the shell; outside it (a component rendered alone) it does nothing.
 */
export const RefreshCountsContext = createContext<() => void>(() => {})

/** The shell's counts reload, for actions that change what the counts count. */
export function useRefreshCounts(): () => void {
  return useContext(RefreshCountsContext)
}
