import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { problemText, safeHref } from './format'
import { markProcessing } from './processing'
import { useRefreshCounts } from './useCounts'

type Posting = components['schemas']['InboxPosting']

export type Notice = { tone: 'ok' | 'warn' | 'error'; text: string }

/** How long Track waits, offering Undo, before it marks the posting as applied. */
export const TRACK_DELAY_MS = 5000

/** The posting's first http(s) source URL, for Open job; null when it has none (a paste of text only). */
export function jobHref(posting: Posting): string | null {
  for (const credit of posting.credits) {
    const href = safeHref(credit.sourceUrl)
    if (href) return href
  }
  return null
}

/**
 * Track, Dismiss and Restore, posted to the tracker and the pipeline (the inbox only reads). Each reports what
 * happened as a notice and then calls `refresh`: after a 409 too, since the posting changed since the page loaded.
 * A saved action, or a 409, also reloads the sidebar counts.
 *
 * Track is deferred (CAP-17): it waits {@link TRACK_DELAY_MS}, while `tracking` holds the posting and `undoTrack`
 * cancels it with nothing written, and only then posts. A waiting Track is posted at once, with `keepalive`, when the
 * view is left (unmount) or the page is closed (`pagehide`); its answer then only reloads the counts.
 */
export function usePostingActions(refresh: () => void) {
  const refreshCounts = useRefreshCounts()
  const [notice, setNotice] = useState<Notice | null>(null)
  // Every posting with a request in flight; one finishing never re-enables another's button.
  const [busy, setBusy] = useState<ReadonlySet<string>>(() => new Set())
  // Every posting whose Track is waiting out its Undo window.
  const [tracking, setTracking] = useState<ReadonlySet<string>>(() => new Set())
  const pending = useRef(new Map<string, { posting: Posting; timer: number }>())
  const mounted = useRef(false)
  // The latest callbacks, for a Track posted by its timer or on unmount after they changed.
  const latest = useRef({ refresh, refreshCounts })
  useEffect(() => {
    latest.current = { refresh, refreshCounts }
  })

  function report(next: Notice) {
    if (mounted.current) setNotice(next)
  }

  function start(id: string) {
    if (mounted.current) setBusy((current) => new Set(current).add(id))
  }

  function finish(id: string) {
    if (!mounted.current) return
    setBusy((current) => {
      const next = new Set(current)
      next.delete(id)
      return next
    })
    latest.current.refresh()
  }

  function withoutTracking(id: string) {
    if (!mounted.current) return
    setTracking((current) => {
      const next = new Set(current)
      next.delete(id)
      return next
    })
  }

  async function dismiss(posting: Posting) {
    start(posting.id)
    try {
      const result = await api.POST('/api/postings/{id}/dismiss', {
        params: { path: { id: posting.id } },
        body: { seen: posting.stage },
      })
      const status = result.response.status
      if (status === 204) report({ tone: 'ok', text: `Dismissed “${posting.title}”.` })
      else if (status === 409)
        report({ tone: 'warn', text: `“${posting.title}” changed since the page loaded; refreshed.` })
      else report({ tone: 'error', text: `Could not dismiss “${posting.title}” (HTTP ${status}).` })
      if (status === 204 || status === 409) latest.current.refreshCounts()
    } catch (err: unknown) {
      report({ tone: 'error', text: `Could not dismiss “${posting.title}”: ${String(err)}` })
    } finally {
      finish(posting.id)
    }
  }

  async function restore(posting: Posting) {
    start(posting.id)
    try {
      const result = await api.POST('/api/postings/{id}/restore', { params: { path: { id: posting.id } } })
      const status = result.response.status
      if (status === 202) {
        if (result.data?.id) markProcessing(posting.id)
        report({ tone: 'ok', text: `Restored “${posting.title}”; it will be scored in a Run.` })
      } else if (status === 409) report({ tone: 'warn', text: `“${posting.title}” is no longer dropped; refreshed.` })
      else report({ tone: 'error', text: `Could not restore “${posting.title}” (HTTP ${status}).` })
      if (status === 202 || status === 409) latest.current.refreshCounts()
    } catch (err: unknown) {
      report({ tone: 'error', text: `Could not restore “${posting.title}”: ${String(err)}` })
    } finally {
      finish(posting.id)
    }
  }

  /** Marks the posting as applied now, with the latest resume version (the tracker can change it). */
  async function saveTrack(posting: Posting) {
    start(posting.id)
    try {
      const result = await api.POST('/api/tracking/postings/{postingId}/applications', {
        params: { path: { postingId: posting.id } },
        keepalive: true,
      })
      const status = result.response.status
      if (result.data) {
        const resume = result.data.resume ? ` with resume “${result.data.resume.label}”` : ' with no resume recorded'
        report({ tone: 'ok', text: `Marked “${posting.title}” as applied${resume}; it is in the tracker.` })
      } else {
        report({
          tone: status === 409 ? 'warn' : 'error',
          text: `Could not mark “${posting.title}” as applied: ${problemText(result.error, status)}`,
        })
      }
      if (result.data || status === 409) latest.current.refreshCounts()
    } catch (err: unknown) {
      report({ tone: 'error', text: `Could not mark “${posting.title}” as applied: ${String(err)}` })
    } finally {
      finish(posting.id)
    }
  }

  /** Posts the waiting Track of `id` now, if there is one. */
  function flushTrack(id: string) {
    const waiting = pending.current.get(id)
    if (!waiting) return
    window.clearTimeout(waiting.timer)
    pending.current.delete(id)
    withoutTracking(id)
    void saveTrack(waiting.posting)
  }

  /** Track: marks the posting as applied after {@link TRACK_DELAY_MS}, unless undone before. */
  function track(posting: Posting) {
    if (pending.current.has(posting.id)) return
    const timer = window.setTimeout(() => flushTrack(posting.id), TRACK_DELAY_MS)
    pending.current.set(posting.id, { posting, timer })
    setTracking((current) => new Set(current).add(posting.id))
  }

  /** Cancels a waiting Track; nothing is written. */
  function undoTrack(posting: Posting) {
    const waiting = pending.current.get(posting.id)
    if (!waiting) return
    window.clearTimeout(waiting.timer)
    pending.current.delete(posting.id)
    withoutTracking(posting.id)
  }

  function flushAll() {
    for (const id of [...pending.current.keys()]) flushTrack(id)
  }

  // The flush reads only refs and setters, so the latest render's function is as good as the first's.
  const flushRef = useRef(flushAll)
  useEffect(() => {
    flushRef.current = flushAll
  })
  /** Posts every waiting Track now (the list is about to show other postings). Stable across renders. */
  const flushTracks = useCallback(() => flushRef.current(), [])

  useEffect(() => {
    mounted.current = true
    function onPageHide() {
      flushRef.current()
    }
    window.addEventListener('pagehide', onPageHide)
    return () => {
      window.removeEventListener('pagehide', onPageHide)
      mounted.current = false
      flushRef.current()
    }
  }, [])

  return { notice, busy, tracking, dismiss, restore, track, undoTrack, flushTracks }
}
