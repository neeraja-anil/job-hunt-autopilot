import { type FormEvent, useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatIst, problemText, safeHref } from './format'
import type { Notice } from './postingActions'
import { NoticeLine } from './PostingList'

type Entry = components['schemas']['WatchListEntry']
type Ats = Entry['ats']

type State =
  | { kind: 'loading' }
  | { kind: 'ready'; active: Entry[]; proposals: Entry[] }
  | { kind: 'error'; message: string }

const ATS_OPTIONS: { value: Ats; label: string }[] = [
  { value: 'GREENHOUSE', label: 'Greenhouse' },
  { value: 'LEVER', label: 'Lever' },
  { value: 'ASHBY', label: 'Ashby' },
  { value: 'WORKABLE', label: 'Workable' },
]

/** The board's careers page, opened in a new tab. */
function BoardLink({ entry }: { entry: Entry }) {
  const href = safeHref(entry.boardUrl)
  const text = `${entry.atsName} · ${entry.boardToken}`
  return href ? (
    <a href={href} target="_blank" rel="noopener noreferrer">
      {text}
    </a>
  ) : (
    <>{text}</>
  )
}

/** Its last fetch: when, and how many jobs or why it failed. */
function LastFetch({ entry }: { entry: Entry }) {
  if (!entry.lastFetchedAt) return <span className="muted">Not fetched yet; the next full Run reads it.</span>
  return (
    <>
      Last fetched <time dateTime={entry.lastFetchedAt}>{formatIst(entry.lastFetchedAt)}</time>
      {entry.lastError ? (
        <>
          {' '}
          · <span className="down">failed: {entry.lastError}</span>
        </>
      ) : (
        <> · {entry.lastJobCount === 1 ? '1 job' : `${entry.lastJobCount ?? 0} jobs`}</>
      )}
    </>
  )
}

const ORIGIN_LABELS: Record<Entry['origin'], string> = {
  USER: 'added by you',
  APPLY_URL: 'from a pasted link',
  NAME_GUESS: 'confirmed guess',
}

/**
 * The watch list (`#/watchlist`, CAP-12): company boards on Greenhouse, Lever, Ashby and Workable that every full Run
 * fetches. Shows the active boards (Remove), the boards guessed from pasted company names (Confirm or Reject), and a
 * form to add a board by its link, or its ATS and token, with its company. Boards also join by themselves when a pasted job's link is
 * on one.
 */
export function WatchList() {
  const [state, setState] = useState<State>({ kind: 'loading' })
  const [notice, setNotice] = useState<Notice | null>(null)
  const [busy, setBusy] = useState<string | null>(null)
  const [url, setUrl] = useState('')
  const [company, setCompany] = useState('')
  const [ats, setAts] = useState<Ats | ''>('')
  const [token, setToken] = useState('')
  const requested = useRef(0)

  const reload = useCallback(() => {
    const seq = ++requested.current
    api
      .GET('/api/sourcing/watchlist')
      .then((result) => {
        if (seq !== requested.current) return
        if (result.data) setState({ kind: 'ready', active: result.data.active, proposals: result.data.proposals })
        else setState({ kind: 'error', message: problemText(result.error, result.response.status) })
      })
      .catch((err: unknown) => {
        if (seq === requested.current) setState({ kind: 'error', message: String(err) })
      })
  }, [])

  useEffect(() => {
    reload()
  }, [reload])

  async function add(event: FormEvent) {
    event.preventDefault()
    const link = url.trim()
    setBusy('add')
    try {
      const result = await api.POST('/api/sourcing/watchlist', {
        body: link
          ? { url: link, company: company.trim() || null }
          : { company: company.trim() || null, ats: ats || undefined, token: token.trim() || null },
      })
      const status = result.response.status
      if (result.data) {
        const entry = result.data
        setNotice(
          status === 201
            ? {
                tone: 'ok',
                text: `Watching ${entry.company} on ${entry.atsName} (${entry.lastJobCount ?? 0} open jobs). The next full Run reads it as a baseline; later Runs bring its new jobs.`,
              }
            : { tone: 'warn', text: `${entry.company} on ${entry.atsName} is already watched; nothing changed.` },
        )
        setUrl('')
        setCompany('')
        setAts('')
        setToken('')
        reload()
      } else {
        setNotice({ tone: 'error', text: problemText(result.error, status) })
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not add the board: ${String(err)}` })
    } finally {
      setBusy(null)
    }
  }

  async function act(entry: Entry, action: 'remove' | 'confirm' | 'reject') {
    if (
      action === 'remove' &&
      !window.confirm(
        `Remove ${entry.company} (${entry.atsName})? It will no longer be fetched or added again by itself.`,
      )
    )
      return
    setBusy(entry.id)
    try {
      const params = { params: { path: { id: entry.id } } }
      const result =
        action === 'remove'
          ? await api.DELETE('/api/sourcing/watchlist/{id}', params)
          : action === 'confirm'
            ? await api.POST('/api/sourcing/watchlist/{id}/confirm', params)
            : await api.POST('/api/sourcing/watchlist/{id}/reject', params)
      if (result.data) {
        const done =
          action === 'remove'
            ? `Removed ${entry.company} (${entry.atsName}); it is no longer fetched and will not be added again by itself.`
            : action === 'confirm'
              ? `Watching ${entry.company} on ${entry.atsName}. Its first fetch is a baseline.`
              : `Rejected ${entry.company} on ${entry.atsName}; it will not be proposed again.`
        setNotice({ tone: 'ok', text: done })
      } else {
        setNotice({ tone: 'error', text: problemText(result.error, result.response.status) })
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not ${action} the board: ${String(err)}` })
    } finally {
      setBusy(null)
      reload()
    }
  }

  const linkGiven = url.trim() !== ''

  return (
    <section aria-labelledby="watchlist-heading" className="watchlist">
      <h2 id="watchlist-heading">Watch list</h2>
      <p className="muted">
        Company job boards on Greenhouse, Lever, Ashby and Workable. Every full Run reads each active board; its first
        read is a baseline, so only jobs posted after that show up. A board joins by itself when a job you paste links
        to it. For a pasted company with no board link, the next Run tries a few likely boards and proposes those it
        finds.
      </p>
      <NoticeLine notice={notice} />

      {state.kind === 'loading' && <p>Loading the watch list…</p>}
      {state.kind === 'error' && (
        <p role="alert" className="down">
          Watch list unavailable: {state.message}
        </p>
      )}

      {state.kind === 'ready' && state.proposals.length > 0 && (
        <>
          <h3>Proposed boards</h3>
          <ul className="posting-list" aria-label="Proposed boards">
            {state.proposals.map((entry) => (
              <li key={entry.id} data-testid="proposal">
                <div className="posting-heading">
                  <h4 className="posting-title">{entry.company}</h4>
                </div>
                <p className="posting-facts muted">
                  <BoardLink entry={entry} /> ·{' '}
                  {entry.lastJobCount === 1 ? '1 open job' : `${entry.lastJobCount ?? 0} open jobs`} when found
                </p>
                <div className="posting-actions">
                  <button type="button" disabled={busy !== null} onClick={() => void act(entry, 'confirm')}>
                    Confirm
                  </button>
                  <button type="button" disabled={busy !== null} onClick={() => void act(entry, 'reject')}>
                    Reject
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </>
      )}

      {state.kind === 'ready' && (
        <>
          <h3>Watched boards</h3>
          {state.active.length === 0 ? (
            <p className="empty" data-testid="empty">
              No boards yet. Paste a job whose link is on a company board, or add one below.
            </p>
          ) : (
            <ul className="posting-list" aria-label="Watched boards">
              {state.active.map((entry) => (
                <li key={entry.id} data-testid="board">
                  <div className="posting-heading">
                    <h4 className="posting-title">{entry.company}</h4>
                  </div>
                  <p className="posting-facts muted">
                    <BoardLink entry={entry} /> · {ORIGIN_LABELS[entry.origin]}
                  </p>
                  <p className="posting-meta">
                    <LastFetch entry={entry} />
                  </p>
                  <div className="posting-actions">
                    <button type="button" disabled={busy !== null} onClick={() => void act(entry, 'remove')}>
                      Remove
                    </button>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </>
      )}

      <h3>Add a board</h3>
      <form className="contact-form resume-upload" onSubmit={(event) => void add(event)}>
        <label>
          Board link{' '}
          <input
            value={url}
            onChange={(event) => setUrl(event.target.value)}
            maxLength={2000}
            placeholder="https://jobs.lever.co/acme"
            autoComplete="off"
          />
        </label>
        <label>
          Company{' '}
          <input
            value={company}
            onChange={(event) => setCompany(event.target.value)}
            maxLength={300}
            required
            placeholder="Acme Payments"
            autoComplete="off"
          />
        </label>
        <p className="muted">Or, without a link, the ATS and the board token:</p>
        <label>
          ATS{' '}
          <select
            value={ats}
            onChange={(event) => setAts(event.target.value as Ats | '')}
            disabled={linkGiven}
            required={!linkGiven}
          >
            <option value="">Choose…</option>
            {ATS_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <label>
          Board token{' '}
          <input
            value={token}
            onChange={(event) => setToken(event.target.value)}
            maxLength={100}
            disabled={linkGiven}
            required={!linkGiven}
            placeholder="acme"
            autoComplete="off"
          />
        </label>
        <p className="muted">The board is checked once now; a board that does not exist is not added.</p>
        <div className="posting-actions">
          <button type="submit" disabled={busy !== null}>
            {busy === 'add' ? 'Checking…' : 'Add'}
          </button>
        </div>
      </form>
    </section>
  )
}
