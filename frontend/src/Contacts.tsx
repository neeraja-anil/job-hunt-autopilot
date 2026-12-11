import { type FormEvent, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { qualifying, sourceName } from './format'
import { NoticeLine } from './PostingList'
import type { Notice } from './postingActions'

type Detail = components['schemas']['InboxPostingDetail']
type Contact = components['schemas']['InboxContact']
type ContactRequest = components['schemas']['ContactRequest']
type Origin = Contact['origin']

const ORIGIN_LABELS: Record<Origin, string> = {
  PUBLISHED: 'Published by',
  EXTRACTED: 'Found in the description',
  USER: 'Added by you',
}

type Fields = { name: string; role: string; profileUrl: string; email: string; phone: string }

const EMPTY: Fields = { name: '', role: '', profileUrl: '', email: '', phone: '' }

function fieldsOf(contact: Contact): Fields {
  return {
    name: contact.name ?? '',
    role: contact.role ?? '',
    profileUrl: contact.profileUrl ?? '',
    email: contact.email ?? '',
    phone: contact.phone ?? '',
  }
}

/** Blank fields are sent as absent; the backend checks the rest and says what is wrong. */
function request(fields: Fields): ContactRequest {
  const value = (text: string) => (text.trim() === '' ? null : text.trim())
  return {
    name: value(fields.name),
    role: value(fields.role),
    profileUrl: value(fields.profileUrl),
    email: value(fields.email),
    phone: value(fields.phone),
  }
}

/** A profile link only when it is https, so a typed or extracted link can never run script. */
function httpsHref(url: string): string | null {
  try {
    const parsed = new URL(url)
    return parsed.protocol === 'https:' ? parsed.href : null
  } catch {
    return null
  }
}

function problemText(error: unknown, status: number): string {
  const detail = (error as { detail?: unknown } | undefined)?.detail
  return typeof detail === 'string' && detail ? detail : `HTTP ${status}`
}

/**
 * The posting's hiring contacts (CAP-4): what the sources published, what was found in the description and what the
 * user added, the LinkedIn People searches to find someone, a form to add a contact, and "Not found". Emails and
 * phones are plain text to copy, never mailto:, tel: or WhatsApp links. Writes go to `contacts`; each one ends by
 * calling `refresh`, since the detail is read through the inbox.
 */
export function Contacts({ detail, refresh }: { detail: Detail; refresh: () => void }) {
  const { posting, contacts, peopleSearchLinks } = detail
  const editable = qualifying(posting.stage)
  const [notice, setNotice] = useState<Notice | null>(null)
  const [busy, setBusy] = useState(false)
  const [editing, setEditing] = useState<string | null>(null)

  if (!editable && contacts.length === 0 && !posting.contactsNotFound && !detail.contactsRemoved) return null

  /** Runs one write; true when it succeeded. */
  async function write(
    call: () => Promise<{ error?: unknown; response: Response }>,
    done: string,
  ): Promise<boolean> {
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
        api.POST('/api/contacts/postings/{postingId}/contacts', {
          params: { path: { postingId: posting.id } },
          body: request(fields),
        }),
      'Contact added.',
    )

  const edit = (contact: Contact, fields: Fields) =>
    write(
      () => api.PUT('/api/contacts/{contactId}', { params: { path: { contactId: contact.id } }, body: request(fields) }),
      'Contact saved.',
    ).then((saved) => {
      if (saved) setEditing(null)
      return saved
    })

  const remove = (contact: Contact) => {
    const what = contact.name ?? contact.email ?? contact.phone ?? contact.profileUrl ?? 'this contact'
    if (!window.confirm(`Delete ${what}? A published or found contact is not added back by a later Run.`)) return
    void write(
      () => api.DELETE('/api/contacts/{contactId}', { params: { path: { contactId: contact.id } } }),
      'Contact deleted.',
    )
  }

  const setNotFound = (notFound: boolean) =>
    void write(
      () =>
        notFound
          ? api.PUT('/api/contacts/postings/{postingId}/not-found', { params: { path: { postingId: posting.id } } })
          : api.DELETE('/api/contacts/postings/{postingId}/not-found', { params: { path: { postingId: posting.id } } }),
      notFound ? 'Marked “not found”.' : '“Not found” undone.',
    )

  return (
    <section aria-labelledby="contacts-heading" className="contacts">
      <h3 id="contacts-heading">Contacts</h3>
      <NoticeLine notice={notice} />
      {posting.contactsNotFound && (
        <p className="warn" data-testid="contacts-not-found">
          You marked that no contact could be found.{' '}
          {editable && (
            <button type="button" className="link-button" onClick={() => setNotFound(false)} disabled={busy}>
              Undo
            </button>
          )}
        </p>
      )}
      {contacts.length === 0 && detail.contactsRemoved && (
        <p className="muted" data-testid="contacts-removed">
          Contact details were removed after 90 days.
        </p>
      )}
      {contacts.length === 0 ? (
        !posting.contactsNotFound &&
        !detail.contactsRemoved && <p className="muted">No contact recorded yet.</p>
      ) : (
        <ul className="contact-list">
          {contacts.map((contact) =>
            editing === contact.id ? (
              <li key={contact.id}>
                <ContactForm
                  initial={fieldsOf(contact)}
                  submitLabel="Save"
                  busy={busy}
                  onSubmit={(fields) => edit(contact, fields)}
                  onCancel={() => setEditing(null)}
                />
              </li>
            ) : (
              <li key={contact.id}>
                <ContactCard contact={contact} />
                {editable && (
                  <div className="posting-actions">
                    <button type="button" onClick={() => setEditing(contact.id)} disabled={busy}>
                      Edit
                    </button>
                    <button
                      type="button"
                      onClick={() => remove(contact)}
                      disabled={busy}
                      aria-label={`Delete contact ${contact.name ?? contact.email ?? contact.phone ?? ''}`.trim()}
                    >
                      Delete
                    </button>
                  </div>
                )}
              </li>
            ),
          )}
        </ul>
      )}
      {peopleSearchLinks.length > 0 && (
        <div className="people-links">
          <p className="muted">Find someone on LinkedIn, then add them below:</p>
          <ul>
            {peopleSearchLinks.map((link) => (
              <li key={link.url}>
                <a href={link.url} target="_blank" rel="noopener noreferrer">
                  {link.label} at {posting.company}
                </a>
              </li>
            ))}
          </ul>
        </div>
      )}
      {editable && (
        <>
          <details className="add-contact">
            <summary>Add a contact</summary>
            <ContactForm initial={EMPTY} submitLabel="Add contact" busy={busy} onSubmit={add} clearOnSuccess />
          </details>
          {!posting.contactsNotFound && contacts.length === 0 && (
            <div className="posting-actions">
              <button type="button" onClick={() => setNotFound(true)} disabled={busy}>
                Not found
              </button>
            </div>
          )}
        </>
      )}
    </section>
  )
}

/** One contact: where it came from, then its fields. Email and phone are plain text, never links. */
function ContactCard({ contact }: { contact: Contact }) {
  const profileHref = contact.profileUrl ? httpsHref(contact.profileUrl) : null
  return (
    <div className="contact" data-testid="contact">
      <p className="contact-origin muted">
        {ORIGIN_LABELS[contact.origin]}
        {contact.origin === 'PUBLISHED' && contact.sourceName && <> {sourceName(contact.sourceName)}</>}
      </p>
      {(contact.name || contact.role) && (
        <p>
          {contact.name && <strong>{contact.name}</strong>}
          {contact.name && contact.role && ' · '}
          {contact.role}
        </p>
      )}
      {contact.email && (
        <p>
          Email: <span className="contact-value">{contact.email}</span>
        </p>
      )}
      {contact.phone && (
        <p>
          Phone: <span className="contact-value">{contact.phone}</span>
        </p>
      )}
      {contact.profileUrl && (
        <p>
          Profile:{' '}
          {profileHref ? (
            <a href={profileHref} target="_blank" rel="noopener noreferrer">
              {contact.profileUrl}
            </a>
          ) : (
            <span className="contact-value">{contact.profileUrl}</span>
          )}
        </p>
      )}
    </div>
  )
}

function ContactForm({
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
  const empty = Object.values(fields).every((value) => value.trim() === '')

  function change(name: keyof Fields) {
    return (event: { target: { value: string } }) => setFields((current) => ({ ...current, [name]: event.target.value }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (empty) return
    const saved = await onSubmit(fields)
    if (saved && clearOnSuccess) setFields(EMPTY)
  }

  return (
    <form className="contact-form" onSubmit={(event) => void submit(event)}>
      <label>
        Name <input value={fields.name} onChange={change('name')} maxLength={200} autoComplete="off" />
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
        Email{' '}
        <input type="email" value={fields.email} onChange={change('email')} maxLength={320} autoComplete="off" />
      </label>
      <label>
        Phone <input type="text" value={fields.phone} onChange={change('phone')} maxLength={200} autoComplete="off" />
      </label>
      <p className="muted">Give at least one of these.</p>
      <div className="posting-actions">
        <button type="submit" disabled={busy || empty}>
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
