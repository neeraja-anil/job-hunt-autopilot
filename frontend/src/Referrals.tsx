import { type FormEvent, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatIst, problemText } from './format'
import { NoticeLine } from './PostingList'
import type { Notice } from './postingActions'

type Detail = components['schemas']['InboxPostingDetail']
type Candidate = components['schemas']['InboxReferralCandidate']
type ReferralDraft = components['schemas']['InboxReferralDraft']
type CandidateRequest = components['schemas']['ReferralCandidateRequest']
type ReferralState = Candidate['state']

/** LinkedIn's connection-note limit, as the backend checks it. */
const MAX_NOTE = 199

const STATES: readonly ReferralState[] = ['PICKED', 'NOTE_SENT', 'CONNECTED', 'MESSAGE_SENT', 'REFERRED', 'DECLINED']

const STATE_LABELS: Record<ReferralState, string> = {
  PICKED: 'Picked',
  NOTE_SENT: 'Note sent',
  CONNECTED: 'Connected',
  MESSAGE_SENT: 'Message sent',
  REFERRED: 'Referred',
  DECLINED: 'Declined',
}

const ENGINE_LABELS: Record<ReferralDraft['engine'], string> = {
  FREE: 'the fact that best matches the posting’s skills',
  CLAUDE: 'a match point by Claude, checked against your profile',
}

type Fields = { name: string; role: string; profileUrl: string; notes: string }

const EMPTY: Fields = { name: '', role: '', profileUrl: '', notes: '' }

function fieldsOf(candidate: Candidate): Fields {
  return {
    name: candidate.name,
    role: candidate.role ?? '',
    profileUrl: candidate.profileUrl ?? '',
    notes: candidate.notes ?? '',
  }
}

/** Blank fields are sent as absent; the backend checks the rest and says what is wrong. */
function request(fields: Fields): CandidateRequest {
  const value = (text: string) => (text.trim() === '' ? null : text.trim())
  return {
    name: fields.name.trim(),
    role: value(fields.role),
    profileUrl: value(fields.profileUrl),
    notes: value(fields.notes),
  }
}

/** A profile link only when it is https, so a typed link can never run script. */
function httpsHref(url: string): string | null {
  try {
    const parsed = new URL(url)
    return parsed.protocol === 'https:' ? parsed.href : null
  } catch {
    return null
  }
}

type Write = (call: () => Promise<{ error?: unknown; response: Response }>, done: string) => Promise<boolean>

/**
 * The posting's Referrals section (CAP-6): the two LinkedIn People searches ("People you know there", "Engineers
 * there") to open by hand, a form to add the person found, and each person picked with their state, a connection note
 * (at most 199 characters) and a follow-up message to copy. Nothing is sent and LinkedIn is never requested: the user
 * pastes the texts into LinkedIn and sets the state. Candidate writes go to `contacts`, draft writes to `drafting`;
 * each one ends by calling `refresh`, since the detail is read through the inbox.
 */
export function Referrals({ detail, refresh }: { detail: Detail; refresh: () => void }) {
  const { posting, referrals } = detail
  const { editable, candidates, searchLinks, candidatesRemoved } = referrals
  const [notice, setNotice] = useState<Notice | null>(null)
  const [busy, setBusy] = useState(false)

  if (!editable && candidates.length === 0 && !candidatesRemoved) return null

  const write: Write = async (call, done) => {
    setBusy(true)
    try {
      const result = await call()
      const status = result.response.status
      if (status >= 200 && status < 300) {
        setNotice({ tone: 'ok', text: done })
        refresh()
        return true
      }
      setNotice({ tone: status === 409 ? 'warn' : 'error', text: problemText(result.error, status) })
      if (status === 409 || status === 404) refresh()
      return false
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not save: ${String(err)}` })
      return false
    } finally {
      setBusy(false)
    }
  }

  const add = (fields: Fields) =>
    write(
      () =>
        api.POST('/api/contacts/postings/{postingId}/referrals', {
          params: { path: { postingId: posting.id } },
          body: request(fields),
        }),
      `${fields.name.trim()} added; the note and message are below.`,
    )

  return (
    <section aria-labelledby="referrals-heading" className="contacts referrals">
      <h3 id="referrals-heading">Referrals</h3>
      <NoticeLine notice={notice} />
      {candidates.length === 0 && candidatesRemoved && (
        <p className="muted" data-testid="referrals-removed">
          Referral candidates were removed after 90 days.
        </p>
      )}
      {searchLinks.length > 0 && (
        <div className="people-links">
          <p className="muted">Find someone at {posting.company} who could refer you, then add them below:</p>
          <ul>
            {searchLinks.map((link) => (
              <li key={link.url}>
                <a href={link.url} target="_blank" rel="noopener noreferrer">
                  {link.label}
                </a>
              </li>
            ))}
          </ul>
        </div>
      )}
      {candidates.length > 0 && (
        <ul className="contact-list" aria-label="Referral candidates">
          {candidates.map((candidate) => (
            <li key={candidate.id}>
              <CandidateRow candidate={candidate} editable={editable} busy={busy} write={write} />
            </li>
          ))}
        </ul>
      )}
      {editable && (
        <details className="add-contact" open={candidates.length === 0}>
          <summary>Add a person</summary>
          <CandidateForm initial={EMPTY} submitLabel="Add and draft" busy={busy} onSubmit={add} clearOnSuccess />
        </details>
      )}
    </section>
  )
}

function CandidateRow({
  candidate,
  editable,
  busy,
  write,
}: {
  candidate: Candidate
  editable: boolean
  busy: boolean
  write: Write
}) {
  const [editing, setEditing] = useState(false)
  const profileHref = candidate.profileUrl ? httpsHref(candidate.profileUrl) : null
  const path = { params: { path: { candidateId: candidate.id } } }

  const setState = (state: ReferralState) =>
    void write(
      () => api.PUT('/api/contacts/referrals/{candidateId}/state', { ...path, body: { state } }),
      `${candidate.name}: ${STATE_LABELS[state]}.`,
    )

  const remove = () => {
    if (!window.confirm(`Delete ${candidate.name}? Their note and message will no longer be shown.`)) return
    void write(() => api.DELETE('/api/contacts/referrals/{candidateId}', path), `${candidate.name} deleted.`)
  }

  const redraft = () => {
    if (candidate.draft?.edited && !window.confirm('Draft the note and message again? Your edits are dropped.')) return
    void write(
      () => api.POST('/api/drafting/referrals/{candidateId}/draft', path),
      'The note and message were drafted again.',
    )
  }

  if (editing) {
    return (
      <CandidateForm
        initial={fieldsOf(candidate)}
        submitLabel="Save"
        busy={busy}
        onSubmit={(fields) =>
          write(
            () => api.PUT('/api/contacts/referrals/{candidateId}', { ...path, body: request(fields) }),
            `${fields.name.trim()} saved.`,
          ).then((saved) => {
            if (saved) setEditing(false)
            return saved
          })
        }
        onCancel={() => setEditing(false)}
      />
    )
  }

  return (
    <div className="contact referral" data-testid="referral-candidate">
      <p>
        <strong>{candidate.name}</strong>
        {candidate.role && <> · {candidate.role}</>}
        {profileHref && (
          <>
            {' · '}
            <a href={profileHref} target="_blank" rel="noopener noreferrer">
              Open profile
            </a>
          </>
        )}
      </p>
      {candidate.notes && <p className="muted referral-notes">{candidate.notes}</p>}
      <p>
        <label>
          State{' '}
          <select
            value={candidate.state}
            onChange={(event) => setState(event.target.value as ReferralState)}
            disabled={busy || !editable}
          >
            {STATES.map((state) => (
              <option key={state} value={state}>
                {STATE_LABELS[state]}
              </option>
            ))}
          </select>
        </label>{' '}
        <span className="muted">
          since <time dateTime={candidate.stateChangedAt}>{formatIst(candidate.stateChangedAt)}</time>
        </span>
      </p>
      {candidate.draft ? (
        <ReferralDraftForm
          key={candidate.draft.id}
          candidate={candidate}
          draft={candidate.draft}
          editable={editable}
          busy={busy}
          write={write}
        />
      ) : (
        <p className="warn">The note and message could not be drafted.</p>
      )}
      {editable && (
        <div className="posting-actions">
          <button type="button" onClick={() => setEditing(true)} disabled={busy}>
            Edit
          </button>
          <button type="button" onClick={redraft} disabled={busy}>
            {candidate.draft ? 'Draft again' : 'Draft'}
          </button>
          <button type="button" onClick={remove} disabled={busy} aria-label={`Delete ${candidate.name}`}>
            Delete
          </button>
        </div>
      )}
    </div>
  )
}

type Saved = { note: string; message: string; edited: boolean }

function savedOf(draft: ReferralDraft): Saved {
  return { note: draft.note ?? '', message: draft.message, edited: draft.edited }
}

/** The note and message to copy: editable (Save keeps the generated text beside the edit, Reset goes back to it). */
function ReferralDraftForm({
  candidate,
  draft,
  editable,
  busy,
  write,
}: {
  candidate: Candidate
  draft: ReferralDraft
  editable: boolean
  busy: boolean
  write: Write
}) {
  const [saved, setSaved] = useState<Saved>(() => savedOf(draft))
  const [note, setNote] = useState(saved.note)
  const [message, setMessage] = useState(saved.message)
  const [copied, setCopied] = useState<string | null>(null)

  const dirty = note !== saved.note || message !== saved.message
  // A refresh that brings other text (a new greeting after a rename, say) replaces the form unless it is edited.
  const fresh = savedOf(draft)
  if (fresh.note !== saved.note || fresh.message !== saved.message || fresh.edited !== saved.edited) {
    setSaved(fresh)
    if (!dirty) {
      setNote(fresh.note)
      setMessage(fresh.message)
    }
  }

  const path = { params: { path: { candidateId: candidate.id } } }
  const noteTooLong = note.trim().length > MAX_NOTE
  const canSave = editable && dirty && note.trim() !== '' && message.trim() !== '' && !noteTooLong

  async function copy(what: string, text: string) {
    try {
      await navigator.clipboard.writeText(text)
      setCopied(what)
    } catch {
      setCopied(null)
      window.alert('Could not copy; select the text and copy it by hand.')
    }
  }

  const save = () =>
    void write(
      () => api.PUT('/api/drafting/referrals/{candidateId}/draft', { ...path, body: { note, message } }),
      'Note and message saved.',
    )

  const reset = () => {
    if (!saved.edited) {
      setNote(saved.note)
      setMessage(saved.message)
      return
    }
    if (!window.confirm('Go back to the generated note and message? Your edits are dropped.')) return
    void write(
      () => api.DELETE('/api/drafting/referrals/{candidateId}/draft/edits', path),
      'Back to the generated note and message.',
    )
  }

  const noteId = `referral-note-${candidate.id}`
  const messageId = `referral-message-${candidate.id}`
  return (
    <div className="draft-form referral-draft">
      <p className="muted">
        Made <time dateTime={draft.createdAt}>{formatIst(draft.createdAt)}</time> from {ENGINE_LABELS[draft.engine]}
        {saved.edited && ' · edited by you'}. Paste them into LinkedIn yourself; nothing is sent from here.
      </p>
      {draft.noteProblem && !draft.note && (
        <p className="warn" data-testid="note-problem">
          {draft.noteProblem}.
        </p>
      )}
      <label htmlFor={noteId}>Connection note</label>
      <textarea
        id={noteId}
        value={note}
        onChange={(event) => setNote(event.target.value)}
        rows={4}
        disabled={busy}
        readOnly={!editable}
      />
      <p className={noteTooLong ? 'down' : 'muted'} role={noteTooLong ? 'alert' : undefined} data-testid="note-count">
        {note.trim().length} / {MAX_NOTE} characters
        {noteTooLong && ` — ${note.trim().length - MAX_NOTE} too many for LinkedIn.`}{' '}
        <button
          type="button"
          className="link-button"
          onClick={() => void copy('note', note.trim())}
          disabled={note.trim() === '' || noteTooLong}
        >
          {copied === 'note' ? 'Copied' : 'Copy note'}
        </button>
      </p>
      <label htmlFor={messageId}>Message after they connect</label>
      <textarea
        id={messageId}
        value={message}
        onChange={(event) => setMessage(event.target.value)}
        rows={12}
        disabled={busy}
        readOnly={!editable}
      />
      <p>
        <button
          type="button"
          className="link-button"
          onClick={() => void copy('message', message)}
          disabled={message.trim() === ''}
        >
          {copied === 'message' ? 'Copied' : 'Copy message'}
        </button>
      </p>
      {editable && (
        <div className="posting-actions">
          <button type="button" onClick={save} disabled={busy || !canSave}>
            Save
          </button>
          <button type="button" onClick={reset} disabled={busy || (!dirty && !saved.edited)}>
            Reset
          </button>
        </div>
      )}
    </div>
  )
}

function CandidateForm({
  initial,
  submitLabel,
  busy,
  onSubmit,
  onCancel,
  clearOnSuccess = false,
}: {
  initial: Fields
  submitLabel: string
  busy: boolean
  onSubmit: (fields: Fields) => Promise<boolean>
  onCancel?: () => void
  clearOnSuccess?: boolean
}) {
  const [fields, setFields] = useState<Fields>(initial)

  function change(name: keyof Fields) {
    return (event: { target: { value: string } }) => setFields((current) => ({ ...current, [name]: event.target.value }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (fields.name.trim() === '') return
    const saved = await onSubmit(fields)
    if (saved && clearOnSuccess) setFields(EMPTY)
  }

  return (
    <form className="contact-form" onSubmit={(event) => void submit(event)}>
      <label>
        Name <input value={fields.name} onChange={change('name')} maxLength={200} required autoComplete="off" />
      </label>
      <label>
        Role <input value={fields.role} onChange={change('role')} maxLength={200} autoComplete="off" />
      </label>
      <label>
        Profile link{' '}
        <input
          type="url"
          value={fields.profileUrl}
          onChange={change('profileUrl')}
          placeholder="https://www.linkedin.com/in/…"
          maxLength={2000}
          autoComplete="off"
        />
      </label>
      <label>
        Notes <input value={fields.notes} onChange={change('notes')} maxLength={2000} autoComplete="off" />
      </label>
      <div className="posting-actions">
        <button type="submit" disabled={busy || fields.name.trim() === ''}>
          {submitLabel}
        </button>
        {onCancel && (
          <button type="button" onClick={onCancel} disabled={busy}>
            Cancel
          </button>
        )}
      </div>
    </form>
  )
}
