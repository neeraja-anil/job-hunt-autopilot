import { type FormEvent, useRef, useState } from 'react'
import { api } from './api/client'
import { formatIst, formatIstDate, problemText } from './format'
import type { Notice } from './postingActions'
import { NoticeLine } from './PostingList'
import { formatSize, MAX_RESUME_BYTES, resumeHref, useResumeVersions } from './resumes'

/**
 * The resume versions (`#/resumes`, CAP-8): upload a PDF with an optional label, and every stored version newest
 * first, each opening its PDF. A stored version never changes, so there is no edit or remove; uploading the same file
 * again keeps the version already stored.
 */
export function Resumes() {
  const { state, reload } = useResumeVersions()
  const [file, setFile] = useState<File | null>(null)
  const [label, setLabel] = useState('')
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState<Notice | null>(null)
  const fileInput = useRef<HTMLInputElement>(null)

  async function upload(event: FormEvent) {
    event.preventDefault()
    if (!file) return
    if (file.size > MAX_RESUME_BYTES) {
      setNotice({ tone: 'error', text: 'The file is larger than 10 MB.' })
      return
    }
    const chosen = file
    const typed = label.trim()
    const latest = state.kind === 'ready' ? state.versions[0]?.hash : undefined
    setBusy(true)
    try {
      const result = await api.POST('/api/resumes', {
        // The generated type describes the multipart fields; the body sent is the FormData built below.
        body: { file: '', label: typed || undefined },
        bodySerializer: () => {
          const form = new FormData()
          form.append('file', chosen)
          if (typed) form.append('label', typed)
          return form
        },
      })
      const status = result.response.status
      if (result.data) {
        const stored = result.data
        setNotice(
          status === 201
            ? { tone: 'ok', text: `Stored “${stored.label}”; it is your latest version.` }
            : latest !== undefined && latest !== stored.hash
              ? {
                  tone: 'warn',
                  text: `Already stored as “${stored.label}” (${formatIstDate(stored.uploadedAt)}); it is not your latest version.`,
                }
              : { tone: 'warn', text: `This file is already stored as “${stored.label}”; nothing changed.` },
        )
        setFile(null)
        setLabel('')
        if (fileInput.current) fileInput.current.value = ''
        reload()
      } else {
        setNotice({ tone: 'error', text: problemText(result.error, status) })
      }
    } catch (err: unknown) {
      setNotice({ tone: 'error', text: `Could not upload: ${String(err)}` })
    } finally {
      setBusy(false)
    }
  }

  return (
    <section aria-labelledby="resumes-heading" className="resumes">
      <h2 id="resumes-heading">Resumes</h2>
      <p className="muted">
        Every resume you upload is kept as it is, for good, so each application opens exactly the file it was sent
        with. To change a resume, upload the new file: it becomes the latest version.
      </p>
      <NoticeLine notice={notice} />
      <form className="contact-form resume-upload" onSubmit={(event) => void upload(event)}>
        <label>
          PDF{' '}
          <input
            ref={fileInput}
            type="file"
            accept="application/pdf,.pdf"
            required
            onChange={(event) => setFile(event.target.files?.[0] ?? null)}
          />
        </label>
        <label>
          Label{' '}
          <input
            value={label}
            onChange={(event) => setLabel(event.target.value)}
            maxLength={100}
            placeholder="The file name when blank"
            autoComplete="off"
          />
        </label>
        <p className="muted">A PDF of at most 10 MB.</p>
        <div className="posting-actions">
          <button type="submit" disabled={busy || !file}>
            {busy ? 'Uploading…' : 'Upload'}
          </button>
        </div>
      </form>
      {state.kind === 'loading' && <p>Loading resumes…</p>}
      {state.kind === 'error' && (
        <p role="alert" className="down">
          Resumes unavailable: {state.message}
        </p>
      )}
      {state.kind === 'ready' && state.versions.length === 0 && (
        <p className="empty" data-testid="empty">
          No resumes yet.
        </p>
      )}
      {state.kind === 'ready' && state.versions.length > 0 && (
        <ul className="posting-list" aria-label="Resume versions">
          {state.versions.map((version, index) => (
            <li key={version.hash} data-testid="resume">
              <div className="posting-heading">
                <h3 className="posting-title">
                  <a href={resumeHref(version.hash)} target="_blank" rel="noopener noreferrer">
                    {version.label}
                  </a>
                </h3>
                {index === 0 && <span className="badge">Latest</span>}
              </div>
              <p className="posting-facts muted">
                {version.fileName} · {formatSize(version.sizeBytes)} · uploaded{' '}
                <time dateTime={version.uploadedAt}>{formatIst(version.uploadedAt)}</time> ·{' '}
                <a href={resumeHref(version.hash)} target="_blank" rel="noopener noreferrer">
                  Open
                </a>
              </p>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
