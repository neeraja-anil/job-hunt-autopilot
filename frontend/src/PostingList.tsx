import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components, paths } from './api/schema'
import { formatIst, qualifying } from './format'
import { type Notice, usePostingActions } from './postingActions'
import { PostingSummary } from './PostingSummary'

type Postings = components['schemas']['InboxPostings']
type Posting = components['schemas']['InboxPosting']
export type View = NonNullable<NonNullable<paths['/api/inbox/postings']['get']['parameters']['query']>['view']>

const VIEWS: Record<View, { heading: string; intro: string; empty: string }> = {
  today: {
    heading: 'Today',
    intro: 'Qualifying postings first seen in the last 24 hours, best score first.',
    empty: 'No qualifying postings first seen in the last 24 hours.',
  },
  week: {
    heading: 'Last 7 days',
    intro: 'Qualifying postings first seen in the last 7 days, best score first.',
    empty: 'No qualifying postings first seen in the last 7 days.',
  },
  below: {
    heading: 'Below threshold (last 7 days)',
    intro: 'Postings the scorer dropped for a low score. Restore one to qualify it anyway.',
    empty: 'No postings dropped below the threshold in the last 7 days.',
  },
  dismissed: {
    heading: 'Dismissed (last 7 days)',
    intro: 'Postings you dismissed. Restore one to bring it back.',
    empty: 'No postings dismissed in the last 7 days.',
  },
}

type State = { kind: 'loading' } | { kind: 'ready'; postings: Postings } | { kind: 'error'; message: string }

export function NoticeLine({ notice }: { notice: Notice | null }) {
  if (!notice) return null
  const className = notice.tone === 'ok' ? 'up' : notice.tone === 'warn' ? 'warn' : 'down'
  return (
    <p role={notice.tone === 'error' ? 'alert' : 'status'} className={className} data-testid="notice">
      {notice.text}
    </p>
  )
}

/** One morning-view list: Today, Last 7 days, Below threshold or Dismissed, with Dismiss or Restore per posting. */
export function PostingList({ view }: { view: View }) {
  const [state, setState] = useState<State>({ kind: 'loading' })
  const requested = useRef(0)

  // Only the latest request's answer is applied, so switching views quickly never shows another view's list.
  const load = useCallback(() => {
    const seq = ++requested.current
    api
      .GET('/api/inbox/postings', { params: { query: { view } } })
      .then((result) => {
        if (seq !== requested.current) return
        if (result.data) setState({ kind: 'ready', postings: result.data })
        else setState({ kind: 'error', message: `HTTP ${result.response.status}` })
      })
      .catch((err: unknown) => {
        if (seq === requested.current) setState({ kind: 'error', message: String(err) })
      })
  }, [view])

  // App keys this list by view, so another view mounts a fresh one starting at loading.
  useEffect(() => {
    load()
    function onVisibilityChange() {
      if (document.visibilityState === 'visible') load()
    }
    document.addEventListener('visibilitychange', onVisibilityChange)
    return () => document.removeEventListener('visibilitychange', onVisibilityChange)
  }, [load])

  const { notice, busy, dismiss, restore } = usePostingActions(load)
  const { heading, intro, empty } = VIEWS[view]

  return (
    <section aria-labelledby="postings-heading" className="postings">
      <h2 id="postings-heading">{heading}</h2>
      <p className="muted">{intro}</p>
      <NoticeLine notice={notice} />
      {state.kind === 'loading' && <p>Loading postings…</p>}
      {state.kind === 'error' && (
        <p role="alert" className="down">
          Postings unavailable: {state.message}
        </p>
      )}
      {state.kind === 'ready' && state.postings.postings.length === 0 && (
        <p className="empty" data-testid="empty">
          {empty}{' '}
          {view === 'today' &&
            (state.postings.lastRunStartedAt ? (
              <>
                The last run started{' '}
                <time dateTime={state.postings.lastRunStartedAt}>{formatIst(state.postings.lastRunStartedAt)}</time>.
              </>
            ) : (
              'No run yet.'
            ))}
        </p>
      )}
      {state.kind === 'ready' && state.postings.postings.length > 0 && (
        <ul className="posting-list">
          {state.postings.postings.map((posting) => (
            <li key={posting.id}>
              <PostingSummary posting={posting} linkTitle />
              <PostingActions
                posting={posting}
                busy={busy.has(posting.id)}
                onDismiss={() => void dismiss(posting)}
                onRestore={() => void restore(posting)}
              />
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

/** Dismiss for a qualifying posting, Restore for a dropped one, nothing otherwise. */
export function PostingActions({
  posting,
  busy,
  onDismiss,
  onRestore,
}: {
  posting: Posting
  busy: boolean
  onDismiss: () => void
  onRestore: () => void
}) {
  if (qualifying(posting.stage)) {
    return (
      <div className="posting-actions">
        <button
          type="button"
          onClick={onDismiss}
          disabled={busy}
          aria-label={`Dismiss ${posting.title} at ${posting.company}`}
        >
          Dismiss
        </button>
      </div>
    )
  }
  if (posting.stage === 'DROPPED') {
    return (
      <div className="posting-actions">
        <button
          type="button"
          onClick={onRestore}
          disabled={busy}
          aria-label={`Restore ${posting.title} at ${posting.company}`}
        >
          Restore
        </button>
      </div>
    )
  }
  return null
}
