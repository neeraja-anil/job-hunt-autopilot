import { useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatDate, formatIst, problemText, terminalStatus } from './format'
import { NoticeLine } from './PostingList'
import type { Notice } from './postingActions'
import { resumeHref, useResumeVersions } from './resumes'

type Detail = components['schemas']['InboxPostingDetail']
type InboxDraft = components['schemas']['InboxDraft']

const ENGINE_LABELS: Record<InboxDraft['engine'], string> = {
  FREE: 'facts matched to the posting’s skills',
  CLAUDE: 'facts chosen by Claude, checked against your profile',
}

/**
 * The posting's application email draft (CAP-5): the subject and body to edit (Save keeps the generated text beside
 * the edit, Reset goes back to it), the resume to attach (the latest by default, with a link to open it), and Open in
 * Gmail. That records the application as Applied with that resume, then opens Gmail compose in a new tab with the
 * recipient, subject and body filled in; the app sends nothing, the user attaches the resume and clicks Send. A body
 * too long for the link is put on the clipboard to paste. After a send the section says "Applied <date>" with a link
 * to the tracker and offers Undo applied.
 */
/** The longest URL-encoded body the backend puts in the compose link (`DraftCompose.MAX_ENCODED_BODY`). */
const MAX_ENCODED_BODY = 1800

/** The body's length as the backend encodes it (Java's URLEncoder, a space as %20): `!'()~` are encoded too. */
function encodedLength(text: string): number {
  return encodeURIComponent(text.replace(/\r\n/g, '\n')).replace(/[!'()~]/g, '%XX').length
}

export function Draft({ detail, refresh }: { detail: Detail; refresh: () => void }) {
  const draft = detail.draft
  if (!draft) return null
  return <DraftForm key={draft.id} detail={detail} draft={draft} refresh={refresh} />
}

type Saved = { subject: string; body: string; edited: boolean }

function DraftForm({ detail, draft, refresh }: { detail: Detail; draft: InboxDraft; refresh: () => void }) {
  const [saved, setSaved] = useState<Saved>({ subject: draft.subject, body: draft.body, edited: draft.edited })
  const [subject, setSubject] = useState(draft.subject)
  const [body, setBody] = useState(draft.body)
  const [notice, setNotice] = useState<Notice | null>(null)
  const [composeLink, setComposeLink] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const { state: resumes } = useResumeVersions()
  const [chosenHash, setChosenHash] = useState<string | null>(null)

  const dirty = subject !== saved.subject || body !== saved.body
  // A refresh that brings other text (a new greeting after a contact edit, say) replaces the form unless it is edited.
  if (draft.subject !== saved.subject || draft.body !== saved.body || draft.edited !== saved.edited) {
    setSaved({ subject: draft.subject, body: draft.body, edited: draft.edited })
    if (!dirty) {
      setSubject(draft.subject)
      setBody(draft.body)
    }
  }

  const versions = resumes.kind === 'ready' ? resumes.versions : []
  const resume = versions.find((version) => version.hash === chosenHash) ?? versions[0] ?? null
  const contactEmail = detail.contacts.find((contact) => contact.email)?.email ?? null
  const application = detail.application
  const openApplication = application && !terminalStatus(application.status) ? application : null
  const sentFromDraft = openApplication?.fromDraft ?? false
  const locked = draft.sent || sentFromDraft

  const blocked = !contactEmail
    ? 'Add a contact email under Contacts first.'
    : resumes.kind === 'loading'
      ? 'Loading resume versions…'
      : !resume
        ? 'Upload a resume on the Resumes page first.'
        : dirty
          ? 'Save or undo your edits first.'
          : openApplication && !sentFromDraft
            ? 'This posting already has an open application.'
            : null

  /** The form, and what it compares with, set to the server's text. */
  function show(view: { subject: string; body: string; edited: boolean }) {
    setSaved({ subject: view.subject, body: view.body, edited: view.edited })
    setSubject(view.subject)
    setBody(view.body)
  }

  async function save() {
    setBusy(true)
    try {
      const result = await api.PUT('/api/drafting/drafts/{id}', {
        params: { path: { id: draft.id } },
        body: { subject, body },
      })
      if (result.data) {
        show(result.data)
        setNotice({ tone: 'ok', text: result.data.edited ? 'Draft saved; Open in Gmail uses your text.' : 'Saved: it is the generated draft.' })
        refresh()
      } else {
        const status = result.response.status
        setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not save: ${String(err)}` })
    } finally {
      setBusy(false)
    }
  }

  async function reset() {
    if (!saved.edited) {
      setSubject(saved.subject)
      setBody(saved.body)
      return
    }
    if (!window.confirm('Go back to the generated subject and body? Your edits are dropped.')) return
    setBusy(true)
    try {
      const result = await api.DELETE('/api/drafting/drafts/{id}/edits', { params: { path: { id: draft.id } } })
      if (result.data) {
        show(result.data)
        setNotice({ tone: 'ok', text: 'Back to the generated draft.' })
        refresh()
      } else {
        const status = result.response.status
        setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not reset: ${String(err)}` })
    } finally {
      setBusy(false)
    }
  }

  async function openInGmail() {
    if (!resume && !sentFromDraft) return
    // Opened now, while the click still counts as the user's, so the browser does not block it; filled in below.
    const tab = window.open('about:blank', '_blank')
    if (tab) tab.opener = null
    // Copied now too, from the text the server sends (the saved text), for the same reason.
    let copied: boolean | null = null
    if (encodedLength(saved.body) > MAX_ENCODED_BODY) {
      copied = await navigator.clipboard.writeText(saved.body).then(
        () => true,
        () => false,
      )
    }
    setComposeLink(null)
    setBusy(true)
    try {
      const result = await api.POST('/api/tracking/applications/from-draft', {
        body: { draftId: draft.id, resumeHash: resume?.hash ?? '' },
      })
      if (!result.data) {
        tab?.close()
        const status = result.response.status
        setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
        return
      }
      const sent = result.data
      const recorded = sent.application.resume ? `“${sent.application.resume.label}”` : 'no resume recorded'
      const parts = [
        sent.created
          ? `Recorded as applied with ${recorded}. Attach that resume in Gmail, then click Send.`
          : `Already recorded on ${formatDate(sent.application.appliedAt)} with ${recorded}.`,
      ]
      if (sent.noContactEmail) parts.push('The posting has no contact email now: fill in the recipient in Gmail.')
      if (sent.copyBody) {
        if (copied === null) {
          copied = await navigator.clipboard.writeText(sent.body).then(
            () => true,
            () => false,
          )
        }
        parts.unshift(
          copied
            ? 'The body is too long for the link, so it is on your clipboard: paste it into the Gmail message.'
            : 'The body is too long for the link and could not be copied: copy it from the box below and paste it into the Gmail message.',
        )
      }
      if (tab) tab.location.href = sent.composeUrl
      else {
        parts.push('Your browser blocked the new tab: open Gmail with the link below.')
        setComposeLink(sent.composeUrl)
      }
      setNotice({ tone: sent.copyBody || sent.noContactEmail || !tab ? 'warn' : 'ok', text: parts.join(' ') })
    } catch (err: unknown) {
      tab?.close()
      setNotice({ tone: 'error', text: `Could not open Gmail: ${String(err)}` })
    } finally {
      setBusy(false)
      refresh()
    }
  }

  async function undoApplied(applicationId: string) {
    if (!window.confirm('Undo applied? The application is marked Withdrawn and the draft can be sent again.')) return
    setBusy(true)
    try {
      const result = await api.POST('/api/tracking/applications/{id}/undo-applied', {
        params: { path: { id: applicationId } },
      })
      if (result.data) setNotice({ tone: 'ok', text: 'Undone: the application is Withdrawn.' })
      else {
        const status = result.response.status
        setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not undo: ${String(err)}` })
    } finally {
      setBusy(false)
      refresh()
    }
  }

  return (
    <section aria-labelledby="draft-heading" className="draft">
      <h3 id="draft-heading">Draft</h3>
      <p className="muted">
        Made <time dateTime={draft.createdAt}>{formatIst(draft.createdAt)}</time> from {ENGINE_LABELS[draft.engine]}
        {saved.edited && ' · edited by you'}.
      </p>
      <NoticeLine notice={notice} />
      {composeLink && (
        <p data-testid="compose-link">
          <a href={composeLink} target="_blank" rel="noopener noreferrer">
            Open Gmail compose
          </a>
        </p>
      )}
      {openApplication && sentFromDraft && (
        <p className="applied" data-testid="draft-applied">
          Applied {formatDate(openApplication.appliedAt)} ·{' '}
          <a href={`#/tracker/${openApplication.id}`}>View in the tracker</a>{' '}
          {openApplication.status === 'APPLIED' && (
            <button
              type="button"
              className="link-button"
              onClick={() => void undoApplied(openApplication.id)}
              disabled={busy}
            >
              Undo applied
            </button>
          )}
        </p>
      )}
      <div className="draft-form">
        <label>
          Subject{' '}
          <input
            value={subject}
            onChange={(event) => setSubject(event.target.value)}
            maxLength={300}
            disabled={busy}
            readOnly={locked}
          />
        </label>
        <label>
          Body{' '}
          <textarea
            value={body}
            onChange={(event) => setBody(event.target.value)}
            rows={18}
            disabled={busy}
            readOnly={locked}
          />
        </label>
        <div className="posting-actions">
          <button type="button" onClick={() => void save()} disabled={busy || locked || !dirty}>
            Save
          </button>
          <button type="button" onClick={() => void reset()} disabled={busy || locked || (!dirty && !saved.edited)}>
            Reset
          </button>
          {locked && <span className="muted">Sent drafts can’t be edited; undo applied first.</span>}
        </div>
        <label>
          Resume{' '}
          {resumes.kind === 'error' ? (
            <span className="down">Resume versions unavailable: {resumes.message}</span>
          ) : versions.length === 0 ? (
            <span className="muted">
              {resumes.kind === 'loading' ? 'Loading…' : <>None yet: <a href="#/resumes">upload one</a></>}
            </span>
          ) : (
            <span className="draft-resume">
              <select
                value={resume?.hash ?? ''}
                onChange={(event) => setChosenHash(event.target.value)}
                disabled={busy}
              >
                {versions.map((version, index) => (
                  <option key={version.hash} value={version.hash}>
                    {version.label}
                    {index === 0 ? ' (latest)' : ''}
                  </option>
                ))}
              </select>{' '}
              {resume && (
                <a href={resumeHref(resume.hash)} target="_blank" rel="noopener noreferrer">
                  Open
                </a>
              )}
            </span>
          )}
        </label>
        <p className="muted">
          To: {contactEmail ? <span className="contact-value">{contactEmail}</span> : 'no contact email yet'}
        </p>
        {!(openApplication && sentFromDraft) && (
          <div className="posting-actions">
            <button
              type="button"
              onClick={() => void openInGmail()}
              disabled={busy || blocked !== null}
              aria-describedby={blocked ? 'gmail-blocked' : undefined}
            >
              Open in Gmail
            </button>
            {blocked && (
              <span id="gmail-blocked" className="muted" data-testid="gmail-blocked">
                {blocked}
              </span>
            )}
          </div>
        )}
        {openApplication && sentFromDraft && (
          <div className="posting-actions">
            <button type="button" onClick={() => void openInGmail()} disabled={busy}>
              Open in Gmail again
            </button>
          </div>
        )}
      </div>
    </section>
  )
}
