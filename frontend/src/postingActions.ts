import { useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { markProcessing } from './processing'

type Posting = components['schemas']['InboxPosting']

export type Notice = { tone: 'ok' | 'warn' | 'error'; text: string }

/**
 * Dismiss and Restore, posted to the pipeline (the inbox only reads). Each reports what happened as a notice and
 * then calls `refresh`: after a 409 too, since the posting changed since the page loaded.
 */
export function usePostingActions(refresh: () => void) {
  const [notice, setNotice] = useState<Notice | null>(null)
  // Every posting with a request in flight; one finishing never re-enables another's button.
  const [busy, setBusy] = useState<ReadonlySet<string>>(() => new Set())

  function start(id: string) {
    setBusy((current) => new Set(current).add(id))
  }

  function finish(id: string) {
    setBusy((current) => {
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
      if (status === 204) setNotice({ tone: 'ok', text: `Dismissed “${posting.title}”.` })
      else if (status === 409)
        setNotice({ tone: 'warn', text: `“${posting.title}” changed since the page loaded; refreshed.` })
      else setNotice({ tone: 'error', text: `Could not dismiss “${posting.title}” (HTTP ${status}).` })
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not dismiss “${posting.title}”: ${String(err)}` })
    } finally {
      finish(posting.id)
      refresh()
    }
  }

  async function restore(posting: Posting) {
    start(posting.id)
    try {
      const result = await api.POST('/api/postings/{id}/restore', { params: { path: { id: posting.id } } })
      const status = result.response.status
      if (status === 202) {
        if (result.data?.id) markProcessing(posting.id)
        setNotice({ tone: 'ok', text: `Restored “${posting.title}”; it will be scored in a Run.` })
      }
      else if (status === 409)
        setNotice({ tone: 'warn', text: `“${posting.title}” is no longer dropped; refreshed.` })
      else setNotice({ tone: 'error', text: `Could not restore “${posting.title}” (HTTP ${status}).` })
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not restore “${posting.title}”: ${String(err)}` })
    } finally {
      finish(posting.id)
      refresh()
    }
  }

  return { notice, busy, dismiss, restore }
}
