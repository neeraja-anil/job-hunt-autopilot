import { useCallback, useEffect, useRef, useState } from 'react'
import {
  type AllJobsFilters,
  allJobsHash,
  JOB_STATUS_LABELS,
  JOB_STATUSES,
  type JobStatus,
  jobStatus,
} from './allJobsFilters'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatCount, formatIst, problemText, sourceName } from './format'
import { usePostingActions } from './postingActions'
import { NoticeLine, PostingActions } from './PostingList'
import { PostingSummary } from './PostingSummary'

type AllPostings = components['schemas']['AllPostings']

/** An answer, with the filters (`filterKey`) it answers; one for other filters reads as loading. */
type State =
  | { kind: 'loading' }
  | { kind: 'ready'; key: string; list: AllPostings }
  | { kind: 'error'; key: string; message: string }

function filterKey({ q, source, status, run }: AllJobsFilters): string {
  return JSON.stringify([q, source, status, run])
}

/** Typing in the search box updates the hash (and so the list) this long after the last key. */
const SEARCH_DELAY_MS = 250

/**
 * Opens All jobs at these filters; the hash change re-renders the page with them. A chip, source or banner change
 * adds a history entry, so Back returns to the last; a search update (`replace`) takes the current entry's place, so
 * Back never walks through partial queries.
 */
function navigate(filters: AllJobsFilters, replace = false) {
  if (replace) window.location.replace(allJobsHash(filters))
  else window.location.hash = allJobsHash(filters)
}

/**
 * Every stored posting, whatever its stage (`#/all`, CAP-19): a search box over title, company and location, status
 * chips, and a source filter (collapsed under "More filters", whose summary counts it when set), newest first seen
 * first, at most 200. The filters live in the hash, so Back and reload keep them. Opened from a Run health source row
 * (`run` and `source`), a removable banner names the source and the Run, and the list is that source's new postings of
 * that Run. Each title opens the posting; each row has the quick actions (Open job, Track, Dismiss or Restore), after
 * which the list reloads at the same filters. A Track still waiting out its Undo window is posted at once when the
 * filters change.
 */
export function AllJobs({ filters }: { filters: AllJobsFilters }) {
  const [answer, setAnswer] = useState<State>({ kind: 'loading' })
  const requested = useRef(0)
  const [query, setQuery] = useState(filters.q)
  // The search box follows the hash (Back, a link), except for the change it made itself, which would drop any key
  // typed since.
  const [seenQ, setSeenQ] = useState(filters.q)
  const [pushedQ, setPushedQ] = useState<string | null>(null)
  // More filters stays as the user left it; it starts open when a source is set.
  const [moreOpen, setMoreOpen] = useState(filters.source !== '')
  if (seenQ !== filters.q) {
    setSeenQ(filters.q)
    if (filters.q !== pushedQ) setQuery(filters.q)
    setPushedQ(null)
  }

  // The effects depend on the filters' values, not the object: the router parses a new one on every hash change.
  const { q, source, status, run } = filters
  useEffect(() => {
    const trimmed = query.trim()
    if (trimmed === q) return
    const timer = window.setTimeout(() => {
      setPushedQ(trimmed)
      navigate({ q: trimmed, source, status, run }, true)
    }, SEARCH_DELAY_MS)
    return () => window.clearTimeout(timer)
  }, [query, q, source, status, run])

  // Bumped after a posting action, to read the same filters again (the list stays shown until the answer arrives).
  const [reloads, setReloads] = useState(0)
  const actions = usePostingActions(useCallback(() => setReloads((count) => count + 1), []))
  const { flushTracks } = actions

  // A Track waiting on a row the new filters may hide is posted now rather than unseen.
  useEffect(() => {
    flushTracks()
  }, [q, source, status, run, flushTracks])

  // Only the latest request's answer is applied, so a slow answer never replaces a newer filter's list.
  useEffect(() => {
    const seq = ++requested.current
    const key = filterKey({ q, source, status, run })
    api
      .GET('/api/inbox/postings/all', {
        params: {
          query: {
            q: q || undefined,
            source: source || undefined,
            status: (status || undefined) as JobStatus | undefined,
            run: run || undefined,
          },
        },
      })
      .then((result) => {
        if (seq !== requested.current) return
        if (result.data) setAnswer({ kind: 'ready', key, list: result.data })
        else setAnswer({ kind: 'error', key, message: problemText(result.error, result.response.status) })
      })
      .catch((err: unknown) => {
        if (seq === requested.current) setAnswer({ kind: 'error', key, message: String(err) })
      })
  }, [q, source, status, run, reloads])

  // No list, total or banner time of the last filters stays shown under the new ones while they load.
  const state: State =
    answer.kind !== 'loading' && answer.key === filterKey(filters) ? answer : { kind: 'loading' }

  const list = state.kind === 'ready' ? state.list : null
  const sources = list?.sources ?? []
  const filtered = filters.q !== '' || filters.source !== '' || filters.status !== '' || filters.run !== ''

  return (
    <section aria-labelledby="all-jobs-heading" className="postings all-jobs">
      <h2 id="all-jobs-heading">All jobs</h2>
      <p className="muted">Every stored posting, whatever its stage, newest first seen first.</p>
      {filters.run !== '' && (
        <div className="filter-banner" role="status" data-testid="run-banner">
          <span>
            {filters.source === '' ? 'New in the Run' : `New from ${sourceName(filters.source)} in the Run`}
            {list?.runStartedAt && (
              <>
                {' '}
                started <time dateTime={list.runStartedAt}>{formatIst(list.runStartedAt)}</time>
              </>
            )}
            .
          </span>
          <button type="button" onClick={() => navigate({ ...filters, run: '', source: '' })}>
            Remove filter
          </button>
        </div>
      )}
      <form className="all-jobs-filters" role="search" onSubmit={(event) => event.preventDefault()}>
        <label>
          Search{' '}
          <input
            type="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Title, company or location"
          />
        </label>
        <div className="chips" role="group" aria-label="Status">
          {(['', ...JOB_STATUSES] as const).map((status) => (
            <button
              key={status || 'all'}
              type="button"
              className="chip"
              aria-pressed={filters.status === status}
              onClick={() => navigate({ ...filters, status })}
            >
              {status === '' ? 'All' : JOB_STATUS_LABELS[status]}
            </button>
          ))}
        </div>
        {filters.run === '' && (
          <details
            className="more-filters"
            open={moreOpen}
            onToggle={(event) => setMoreOpen(event.currentTarget.open)}
          >
            <summary>{filters.source !== '' ? 'More filters (1)' : 'More filters'}</summary>
            <label>
              Source{' '}
              <select value={filters.source} onChange={(event) => navigate({ ...filters, source: event.target.value })}>
                <option value="">Any source</option>
                {filters.source !== '' && !sources.includes(filters.source) && (
                  <option value={filters.source}>{sourceName(filters.source)}</option>
                )}
                {sources.map((source) => (
                  <option key={source} value={source}>
                    {sourceName(source)}
                  </option>
                ))}
              </select>
            </label>
          </details>
        )}
      </form>
      <NoticeLine notice={actions.notice} />
      {state.kind === 'loading' && <p>Loading jobs…</p>}
      {state.kind === 'error' && (
        <p role="alert" className="down">
          Jobs unavailable: {state.message}.{filtered && <> <a href="#/all">Clear filters</a></>}
        </p>
      )}
      {list && list.postings.length === 0 && (
        <p className="empty" data-testid="empty">
          {filtered ? (
            <>
              No job matches these filters. <a href="#/all">Clear filters</a>
            </>
          ) : (
            'No jobs stored yet.'
          )}
        </p>
      )}
      {list && list.postings.length > 0 && (
        <>
          <p className="muted" data-testid="job-total">
            {list.total > list.postings.length
              ? `Showing ${formatCount(list.postings.length)} of ${formatCount(list.total)}; narrow the search.`
              : `${formatCount(list.total)} ${list.total === 1 ? 'job' : 'jobs'}.`}
          </p>
          <ul className="posting-list" aria-label="Postings">
            {list.postings.map((posting) => {
              const status = jobStatus(posting)
              return (
                <li key={posting.id}>
                  <p className="badges">
                    <span
                      className={status === 'qualified' ? 'badge' : 'badge muted'}
                      data-testid="job-status"
                    >
                      {JOB_STATUS_LABELS[status]}
                    </span>
                  </p>
                  <PostingSummary posting={posting} linkTitle />
                  <PostingActions posting={posting} actions={actions} />
                </li>
              )
            })}
          </ul>
        </>
      )}
    </section>
  )
}
