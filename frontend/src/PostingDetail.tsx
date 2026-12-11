import { type FormEvent, useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { AtsMatch } from './AtsMatch'
import { Contacts } from './Contacts'
import { Draft } from './Draft'
import { Referrals } from './Referrals'
import {
  APPLICATION_STATUS_LABELS,
  DROP_REASON_LABELS,
  formatDate,
  formatIst,
  problemText,
  qualifying,
  safeHref,
  STAGE_LABELS,
} from './format'
import { type Notice, usePostingActions } from './postingActions'
import { NoticeLine, PostingActions } from './PostingList'
import { PostingSummary } from './PostingSummary'
import { CharacterCount, MAX_DESCRIPTION } from './CharacterCount'
import { beingProcessed, markProcessing, POLL_MS } from './processing'

type Detail = components['schemas']['InboxPostingDetail']
type ExperienceFit = NonNullable<Detail['experienceFit']>

/**
 * "Attach the full description" on a preliminary posting: the user pastes the description they copied from the
 * posting's page, then a targeted Run scores it in full (it may then qualify or be dropped).
 */
function AttachDescription({ postingId, onAttached }: { postingId: string; onAttached: () => void }) {
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState<Notice | null>(null)

  async function attach(event: FormEvent) {
    event.preventDefault()
    if (!text.trim() || text.length > MAX_DESCRIPTION) return
    setBusy(true)
    try {
      const result = await api.POST('/api/postings/{id}/description', {
        params: { path: { id: postingId } },
        body: { description: text },
      })
      const status = result.response.status
      if (result.data) {
        if (result.data.runId) markProcessing(postingId)
        setText('')
        setNotice({
          tone: 'ok',
          text: result.data.runId
            ? 'Description attached; it is being scored in full now.'
            : 'Description attached; the next Run scores it in full.',
        })
        onAttached()
      } else {
        setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
        if (status === 409) onAttached()
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not attach the description: ${String(err)}` })
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="draft-form attach-description" onSubmit={(event) => void attach(event)}>
      <label htmlFor="attach-description">
        <strong>Attach the full description</strong>
      </label>
      <p className="muted">
        Open the posting, copy its full description and paste it here; it is then scored in full. Nothing is fetched.
      </p>
      <textarea
        id="attach-description"
        value={text}
        onChange={(event) => setText(event.target.value)}
        rows={10}
        required
      />
      <CharacterCount length={text.length} max={MAX_DESCRIPTION} />
      <NoticeLine notice={notice} />
      <div className="posting-actions">
        <button type="submit" disabled={busy || !text.trim() || text.length > MAX_DESCRIPTION}>
          Attach and score
        </button>
      </div>
    </form>
  )
}

const FIT_LABELS: Record<ExperienceFit, string> = {
  BELOW: 'Asks for less experience than your band',
  WITHIN: 'Within your experience band',
  ABOVE: 'Asks for more experience than your band',
  NOT_STATED: 'Experience not stated',
}

type State =
  | { kind: 'loading' }
  | { kind: 'ready'; detail: Detail }
  | { kind: 'missing' }
  | { kind: 'error'; message: string }

/**
 * A posting's detail page: the list fields plus insights, experience fit, the ATS match of a resume version, hiring
 * contacts, the application email draft with Open in Gmail, referrals (LinkedIn searches, the people picked, their
 * notes and messages), description, Apply, stage and drop reason. A qualifying posting offers "Mark as applied" (recording the latest resume version, which the
 * tracker can change); once it has an application, the page says
 * "Applied <date> · <status>" with a link to it in the tracker.
 */
export function PostingDetail({ id }: { id: string }) {
  const [state, setState] = useState<State>({ kind: 'loading' })
  const requested = useRef(0)

  const load = useCallback(() => {
    const seq = ++requested.current
    api
      .GET('/api/inbox/postings/{id}', { params: { path: { id } } })
      .then((result) => {
        if (seq !== requested.current) return
        if (result.data) setState({ kind: 'ready', detail: result.data })
        else if (result.response.status === 404 || result.response.status === 400) setState({ kind: 'missing' })
        else setState({ kind: 'error', message: `HTTP ${result.response.status}` })
      })
      .catch((err: unknown) => {
        if (seq === requested.current) setState({ kind: 'error', message: String(err) })
      })
  }, [id])

  // App keys this page by id, so a new id mounts a fresh one; only the first read happens here.
  useEffect(() => {
    load()
  }, [load])

  const isNew = state.kind === 'ready' && state.detail.posting.stage === 'NEW'
  const [now, setNow] = useState(() => Date.now())
  const polling = state.kind === 'ready' && beingProcessed(state.detail, now)
  useEffect(() => {
    if (!polling) return
    const timer = window.setInterval(() => {
      setNow(Date.now())
      if (!document.hidden) load()
    }, POLL_MS)
    return () => window.clearInterval(timer)
  }, [polling, load])

  const [applyNotice, setApplyNotice] = useState<Notice | null>(null)
  const [marking, setMarking] = useState(false)

  async function markApplied(postingId: string) {
    setMarking(true)
    try {
      const result = await api.POST('/api/tracking/postings/{postingId}/applications', {
        params: { path: { postingId } },
      })
      const status = result.response.status
      if (result.data) {
        const resume = result.data.resume ? ` with resume “${result.data.resume.label}”` : ' with no resume recorded'
        setApplyNotice({ tone: 'ok', text: `Marked as applied${resume}; it is in the tracker.` })
      } else setApplyNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
    } catch (err: unknown) {
      setApplyNotice({ tone: 'error', text: `Could not mark as applied: ${String(err)}` })
    } finally {
      setMarking(false)
      load()
    }
  }

  const { notice, busy, dismiss, restore } = usePostingActions(
    useCallback(() => {
      setNow(Date.now())
      load()
    }, [load]),
  )

  if (state.kind === 'loading') return <p>Loading posting…</p>
  if (state.kind === 'missing') {
    return (
      <p role="alert" className="down">
        No posting with this id. <a href="#/">Back to Today</a>
      </p>
    )
  }
  if (state.kind === 'error') {
    return (
      <p role="alert" className="down">
        Posting unavailable: {state.message}
      </p>
    )
  }

  const { detail } = state
  const { posting } = detail
  const applyHref = safeHref(detail.applyUrl)
  return (
    <article className="posting-detail" aria-label={posting.title}>
      <PostingSummary posting={posting} linkTitle={false} />
      <NoticeLine notice={notice} />
      <NoticeLine notice={applyNotice} />
      {detail.application && (
        <p className="applied" data-testid="applied">
          Applied {formatDate(detail.application.appliedAt)} ·{' '}
          {APPLICATION_STATUS_LABELS[detail.application.status]} ·{' '}
          <a href={`#/tracker/${detail.application.id}`}>View in the tracker</a>
        </p>
      )}
      <div className="posting-actions">
        {applyHref && (
          <a className="apply" href={applyHref} target="_blank" rel="noopener noreferrer">
            Apply
          </a>
        )}
        {qualifying(posting.stage) && !detail.application && (
          <button type="button" onClick={() => void markApplied(posting.id)} disabled={marking}>
            Mark as applied
          </button>
        )}
        <PostingActions
          posting={posting}
          busy={busy.has(posting.id)}
          onDismiss={() => void dismiss(posting)}
          onRestore={() => void restore(posting)}
        />
      </div>
      <dl aria-label="Pipeline">
        <dt>Stage</dt>
        <dd data-testid="stage">{STAGE_LABELS[posting.stage]}</dd>
        {posting.dropReason && (
          <>
            <dt>Dropped</dt>
            <dd className="warn">{DROP_REASON_LABELS[posting.dropReason]}</dd>
          </>
        )}
        {posting.prefilterRule && (
          <>
            <dt>Profile rule</dt>
            <dd data-testid="prefilter-rule">{posting.prefilterRule}</dd>
          </>
        )}
        {posting.disqualifier && (
          <>
            <dt>Disqualifier</dt>
            <dd data-testid="disqualifier">{posting.disqualifier}</dd>
          </>
        )}
        {detail.restoredAt && (
          <>
            <dt>Restored</dt>
            <dd>
              <time dateTime={detail.restoredAt}>{formatIst(detail.restoredAt)}</time>
            </dd>
          </>
        )}
        <dt>Experience</dt>
        <dd>{detail.experienceFit ? FIT_LABELS[detail.experienceFit] : <span className="muted">no full score</span>}</dd>
      </dl>
      {polling ? (
        <p role="status" className="muted" data-testid="processing">
          Being processed… this page updates when the Run finishes.
        </p>
      ) : (
        isNew && (
          <p role="status" className="muted">
            Waiting for the next Run to score it.
          </p>
        )
      )}
      {detail.insights.length > 0 && (
        <section aria-labelledby="insights-heading">
          <h3 id="insights-heading">Insights</h3>
          <ul className="insights">
            {detail.insights.map((insight, index) => (
              <li key={index}>{insight}</li>
            ))}
          </ul>
        </section>
      )}
      {/* Keyed by whether there is a description, so attaching one rescans. */}
      <AtsMatch key={detail.description ? 'described' : 'preliminary'} postingId={posting.id} />
      <Contacts detail={detail} refresh={load} />
      <Draft detail={detail} refresh={load} />
      <Referrals detail={detail} refresh={load} />
      <section aria-labelledby="description-heading">
        <h3 id="description-heading">Description</h3>
        {detail.description ? (
          <div className="description">{detail.description}</div>
        ) : (
          <p className="muted">The source gave no description, so the score is preliminary.</p>
        )}
        {posting.stage === 'PRELIM_SCORED' && !detail.description && (
          <AttachDescription
            postingId={posting.id}
            onAttached={() => {
              setNow(Date.now())
              load()
            }}
          />
        )}
      </section>
    </article>
  )
}
