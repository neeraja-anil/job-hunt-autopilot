import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components, paths } from './api/schema'
import { formatIst, qualifying } from './format'
import { jobHref, type Notice, usePostingActions } from './postingActions'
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

/**
 * One morning-view list: Today, Last 7 days, Below threshold or Dismissed, with each posting's quick actions (Open job,
 * Track and Dismiss, or Restore).
 */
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

  const actions = usePostingActions(load)
  const { notice } = actions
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
              <PostingActions posting={posting} actions={actions} />
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export type PostingActionsState = ReturnType<typeof usePostingActions>

/**
 * A posting's quick actions (CAP-17): Open job (its first http(s) source URL, in a new tab) when it has one; Track and
 * Dismiss for a qualifying posting, Track only when `trackable` (not on one with an application); Restore for a
 * dropped one. While a Track waits out its Undo window, it reads "Marking as applied… Undo" and Dismiss is disabled.
 * Focus follows the swap: clicking Track moves it to Undo, and Undo moves it back to Track, so it never falls to the
 * page.
 */
export function PostingActions({
  posting,
  actions,
  trackable = true,
}: {
  posting: Posting
  actions: PostingActionsState
  trackable?: boolean
}) {
  const href = jobHref(posting)
  const busy = actions.busy.has(posting.id)
  const waiting = actions.tracking.has(posting.id)
  const job = `${posting.title} at ${posting.company}`
  const trackButton = useRef<HTMLButtonElement>(null)
  const undoButton = useRef<HTMLButtonElement>(null)
  // The button to focus once the swap the user just made has rendered.
  const focusNext = useRef<'undo' | 'track' | null>(null)
  useEffect(() => {
    const target =
      focusNext.current === 'undo' && waiting ? undoButton : focusNext.current === 'track' && !waiting ? trackButton : null
    if (!target) return
    focusNext.current = null
    target.current?.focus()
  }, [waiting])
  const open = qualifying(posting.stage)
  const dropped = posting.stage === 'DROPPED'
  if (!href && !open && !dropped) return null
  return (
    <div className="posting-actions">
      {href && (
        <a className="open-job" href={href} target="_blank" rel="noopener noreferrer" aria-label={`Open job ${job}`}>
          Open job
        </a>
      )}
      {open &&
        trackable &&
        (waiting ? (
          <span className="tracking" data-testid="tracking">
            <span role="status">Marking as applied…</span>{' '}
            <button
              ref={undoButton}
              type="button"
              onClick={() => {
                focusNext.current = 'track'
                actions.undoTrack(posting)
              }}
              aria-label={`Undo tracking ${job}`}
            >
              Undo
            </button>
          </span>
        ) : (
          <button
            ref={trackButton}
            type="button"
            onClick={() => {
              focusNext.current = 'undo'
              actions.track(posting)
            }}
            disabled={busy}
            aria-label={`Track ${job}`}
          >
            Track
          </button>
        ))}
      {open && (
        <button
          type="button"
          onClick={() => void actions.dismiss(posting)}
          disabled={busy || waiting}
          aria-label={`Dismiss ${job}`}
        >
          Dismiss
        </button>
      )}
      {dropped && (
        <button type="button" onClick={() => void actions.restore(posting)} disabled={busy} aria-label={`Restore ${job}`}>
          Restore
        </button>
      )}
    </div>
  )
}
