import { type FormEvent, useState } from 'react'
import { type ApplicationFormFields, emptyFields, type WorkMode } from './applicationFields'
import {
  APPLICATION_STATUS_LABELS,
  APPLICATION_STATUSES,
  type ApplicationStatus,
  CHANNEL_LABELS,
  type Channel,
  CHANNELS,
  formatIstDate,
  todayIst,
  WORK_MODE_LABELS,
  WORK_MODES,
} from './format'
import { useResumeVersions } from './resumes'

/**
 * An application's fields, for adding one (with its status) or editing one (without). Company and role are required;
 * ticking "Not found" hides the contact fields, and the request then sends none of them. The resume sent is chosen
 * from the stored versions, or none: a new application starts on the latest version until another is picked; an
 * edit starts on the application's own.
 */
export function ApplicationForm({
  initial,
  withStatus,
  submitLabel,
  busy,
  onSubmit,
  onCancel,
}: {
  initial: ApplicationFormFields
  withStatus: boolean
  submitLabel: string
  busy: boolean
  onSubmit: (fields: ApplicationFormFields) => Promise<boolean>
  onCancel?: () => void
}) {
  const [fields, setFields] = useState<ApplicationFormFields>(initial)
  const { state: resumes } = useResumeVersions()
  // Until the user picks one, a new application's resume follows the latest stored version.
  const [resumePicked, setResumePicked] = useState(!withStatus)
  const versions = resumes.kind === 'ready' ? resumes.versions : []
  // While the versions load, submitting waits; if they cannot be loaded, the request leaves the resume out.
  const resumeHash =
    resumes.kind === 'error' ? undefined : resumePicked ? fields.resumeHash : (versions[0]?.hash ?? '')
  const incomplete = fields.company.trim() === '' || fields.title.trim() === ''

  function set<K extends keyof ApplicationFormFields>(name: K, value: ApplicationFormFields[K]) {
    setFields((current) => ({ ...current, [name]: value }))
  }

  function text(
    name: 'company' | 'title' | 'jobUrl' | 'location' | 'contactName' | 'contactRole' | 'contactEmail' | 'contactPhone',
  ) {
    return (event: { target: { value: string } }) => set(name, event.target.value)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (incomplete || resumes.kind === 'loading') return
    const saved = await onSubmit({ ...fields, resumeHash })
    if (saved && withStatus) {
      setFields(emptyFields())
      setResumePicked(false)
    }
  }

  const notFound = fields.contactNotFound
  return (
    <form className="contact-form application-form" onSubmit={(event) => void submit(event)}>
      <label>
        Company <input value={fields.company} onChange={text('company')} maxLength={200} required autoComplete="off" />
      </label>
      <label>
        Role <input value={fields.title} onChange={text('title')} maxLength={300} required autoComplete="off" />
      </label>
      {withStatus && (
        <label>
          Status{' '}
          <select value={fields.status} onChange={(event) => set('status', event.target.value as ApplicationStatus)}>
            {APPLICATION_STATUSES.map((status) => (
              <option key={status} value={status}>
                {APPLICATION_STATUS_LABELS[status]}
              </option>
            ))}
          </select>
        </label>
      )}
      <label>
        Job link{' '}
        <input
          type="url"
          value={fields.jobUrl}
          onChange={text('jobUrl')}
          placeholder="https://…"
          maxLength={2000}
          autoComplete="off"
        />
      </label>
      <label>
        Work mode{' '}
        <select value={fields.workMode} onChange={(event) => set('workMode', event.target.value as WorkMode)}>
          {WORK_MODES.map((mode) => (
            <option key={mode} value={mode}>
              {WORK_MODE_LABELS[mode]}
            </option>
          ))}
        </select>
      </label>
      <label>
        Location <input value={fields.location} onChange={text('location')} maxLength={200} autoComplete="off" />
      </label>
      <label>
        Applied on{' '}
        <input
          type="date"
          value={fields.appliedAt}
          max={todayIst()}
          onChange={(event) => set('appliedAt', event.target.value)}
        />
      </label>
      <label>
        Channel{' '}
        <select value={fields.channel} onChange={(event) => set('channel', event.target.value as Channel)}>
          {CHANNELS.map((channel) => (
            <option key={channel} value={channel}>
              {CHANNEL_LABELS[channel]}
            </option>
          ))}
        </select>
      </label>
      <label>
        Resume{' '}
        <select
          value={resumeHash ?? ''}
          onChange={(event) => {
            setResumePicked(true)
            set('resumeHash', event.target.value)
          }}
          disabled={resumes.kind !== 'ready'}
        >
          <option value="">None</option>
          {resumeHash && !versions.some((version) => version.hash === resumeHash) && (
            <option value={resumeHash}>The recorded version</option>
          )}
          {versions.map((version, index) => (
            <option key={version.hash} value={version.hash}>
              {version.label} ({formatIstDate(version.uploadedAt)}){index === 0 ? ' · latest' : ''}
            </option>
          ))}
        </select>
      </label>
      {resumes.kind === 'error' && (
        <p className="warn">Resumes couldn't be loaded; you can choose one later with Edit. ({resumes.message})</p>
      )}
      {resumes.kind === 'ready' && versions.length === 0 && (
        <p className="muted">
          No resume stored yet; <a href="#/resumes">upload one</a>.
        </p>
      )}
      <fieldset className="contact-fields">
        <legend>Hiring contact</legend>
        <label className="checkbox">
          <input
            type="checkbox"
            checked={notFound}
            onChange={(event) => set('contactNotFound', event.target.checked)}
          />{' '}
          Not found
        </label>
        {!notFound && (
          <>
            <label>
              Name{' '}
              <input value={fields.contactName} onChange={text('contactName')} maxLength={200} autoComplete="off" />
            </label>
            <label>
              Role{' '}
              <input value={fields.contactRole} onChange={text('contactRole')} maxLength={200} autoComplete="off" />
            </label>
            <label>
              Email{' '}
              <input
                type="email"
                value={fields.contactEmail}
                onChange={text('contactEmail')}
                maxLength={320}
                autoComplete="off"
              />
            </label>
            <label>
              Phone{' '}
              <input value={fields.contactPhone} onChange={text('contactPhone')} maxLength={50} autoComplete="off" />
            </label>
          </>
        )}
      </fieldset>
      <p className="muted">Company and role are required.</p>
      <div className="posting-actions">
        <button type="submit" disabled={busy || incomplete || resumes.kind === 'loading'}>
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
