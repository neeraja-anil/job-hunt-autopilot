import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { ApplicationForm } from './ApplicationForm'
import { type ApplicationFormFields, editRequest, emptyFields, trackerHash } from './applicationFields'
import {
  APPLICATION_STATUS_LABELS,
  APPLICATION_STATUSES,
  type ApplicationStatus,
  formatDate,
  locationBesidesWorkMode,
  problemText,
  terminalStatus,
  WORK_MODE_LABELS,
  WORK_MODES,
} from './format'
import type { Notice } from './postingActions'
import { NoticeLine } from './PostingList'

type Applications = components['schemas']['TrackerApplications']
type Application = components['schemas']['TrackerApplication']
type WorkMode = Application['workMode']
type ReferralFilter = '' | 'requested' | 'referred'
type ReferralProgress = NonNullable<Application['referral']>

/** The referral badge on a row: how far the linked posting's referral candidates have got. */
const REFERRAL_BADGES: Record<ReferralProgress, string> = {
  PICKED: 'Referral: picked',
  REQUESTED: 'Referral: requested',
  REFERRED: 'Referral: referred',
  DECLINED: 'Referral: declined',
}

type Filters = {
  q: string
  statuses: ApplicationStatus[]
  company: string
  workMode: WorkMode | ''
  hasContactEmail: boolean
  referral: ReferralFilter
}

const NO_FILTERS: Filters = { q: '', statuses: [], company: '', workMode: '', hasContactEmail: false, referral: '' }

type State = { kind: 'loading' } | { kind: 'ready'; list: Applications } | { kind: 'error'; message: string }

/** Typing in the search box re-reads the list this long after the last key. */
const SEARCH_DELAY_MS = 250

/**
 * The application tracker (`#/tracker`, CAP-7, CAP-15): every application, newest applied first, and a form to add one
 * by hand. Text search and status chips (multi-select; "All", pressed when none is, clears them) stay shown, so the
 * list starts near the top; company, work mode, referral state (requested or referred), has contact email and Got
 * reply fold under "More filters", whose summary counts those set. Each row shows a small referral badge when the
 * linked posting has referral candidates, and opens the application's page. With `reply` (`#/tracker?reply=1`, Got
 * reply, CAP-9) it lists only applications with a reply recorded or in status Replied, newest reply first; the "Got
 * reply" filter switches between the two through the hash, keeping the other filters. "Clear filters" resets every
 * filter, Got reply included (back to `#/tracker`). Rows opened from Got reply carry `?reply=1`, so the application's
 * page leads back there.
 */
export function Tracker({ reply }: { reply: boolean }) {
  const [filters, setFilters] = useState<Filters>(NO_FILTERS)
  const [query, setQuery] = useState('')
  const [state, setState] = useState<State>({ kind: 'loading' })
  const [notice, setNotice] = useState<Notice | null>(null)
  const [busy, setBusy] = useState(false)
  // More filters starts closed and stays as the user left it while filters change and the list reloads.
  const [moreOpen, setMoreOpen] = useState(false)
  const requested = useRef(0)

  useEffect(() => {
    const timer = window.setTimeout(() => setFilters((current) => ({ ...current, q: query })), SEARCH_DELAY_MS)
    return () => window.clearTimeout(timer)
  }, [query])

  // Only the latest request's answer is applied, so a slow answer never replaces a newer filter's list.
  const load = useCallback(() => {
    const seq = ++requested.current
    api
      .GET('/api/tracking/applications', {
        params: {
          query: {
            q: filters.q.trim() || undefined,
            status: filters.statuses.length > 0 ? filters.statuses : undefined,
            company: filters.company || undefined,
            workMode: filters.workMode || undefined,
            hasContactEmail: filters.hasContactEmail || undefined,
            reply: reply || undefined,
            referral: filters.referral || undefined,
          },
        },
      })
      .then((result) => {
        if (seq !== requested.current) return
        if (result.data) setState({ kind: 'ready', list: result.data })
        else setState({ kind: 'error', message: problemText(result.error, result.response.status) })
      })
      .catch((err: unknown) => {
        if (seq === requested.current) setState({ kind: 'error', message: String(err) })
      })
  }, [filters, reply])

  useEffect(() => {
    load()
  }, [load])

  function toggleStatus(status: ApplicationStatus) {
    setFilters((current) => ({
      ...current,
      statuses: current.statuses.includes(status)
        ? current.statuses.filter((s) => s !== status)
        : [...current.statuses, status],
    }))
  }

  async function add(fields: ApplicationFormFields): Promise<boolean> {
    setBusy(true)
    try {
      const result = await api.POST('/api/tracking/applications', {
        body: { ...editRequest(fields), status: fields.status },
      })
      if (result.data) {
        const linked = result.data.postingId ? ' It is linked to a posting seen recently, now marked applied.' : ''
        setNotice({ tone: 'ok', text: `Added “${result.data.title}” at ${result.data.company}.${linked}` })
        load()
        return true
      }
      const status = result.response.status
      setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
      return false
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not add: ${String(err)}` })
      return false
    } finally {
      setBusy(false)
    }
  }

  // The filters folded under More filters that are set, other than Got reply; the summary adds Got reply as one.
  const foldedOthers = [
    filters.company !== '',
    filters.workMode !== '',
    filters.referral !== '',
    filters.hasContactEmail,
  ].filter(Boolean).length
  const folded = foldedOthers + (reply ? 1 : 0)
  const otherFilters = filters.q.trim() !== '' || filters.statuses.length > 0 || foldedOthers > 0
  const companies = state.kind === 'ready' ? state.list.companies : []

  return (
    <section aria-labelledby="tracker-heading" className="tracker">
      <h2 id="tracker-heading">{reply ? 'Got reply' : 'Tracker'}</h2>
      <p className="muted">
        {reply ? 'Applications with a reply, newest reply first.' : 'Every application, newest applied first.'}
      </p>
      <NoticeLine notice={notice} />
      <details className="add-contact">
        <summary>Add an application</summary>
        <p className="muted">
          Applied somewhere else? Add it here. It is linked to a matching posting first seen in the last 30 days, if
          there is one.
        </p>
        <ApplicationForm initial={emptyFields()} withStatus submitLabel="Add application" busy={busy} onSubmit={add} />
      </details>
      <form className="tracker-filters" role="search" onSubmit={(event) => event.preventDefault()}>
        <label>
          Search{' '}
          <input
            type="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Company, role, location or contact"
          />
        </label>
        <div className="chips" role="group" aria-label="Status">
          <button
            type="button"
            className="chip"
            aria-pressed={filters.statuses.length === 0}
            onClick={() => setFilters((current) => ({ ...current, statuses: [] }))}
          >
            All
          </button>
          {APPLICATION_STATUSES.map((status) => (
            <button
              key={status}
              type="button"
              className="chip"
              aria-pressed={filters.statuses.includes(status)}
              onClick={() => toggleStatus(status)}
            >
              {APPLICATION_STATUS_LABELS[status]}
            </button>
          ))}
        </div>
        <details className="more-filters" open={moreOpen} onToggle={(event) => setMoreOpen(event.currentTarget.open)}>
          <summary>{folded > 0 ? `More filters (${folded})` : 'More filters'}</summary>
          <label>
            Company{' '}
            <select
              value={filters.company}
              onChange={(event) => setFilters((current) => ({ ...current, company: event.target.value }))}
            >
              <option value="">Any</option>
              {filters.company !== '' && !companies.includes(filters.company) && (
                <option value={filters.company}>{filters.company}</option>
              )}
              {companies.map((company) => (
                <option key={company} value={company}>
                  {company}
                </option>
              ))}
            </select>
          </label>
          <label>
            Work mode{' '}
            <select
              value={filters.workMode}
              onChange={(event) =>
                setFilters((current) => ({ ...current, workMode: event.target.value as WorkMode | '' }))
              }
            >
              <option value="">Any</option>
              {WORK_MODES.map((mode) => (
                <option key={mode} value={mode}>
                  {WORK_MODE_LABELS[mode]}
                </option>
              ))}
            </select>
          </label>
          <label>
            Referral state{' '}
            <select
              value={filters.referral}
              onChange={(event) =>
                setFilters((current) => ({ ...current, referral: event.target.value as ReferralFilter }))
              }
            >
              <option value="">Any</option>
              <option value="requested">Requested (note or message sent, or connected)</option>
              <option value="referred">Referred</option>
            </select>
          </label>
          <label className="checkbox">
            <input
              type="checkbox"
              checked={filters.hasContactEmail}
              onChange={(event) => setFilters((current) => ({ ...current, hasContactEmail: event.target.checked }))}
            />{' '}
            Has contact email
          </label>
          <label className="checkbox">
            <input
              type="checkbox"
              checked={reply}
              onChange={(event) => {
                window.location.hash = trackerHash(event.target.checked)
              }}
            />{' '}
            Got reply
          </label>
        </details>
        {(otherFilters || reply) && (
          <div className="posting-actions">
            <button
              type="button"
              onClick={() => {
                setQuery('')
                setFilters(NO_FILTERS)
                // Got reply is a folded filter too; More filters keeps its open state across the hash change.
                if (reply) window.location.hash = trackerHash(false)
              }}
            >
              Clear filters
            </button>
          </div>
        )}
      </form>
      {state.kind === 'loading' && <p>Loading applications…</p>}
      {state.kind === 'error' && (
        <p role="alert" className="down">
          Applications unavailable: {state.message}
        </p>
      )}
      {state.kind === 'ready' && state.list.applications.length === 0 && (
        <p className="empty" data-testid="empty">
          {otherFilters
            ? 'No application matches these filters.'
            : reply
              ? 'No replies recorded yet.'
              : 'No applications yet.'}
        </p>
      )}
      {state.kind === 'ready' && state.list.applications.length > 0 && (
        <ul className="posting-list" aria-label="Applications">
          {state.list.applications.map((application) => (
            <li key={application.id}>
              <ApplicationRow application={application} fromReply={reply} />
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

function ApplicationRow({ application, fromReply }: { application: Application; fromReply: boolean }) {
  // A Replied application with no reply recorded reads "Replied" once, as the reply badge.
  const repliedWithoutDate = !application.replyReceivedAt && application.status === 'REPLIED'
  const facts = [
    WORK_MODE_LABELS[application.workMode],
    locationBesidesWorkMode(application.location, application.workMode),
    `Applied ${formatDate(application.appliedAt)}`,
  ].filter((fact): fact is string => Boolean(fact))
  return (
    <div data-testid="application">
      <div className="posting-heading">
        <h3 className="posting-title">
          <a href={`#/tracker/${application.id}${fromReply ? '?reply=1' : ''}`}>
            {application.title} at {application.company}
          </a>
        </h3>
        <span className="badges">
          {application.replyReceivedAt && (
            <span className="badge" data-testid="replied" title={`Replied by ${application.repliedBy ?? ''}`}>
              Replied {formatDate(application.replyReceivedAt)}
            </span>
          )}
          {repliedWithoutDate && (
            <span className="badge" data-testid="replied">
              Replied
            </span>
          )}
          {application.referral && (
            <span
              className={application.referral === 'DECLINED' ? 'badge muted' : 'badge'}
              data-testid="referral"
              title="How far your referral requests at this posting have got"
            >
              {REFERRAL_BADGES[application.referral]}
            </span>
          )}
          {!repliedWithoutDate && (
            <span className={terminalStatus(application.status) ? 'badge muted' : 'badge'} data-testid="status">
              {APPLICATION_STATUS_LABELS[application.status]}
            </span>
          )}
        </span>
      </div>
      <p className="posting-facts muted">{facts.join(' · ')}</p>
      {(application.contactName || application.contactEmail) && (
        <p className="posting-meta">
          Contact: {application.contactName}
          {application.contactName && application.contactEmail && ' · '}
          {application.contactEmail && <span className="contact-value">{application.contactEmail}</span>}
        </p>
      )}
    </div>
  )
}
