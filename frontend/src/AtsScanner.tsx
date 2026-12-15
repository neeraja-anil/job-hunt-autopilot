import { type FormEvent, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import {
  KEYWORD_NOTE,
  KeywordBreakdown,
  ResumeVersionPicker,
  SkillGaps,
  TailoringSuggestions,
  Unscored,
} from './AtsMatch'
import { CharacterCount, MAX_DESCRIPTION } from './CharacterCount'
import { formatIstDate, problemText } from './format'
import { useResumeVersions } from './resumes'

type Scan = components['schemas']['AtsDescriptionScan']
type Check = components['schemas']['AtsFormatCheckView']

/** What was scanned: the description and the version asked for (null: the latest). */
type Inputs = { description: string; resume: string | null }

type ScanState =
  | { kind: 'idle' }
  | { kind: 'scanning' }
  | { kind: 'ready'; scan: Scan; inputs: Inputs }
  | { kind: 'error'; message: string }

const VERDICT_LABELS: Record<NonNullable<Scan['verdict']>, string> = { PASS: 'Pass', NEEDS_WORK: 'Needs work' }

/**
 * Tools → ATS scanner (`#/ats`, CAP-18): any job description, pasted, scanned against a resume version (the latest
 * unless another is picked) as an ATS reads it. It shows the keyword match (missing keywords first, then found, each
 * with its weight, then other skills the description names beyond the vocabulary, then tailoring suggestions from the
 * profile's facts), the resume's five format checks (a failed headings check names the missing sections) and the
 * overall verdict. The pasted text stays in this page: it is sent only to the app's own scan, which never stores or
 * logs it, and the resume is never changed.
 */
export function AtsScanner() {
  const { state: versions } = useResumeVersions()
  const [description, setDescription] = useState('')
  const [picked, setPicked] = useState<string | null>(null)
  const [result, setResult] = useState<ScanState>({ kind: 'idle' })
  const requested = useRef(0)

  const list = versions.kind === 'ready' ? versions.versions : []
  const selected = picked ?? list[0]?.hash ?? ''
  const blank = !description.trim()
  const tooLong = description.length > MAX_DESCRIPTION

  async function scan(event: FormEvent) {
    event.preventDefault()
    if (blank || tooLong) return
    const inputs: Inputs = { description, resume: picked }
    const seq = ++requested.current
    setResult({ kind: 'scanning' })
    try {
      const answer = await api.POST('/api/ats/scan', { body: inputs })
      if (seq !== requested.current) return
      if (answer.data) setResult({ kind: 'ready', scan: answer.data, inputs })
      else setResult({ kind: 'error', message: problemText(answer.error, answer.response.status) })
    } catch (err: unknown) {
      if (seq === requested.current) setResult({ kind: 'error', message: String(err) })
    }
  }

  // The version a scan now would use (null: none is stored), against the one the shown result used.
  const resolved = picked ?? list[0]?.hash ?? null
  const stale =
    result.kind === 'ready' && (result.inputs.description !== description || result.scan.resumeHash !== resolved)
  const scannedVersion =
    result.kind === 'ready' ? list.find((version) => version.hash === result.scan.resumeHash) : undefined

  return (
    <section aria-labelledby="ats-scanner-heading" className="ats-scanner ats-match">
      <h2 id="ats-scanner-heading">ATS scanner</h2>
      <p className="muted">
        Paste any job description to see how a resume version reads to an applicant tracking system: which of the
        description&apos;s keywords it has, and whether its format is ATS-safe. The description is not stored.
      </p>
      <form className="draft-form" onSubmit={(event) => void scan(event)}>
        <label>
          Job description{' '}
          <textarea
            value={description}
            onChange={(event) => setDescription(event.target.value)}
            rows={14}
            placeholder="The full description, as copied from the posting"
          />
        </label>
        <CharacterCount length={description.length} max={MAX_DESCRIPTION} fix="shorten the description to scan." />
        <ResumeVersionPicker versions={list} value={selected} onChange={setPicked} />
        <div className="posting-actions">
          <button type="submit" disabled={blank || tooLong || result.kind === 'scanning'}>
            Scan
          </button>
        </div>
      </form>
      {result.kind === 'scanning' && <p className="muted">Scanning…</p>}
      {result.kind === 'error' && (
        <p role="alert" className="down">
          Scan failed: {result.message}
        </p>
      )}
      {result.kind === 'ready' && (
        <div className="ats-results" role="region" aria-label="Scan results">
          <h3>Results</h3>
          {scannedVersion && (
            <p className="muted" data-testid="ats-scanned-version">
              Scanned against {scannedVersion.label} · {formatIstDate(scannedVersion.uploadedAt)}
            </p>
          )}
          {stale && (
            <p className="warn" data-testid="ats-stale">
              The description or version has changed since this scan; scan again to update it.
            </p>
          )}
          <Results scan={result.scan} />
        </div>
      )}
    </section>
  )
}

function Results({ scan }: { scan: Scan }) {
  if (scan.state === 'SCANNED' && scan.score !== null) {
    return (
      <>
        <p className="ats-score">
          <strong data-testid="ats-score">{scan.score}%</strong> keyword match{' '}
          <span className={scan.pass ? 'up' : 'warn'}>(Keywords: {scan.pass ? 'Pass' : 'Needs work'})</span>{' '}
          <span className="muted">
            (pass mark {scan.passMark}%; weighted over the keywords this description mentions)
          </span>
        </p>
        {scan.verdict && (
          <p className="ats-verdict">
            Verdict:{' '}
            <strong className={scan.verdict === 'PASS' ? 'up' : 'warn'} data-testid="ats-verdict">
              {VERDICT_LABELS[scan.verdict]}
            </strong>{' '}
            <span className="muted">
              (Pass needs a keyword match of {scan.passMark}% or more and every format check passing)
            </span>
          </p>
        )}
        <KeywordBreakdown keywords={scan.keywords} />
        <p className="muted">{KEYWORD_NOTE}</p>
        <SkillGaps skills={scan.skillGaps} />
        <TailoringSuggestions tailoring={scan.tailoring} />
        <FormatChecks checks={scan.checks} />
      </>
    )
  }
  return (
    <>
      <Unscored state={scan.state} />
      {scan.state === 'NO_KNOWN_KEYWORDS' && (
        <>
          <SkillGaps skills={scan.skillGaps} />
          <TailoringSuggestions tailoring={scan.tailoring} />
        </>
      )}
      {scan.checks.length > 0 && <FormatChecks checks={scan.checks} />}
    </>
  )
}

function FormatChecks({ checks }: { checks: Check[] }) {
  return (
    <>
      <h4>Format checks</h4>
      <ul className="ats-checks" aria-label="Format checks">
        {checks.map((check) => (
          <li key={check.check}>
            <span className={check.pass ? 'up' : 'down'}>{check.pass ? 'Pass' : 'Fail'}</span> {check.label}
            {!check.pass && check.missing.length > 0 && (
              <div className="muted" data-testid={`ats-check-missing-${check.check}`}>
                Missing: {check.missing.join(', ')}
              </div>
            )}
          </li>
        ))}
      </ul>
    </>
  )
}
