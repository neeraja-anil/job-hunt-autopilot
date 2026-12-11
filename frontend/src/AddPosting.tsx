import { type FormEvent, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { CharacterCount, MAX_DESCRIPTION, MAX_URL } from './CharacterCount'
import { DROP_REASON_LABELS, problemText, STAGE_LABELS, WORK_MODE_LABELS, WORK_MODES } from './format'
import { type Notice } from './postingActions'
import { NoticeLine } from './PostingList'
import { markProcessing } from './processing'

type Answer = components['schemas']['IntakeStarted']
type WorkMode = components['schemas']['InboxPosting']['workMode']

type Fields = {
  url: string
  title: string
  company: string
  location: string
  workMode: WorkMode
  salaryText: string
  description: string
}

const EMPTY: Fields = {
  url: '',
  title: '',
  company: '',
  location: '',
  workMode: 'UNKNOWN',
  salaryText: '',
  description: '',
}

function blankToNull(value: string): string | null {
  return value.trim() ? value : null
}

const ALREADY_IN_APP = "This job is already in the app; your pasted details weren't used."

/** What the app did with the paste, in words. */
function outcomeText(answer: Answer): string {
  const running = answer.runId != null
  switch (answer.outcome) {
    case 'CREATED':
      return running
        ? 'Added. It is being scored now; its contacts and email draft follow.'
        : 'Added. The next Run scores it.'
    case 'ALREADY_SEEN':
      if (running) return 'This job is already in the app; your description was added and it will be scored now.'
      return answer.stage === 'DROPPED' ? `${ALREADY_IN_APP} ${droppedText(answer)}` : ALREADY_IN_APP
    case 'ALREADY_LISTED':
      return `${ALREADY_IN_APP} (${STAGE_LABELS[answer.stage]}.)`
    case 'SEEN_EARLIER':
      return `${ALREADY_IN_APP} ${droppedText(answer)}`
    case 'UPDATED':
      return running
        ? 'Your description was added; it will be scored now.'
        : 'Your description was added; the next Run scores it.'
  }
}

/** "Seen earlier (below the score threshold)." */
function droppedText(answer: Answer): string {
  return `Seen earlier (${answer.dropReason ? DROP_REASON_LABELS[answer.dropReason].toLowerCase() : 'dropped'}).`
}

/**
 * "Add a posting" (`#/add`): a job found by hand, such as through a LinkedIn, Naukri or Indeed checklist link, pasted
 * as its URL (optional), the fields filled in and its description copied. Nothing is fetched from the URL. The answer
 * says what was done, links to the posting, and offers Restore for one the app dropped earlier.
 */
export function AddPosting() {
  const [fields, setFields] = useState<Fields>(EMPTY)
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState<Notice | null>(null)
  const [answer, setAnswer] = useState<Answer | null>(null)
  const [restoring, setRestoring] = useState(false)

  function text(name: keyof Fields) {
    return (event: { target: { value: string } }) => setFields((current) => ({ ...current, [name]: event.target.value }))
  }

  const incomplete = !fields.title.trim() || !fields.company.trim() || !fields.description.trim()
  const urlTooLong = fields.url.trim().length > MAX_URL
  const descriptionTooLong = fields.description.length > MAX_DESCRIPTION

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (incomplete || urlTooLong || descriptionTooLong) return
    setBusy(true)
    setNotice(null)
    setAnswer(null)
    try {
      const result = await api.POST('/api/postings/intake', {
        body: {
          url: blankToNull(fields.url),
          title: fields.title,
          company: fields.company,
          location: blankToNull(fields.location),
          workMode: fields.workMode,
          salaryText: blankToNull(fields.salaryText),
          description: fields.description,
        },
      })
      if (result.data) {
        if (result.data.runId) markProcessing(result.data.postingId)
        setAnswer(result.data)
        setFields(EMPTY)
      } else setNotice({ tone: 'error', text: problemText(result.error, result.response.status) })
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not add the posting: ${String(err)}` })
    } finally {
      setBusy(false)
    }
  }

  async function restore(postingId: string) {
    setRestoring(true)
    try {
      const result = await api.POST('/api/postings/{id}/restore', { params: { path: { id: postingId } } })
      if (result.response.status === 202) {
        if (result.data?.id) markProcessing(postingId)
        window.location.hash = `#/posting/${postingId}`
      } else {
        setNotice({ tone: 'warn', text: problemText(result.error, result.response.status) })
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not restore the posting: ${String(err)}` })
    } finally {
      setRestoring(false)
    }
  }

  return (
    <section aria-labelledby="add-heading" className="add-posting">
      <h2 id="add-heading">Add a posting</h2>
      <p className="muted">
        Found a job by hand, such as through a LinkedIn, Naukri or Indeed link? Paste it here: it is scored, its
        contacts found and its email drafted right away. Nothing is fetched from the URL, so fill in the fields and
        copy the full description from the posting.
      </p>
      {answer && (
        <div className="intake-answer" role="status" data-testid="intake-answer">
          <p className={answer.stage === 'DROPPED' ? 'warn' : 'up'}>{outcomeText(answer)}</p>
          <div className="posting-actions">
            <a href={`#/posting/${answer.postingId}`}>Open the posting</a>
            {answer.stage === 'DROPPED' && (
              <button type="button" onClick={() => void restore(answer.postingId)} disabled={restoring}>
                Restore
              </button>
            )}
          </div>
        </div>
      )}
      <NoticeLine notice={notice} />
      <form className="draft-form paste-form" onSubmit={(event) => void submit(event)}>
        <label>
          URL{' '}
          <input
            type="url"
            value={fields.url}
            onChange={text('url')}
            placeholder="https://… (optional)"
            autoComplete="off"
          />
        </label>
        {urlTooLong && (
          <p className="down" role="alert">
            The URL is longer than {MAX_URL.toLocaleString('en-IN')} characters; shorten it to submit.
          </p>
        )}
        <label>
          Title <input value={fields.title} onChange={text('title')} maxLength={300} required autoComplete="off" />
        </label>
        <label>
          Company{' '}
          <input value={fields.company} onChange={text('company')} maxLength={300} required autoComplete="off" />
        </label>
        <label>
          Location <input value={fields.location} onChange={text('location')} maxLength={300} autoComplete="off" />
        </label>
        <label>
          Work mode{' '}
          <select
            value={fields.workMode}
            onChange={(event) => setFields((current) => ({ ...current, workMode: event.target.value as WorkMode }))}
          >
            {WORK_MODES.map((mode) => (
              <option key={mode} value={mode}>
                {WORK_MODE_LABELS[mode]}
              </option>
            ))}
          </select>
        </label>
        <label>
          Salary{' '}
          <input
            value={fields.salaryText}
            onChange={text('salaryText')}
            placeholder="As stated, such as “8–12 LPA” (optional)"
            maxLength={200}
            autoComplete="off"
          />
        </label>
        <label>
          Description{' '}
          <textarea
            value={fields.description}
            onChange={text('description')}
            rows={14}
            required
            placeholder="The full description, as copied from the posting"
          />
        </label>
        <CharacterCount length={fields.description.length} max={MAX_DESCRIPTION} />
        <p className="muted">Title, company and description are required.</p>
        <div className="posting-actions">
          <button type="submit" disabled={busy || incomplete || urlTooLong || descriptionTooLong}>
            Add posting
          </button>
        </div>
      </form>
    </section>
  )
}
