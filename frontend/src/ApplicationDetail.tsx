import { type FormEvent, useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { ApplicationForm } from './ApplicationForm'
import {
  type ApplicationFormFields,
  editRequest,
  fieldsOf,
  MAX_REPLIED_BY,
  replyDateProblem,
  type ReplyFormFields,
  replyFieldsOf,
  replyRequest,
  trackerHash,
} from './applicationFields'
import {
  ACTOR_LABELS,
  APPLICATION_STATUS_LABELS,
  APPLICATION_STATUSES,
  type ApplicationStatus,
  CHANNEL_LABELS,
  formatDate,
  formatIst,
  formatIstDate,
  problemText,
  safeHref,
  todayIst,
  WORK_MODE_LABELS,
} from './format'
import type { Notice } from './postingActions'
import { NoticeLine } from './PostingList'
import { resumeHref } from './resumes'

type Detail = components['schemas']['TrackerApplicationDetail']

type State =
  { kind: 'loading' } | { kind: 'ready'; detail: Detail } | { kind: 'missing' } | { kind: 'error'; message: string }

/**
 * One application (`#/tracker/<id>`): every field, the reply ("Replied <date> by <who>" with Edit and Clear, or Mark
 * replied), the status history newest first, a status changer, an edit form for the other fields, and Remove after a
 * confirmation. Choosing Replied in the status changer offers the reply's date and who replied, optionally. Phones
 * and emails are plain text, never links. `fromReply`: opened from Got reply, so the way back leads there.
 */
export function ApplicationDetail({ id, fromReply }: { id: string; fromReply: boolean }) {
  const [state, setState] = useState<State>({ kind: 'loading' })
  const [notice, setNotice] = useState<Notice | null>(null)
  const [busy, setBusy] = useState(false)
  const [editing, setEditing] = useState(false)
  const [nextStatus, setNextStatus] = useState<ApplicationStatus | ''>('')
  const [replying, setReplying] = useState(false)
  // The optional reply offered with a change to Replied, and today's IST date when Replied was chosen.
  const [statusReply, setStatusReply] = useState<ReplyFormFields>({ replyReceivedAt: '', repliedBy: '' })
  const [statusReplyMax, setStatusReplyMax] = useState(todayIst)
  const backHref = trackerHash(fromReply)
  const backLabel = fromReply ? 'Got reply' : 'Tracker'
  const requested = useRef(0)

  const load = useCallback(() => {
    const seq = ++requested.current
    api
      .GET('/api/tracking/applications/{id}', { params: { path: { id } } })
      .then((result) => {
        if (seq !== requested.current) return
        if (result.data) setState({ kind: 'ready', detail: result.data })
        else if (result.response.status === 404 || result.response.status === 400) setState({ kind: 'missing' })
        else setState({ kind: 'error', message: problemText(result.error, result.response.status) })
      })
      .catch((err: unknown) => {
        if (seq === requested.current) setState({ kind: 'error', message: String(err) })
      })
  }, [id])

  // App keys this page by id, so a new id mounts a fresh one.
  useEffect(() => {
    load()
  }, [load])

  /** Runs one write; true when it succeeded. */
  async function write(
    call: () => Promise<{ data?: Detail; error?: unknown; response: Response }>,
    done: string,
  ): Promise<boolean> {
    setBusy(true)
    try {
      const result = await call()
      if (result.data) {
        setState({ kind: 'ready', detail: result.data })
        setNotice({ tone: 'ok', text: done })
        return true
      }
      const status = result.response.status
      setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
      if (status === 404) setState({ kind: 'missing' })
      return false
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not save: ${String(err)}` })
      return false
    } finally {
      setBusy(false)
    }
  }

  if (state.kind === 'loading') return <p>Loading application…</p>
  if (state.kind === 'missing') {
    return (
      <p role="alert" className="down">
        No application with this id; it may have been removed.{' '}
        <a href={backHref}>{fromReply ? 'Back to Got reply' : 'Back to the tracker'}</a>
      </p>
    )
  }
  if (state.kind === 'error') {
    return (
      <p role="alert" className="down">
        Application unavailable: {state.message}
      </p>
    )
  }

  const { detail } = state

  async function undoApplied() {
    if (!window.confirm('Undo applied? The application is marked Withdrawn and its draft can be sent again.')) return
    await write(
      () => api.POST('/api/tracking/applications/{id}/undo-applied', { params: { path: { id: detail.id } } }),
      'Undone: the application is Withdrawn.',
    )
  }

  function chooseStatus(status: ApplicationStatus | '') {
    setNextStatus(status)
    if (status === 'REPLIED') {
      const today = todayIst()
      setStatusReplyMax(today)
      setStatusReply({ replyReceivedAt: detail.replyReceivedAt ?? today, repliedBy: detail.repliedBy ?? '' })
    }
  }

  /** A reply is offered with a change to Replied; it is recorded only when who replied is given. */
  const withReply = nextStatus === 'REPLIED' && statusReply.repliedBy.trim() !== ''
  const statusReplyProblem = withReply
    ? replyDateProblem(statusReply.replyReceivedAt, detail.appliedAt, statusReplyMax)
    : null

  async function changeStatus() {
    if (!nextStatus) return
    const label = APPLICATION_STATUS_LABELS[nextStatus]
    if (withReply) {
      const problem = replyDateProblem(statusReply.replyReceivedAt, detail.appliedAt, todayIst())
      if (problem) {
        setNotice({ tone: 'error', text: problem })
        return
      }
    }
    const changed = await write(
      () =>
        api.PUT('/api/tracking/applications/{id}/status', {
          params: { path: { id: detail.id } },
          body: { status: nextStatus },
        }),
      `Status changed to ${label}.`,
    )
    if (!changed) return
    setNextStatus('')
    if (withReply) {
      await write(
        () =>
          api.PUT('/api/tracking/applications/{id}/reply', {
            params: { path: { id: detail.id } },
            body: replyRequest(statusReply),
          }),
        `Status changed to ${label}; reply recorded.`,
      )
    }
  }

  async function markReplied(fields: ReplyFormFields): Promise<boolean> {
    const before = detail.status
    setBusy(true)
    try {
      const result = await api.PUT('/api/tracking/applications/{id}/reply', {
        params: { path: { id: detail.id } },
        body: replyRequest(fields),
      })
      if (result.data) {
        setState({ kind: 'ready', detail: result.data })
        const moved = result.data.status !== before
        setNotice({
          tone: 'ok',
          text: moved ? 'Reply recorded; the status is now Replied.' : 'Reply recorded.',
        })
        setReplying(false)
        return true
      }
      const status = result.response.status
      setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
      if (status === 404) setState({ kind: 'missing' })
      return false
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not save: ${String(err)}` })
      return false
    } finally {
      setBusy(false)
    }
  }

  async function clearReply() {
    if (!window.confirm('Clear the reply? The status stays as it is.')) return
    await write(
      () => api.DELETE('/api/tracking/applications/{id}/reply', { params: { path: { id: detail.id } } }),
      'Reply cleared.',
    )
  }

  async function save(fields: ApplicationFormFields): Promise<boolean> {
    const saved = await write(
      () =>
        api.PUT('/api/tracking/applications/{id}', { params: { path: { id: detail.id } }, body: editRequest(fields) }),
      'Application saved.',
    )
    if (saved) setEditing(false)
    return saved
  }

  async function remove() {
    if (!window.confirm(`Remove “${detail.title}” at ${detail.company}? It is hidden from every view.`)) return
    setBusy(true)
    try {
      const result = await api.DELETE('/api/tracking/applications/{id}', { params: { path: { id: detail.id } } })
      const status = result.response.status
      if (status === 204 || status === 404) {
        window.location.hash = backHref
        return
      }
      setNotice({ tone: 'error', text: problemText(result.error, status) })
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not remove: ${String(err)}` })
    } finally {
      setBusy(false)
    }
  }

  const jobHref = detail.jobUrl ? safeHref(detail.jobUrl) : null
  const hasContact = Boolean(detail.contactName || detail.contactRole || detail.contactEmail || detail.contactPhone)
  return (
    <article className="posting-detail application-detail" aria-label={`${detail.title} at ${detail.company}`}>
      <p>
        <a href={backHref}>← {backLabel}</a>
      </p>
      <div className="posting-heading">
        <h2 className="posting-title">
          {detail.title} at {detail.company}
        </h2>
        <span className="badge" data-testid="status">
          {APPLICATION_STATUS_LABELS[detail.status]}
        </span>
      </div>
      <NoticeLine notice={notice} />
      {editing ? (
        <ApplicationForm
          initial={fieldsOf(detail)}
          withStatus={false}
          submitLabel="Save"
          busy={busy}
          onSubmit={save}
          onCancel={() => setEditing(false)}
        />
      ) : (
        <>
          <dl aria-label="Application">
            <dt>Applied on</dt>
            <dd>{formatDate(detail.appliedAt)}</dd>
            <dt>Channel</dt>
            <dd>{CHANNEL_LABELS[detail.channel]}</dd>
            <dt>Work mode</dt>
            <dd>{WORK_MODE_LABELS[detail.workMode]}</dd>
            <dt>Location</dt>
            <dd>{detail.location ?? <span className="muted">not given</span>}</dd>
            <dt>Job link</dt>
            <dd>
              {jobHref ? (
                <a href={jobHref} target="_blank" rel="noopener noreferrer">
                  {detail.jobUrl}
                </a>
              ) : (
                (detail.jobUrl ?? <span className="muted">none</span>)
              )}
            </dd>
            <dt>Posting</dt>
            <dd>
              {detail.postingId ? (
                <a href={`#/posting/${detail.postingId}`}>View the posting</a>
              ) : (
                <span className="muted">not linked to a posting</span>
              )}
            </dd>
            <dt>Resume</dt>
            <dd data-testid="resume">
              {detail.resume ? (
                <>
                  {detail.resume.label} ({formatIstDate(detail.resume.uploadedAt)}) ·{' '}
                  <a href={resumeHref(detail.resume.hash)} target="_blank" rel="noopener noreferrer">
                    Open
                  </a>
                </>
              ) : (
                <span className="muted">none recorded</span>
              )}
            </dd>
            <dt>Added</dt>
            <dd>
              <time dateTime={detail.createdAt}>{formatIst(detail.createdAt)}</time>
            </dd>
          </dl>
          <section aria-labelledby="application-contact-heading">
            <h3 id="application-contact-heading">Hiring contact</h3>
            {detail.contactsRemoved && !hasContact && (
              <p className="muted" data-testid="contacts-removed">
                Contact details removed after 90 days.
              </p>
            )}
            {detail.contactNotFound && <p className="warn">Not found.</p>}
            {hasContact ? (
              <div className="contact" data-testid="contact">
                {(detail.contactName || detail.contactRole) && (
                  <p>
                    {detail.contactName && <strong>{detail.contactName}</strong>}
                    {detail.contactName && detail.contactRole && ' · '}
                    {detail.contactRole}
                  </p>
                )}
                {detail.contactEmail && (
                  <p>
                    Email: <span className="contact-value">{detail.contactEmail}</span>
                  </p>
                )}
                {detail.contactPhone && (
                  <p>
                    Phone: <span className="contact-value">{detail.contactPhone}</span>
                  </p>
                )}
              </div>
            ) : (
              !detail.contactNotFound && !detail.contactsRemoved && <p className="muted">No contact recorded.</p>
            )}
          </section>
          <div className="posting-actions">
            <button type="button" onClick={() => setEditing(true)} disabled={busy}>
              Edit
            </button>
            <button type="button" onClick={() => void remove()} disabled={busy}>
              Remove
            </button>
            {detail.undoable && (
              <button type="button" onClick={() => void undoApplied()} disabled={busy}>
                Undo applied
              </button>
            )}
          </div>
        </>
      )}
      <section aria-labelledby="reply-heading">
        <h3 id="reply-heading">Reply</h3>
        {replying ? (
          <ReplyForm
            initial={replyFieldsOf(detail)}
            appliedAt={detail.appliedAt}
            submitLabel={detail.replyReceivedAt ? 'Save reply' : 'Mark replied'}
            busy={busy}
            onSubmit={markReplied}
            onCancel={() => setReplying(false)}
          />
        ) : detail.replyReceivedAt ? (
          <>
            <p data-testid="reply">
              Replied {formatDate(detail.replyReceivedAt)} by <strong>{detail.repliedBy}</strong>
            </p>
            <div className="posting-actions">
              <button type="button" onClick={() => setReplying(true)} disabled={busy}>
                Edit
              </button>
              <button type="button" onClick={() => void clearReply()} disabled={busy}>
                Clear
              </button>
            </div>
          </>
        ) : (
          <>
            <p className="muted">No reply recorded.</p>
            <div className="posting-actions">
              <button type="button" onClick={() => setReplying(true)} disabled={busy}>
                Mark replied
              </button>
            </div>
          </>
        )}
      </section>
      <section aria-labelledby="status-heading">
        <h3 id="status-heading">Status</h3>
        <form
          className="posting-actions"
          onSubmit={(event) => {
            event.preventDefault()
            void changeStatus()
          }}
        >
          <label>
            Change to{' '}
            <select
              value={nextStatus}
              onChange={(event) => chooseStatus(event.target.value as ApplicationStatus | '')}
              disabled={busy}
            >
              <option value="">Choose…</option>
              {APPLICATION_STATUSES.filter((status) => status !== detail.status).map((status) => (
                <option key={status} value={status}>
                  {APPLICATION_STATUS_LABELS[status]}
                </option>
              ))}
            </select>
          </label>
          {nextStatus === 'REPLIED' && (
            <fieldset className="reply-form">
              <legend>The reply (optional)</legend>
              <ReplyInputs
                fields={statusReply}
                onChange={setStatusReply}
                min={detail.appliedAt}
                max={statusReplyMax}
                required={false}
              />
              {statusReplyProblem && (
                <p className="down" role="alert">
                  {statusReplyProblem}
                </p>
              )}
            </fieldset>
          )}
          <button type="submit" disabled={busy || !nextStatus || statusReplyProblem !== null}>
            Change status
          </button>
        </form>
        <ol className="status-history" aria-label="Status history">
          {detail.history.map((change, index) => (
            <li key={index}>
              <strong>{APPLICATION_STATUS_LABELS[change.status]}</strong>{' '}
              <span className="muted">
                · by {ACTOR_LABELS[change.actor]} ·{' '}
                <time dateTime={change.changedAt}>{formatIst(change.changedAt)}</time>
                {change.note && <> · {change.note}</>}
              </span>
            </li>
          ))}
        </ol>
      </section>
    </article>
  )
}

/** The reply's date (from the date applied to `max`, today in IST) and who replied. */
function ReplyInputs({
  fields,
  onChange,
  min,
  max,
  required,
}: {
  fields: ReplyFormFields
  onChange: (fields: ReplyFormFields) => void
  min: string
  max: string
  required: boolean
}) {
  return (
    <>
      <label>
        Replied on{' '}
        <input
          type="date"
          value={fields.replyReceivedAt}
          min={min}
          max={max}
          required
          onChange={(event) => onChange({ ...fields, replyReceivedAt: event.target.value })}
        />
      </label>
      <label>
        Who replied{' '}
        <input
          value={fields.repliedBy}
          onChange={(event) => onChange({ ...fields, repliedBy: event.target.value })}
          maxLength={MAX_REPLIED_BY}
          required={required}
          autoComplete="off"
          placeholder="Anu (TA)"
        />
      </label>
    </>
  )
}

/**
 * When a reply came (an IST date: required, from the date applied to today, read when the form opens and again on
 * submit) and who sent it (required, at most 200 characters). From Applied, Referral requested, Referred or No
 * response, saving moves the application to Replied.
 */
function ReplyForm({
  initial,
  appliedAt,
  submitLabel,
  busy,
  onSubmit,
  onCancel,
}: {
  initial: ReplyFormFields
  appliedAt: string
  submitLabel: string
  busy: boolean
  onSubmit: (fields: ReplyFormFields) => Promise<boolean>
  onCancel: () => void
}) {
  const [fields, setFields] = useState<ReplyFormFields>(initial)
  const [max, setMax] = useState(todayIst)
  const [problem, setProblem] = useState<string | null>(null)
  const dateProblem = replyDateProblem(fields.replyReceivedAt, appliedAt, max)
  const incomplete = fields.repliedBy.trim() === '' || dateProblem !== null

  function submit(event: FormEvent) {
    event.preventDefault()
    const today = todayIst()
    setMax(today)
    const late = replyDateProblem(fields.replyReceivedAt, appliedAt, today)
    setProblem(late)
    if (late || fields.repliedBy.trim() === '') return
    void onSubmit(fields)
  }

  const shown = dateProblem ?? problem
  return (
    <form className="contact-form reply-form" onSubmit={submit}>
      <ReplyInputs fields={fields} onChange={setFields} min={appliedAt} max={max} required />
      {shown && (
        <p className="down" role="alert" data-testid="reply-date-problem">
          {shown}
        </p>
      )}
      <div className="posting-actions">
        <button type="submit" disabled={busy || incomplete}>
          {submitLabel}
        </button>
        <button type="button" onClick={onCancel} disabled={busy}>
          Cancel
        </button>
      </div>
    </form>
  )
}
