import { useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatIstDate, problemText } from './format'
import { type ResumeVersion, useResumeVersions } from './resumes'

type Match = components['schemas']['AtsPostingMatch']
type Keyword = components['schemas']['AtsKeywordView']
/** Why a scan has no score, or SCANNED; shared by the posting match and the ATS scanner. */
export type AtsState = Match['state']

type MatchState = { kind: 'loading' } | { kind: 'ready'; match: Match } | { kind: 'error'; message: string }

const WEIGHT_LABELS: Record<number, string> = { 3: 'must-have', 2: 'strong', 1: 'nice to have' }

/** Shown under every keyword list: ATS work never edits the resume. */
export const KEYWORD_NOTE = 'Add a keyword only where the skill is real.'

function KeywordList({ label, keywords }: { label: string; keywords: Keyword[] }) {
  return (
    <ul className="ats-keywords" aria-label={label}>
      {keywords.map((keyword) => (
        <li key={keyword.term}>
          {keyword.term}{' '}
          <span className="badge">
            weight {keyword.weight} · {WEIGHT_LABELS[keyword.weight]}
          </span>
        </li>
      ))}
    </ul>
  )
}

/** What a scan with no score says, by state. */
export function Unscored({ state }: { state: AtsState }) {
  switch (state) {
    case 'NO_DESCRIPTION':
      return <p className="muted">Attach a description to scan: this posting has none, so there is nothing to match.</p>
    case 'NO_RESUME':
      return (
        <p className="muted">
          Upload a resume to scan: no version is stored yet. <a href="#/resumes">Go to Resumes</a>
        </p>
      )
    case 'NO_KNOWN_KEYWORDS':
      return (
        <p className="muted" data-testid="ats-no-keywords">
          No known keywords: the description mentions none of the ATS vocabulary, so there is no score.
        </p>
      )
    case 'NO_RESUME_TEXT':
      return (
        <p className="warn" data-testid="ats-no-text">
          An ATS would read nothing from this file: the PDF has no readable text (a scan, an image, or an encrypted or
          damaged file). Upload a PDF exported with real text.
        </p>
      )
    default:
      return null
  }
}

/**
 * The ATS match on a posting's detail page (CAP-18): how a resume version reads to an applicant tracking system for
 * this posting. The latest version is scanned first; picking another rescans against it. Missing keywords come first,
 * then the ones found, each with its weight, then other skills the job names beyond the vocabulary. Read-only: nothing
 * changes the resume.
 */
export function AtsMatch({ postingId }: { postingId: string }) {
  const { state: versions } = useResumeVersions()
  const [picked, setPicked] = useState<string | null>(null)
  // The answer for one request; an answer for an earlier posting or pick reads as still loading.
  const [answer, setAnswer] = useState<{ key: string; state: MatchState } | null>(null)
  const requested = useRef(0)
  const key = `${postingId}|${picked ?? ''}`

  useEffect(() => {
    const seq = ++requested.current
    const settle = (state: MatchState) => {
      if (seq === requested.current) setAnswer({ key, state })
    }
    api
      .GET('/api/ats/postings/{postingId}', {
        params: { path: { postingId }, query: picked ? { resume: picked } : {} },
      })
      .then((result) => {
        if (result.data) settle({ kind: 'ready', match: result.data })
        else settle({ kind: 'error', message: problemText(result.error, result.response.status) })
      })
      .catch((err: unknown) => settle({ kind: 'error', message: String(err) }))
  }, [key, postingId, picked])

  const state: MatchState = answer !== null && answer.key === key ? answer.state : { kind: 'loading' }
  const list = versions.kind === 'ready' ? versions.versions : []
  const scanned = state.kind === 'ready' ? state.match.resumeHash : null
  const selected = picked ?? scanned ?? list[0]?.hash ?? ''

  return (
    <section aria-labelledby="ats-heading" className="ats-match">
      <h3 id="ats-heading">ATS match</h3>
      <ResumeVersionPicker versions={list} value={selected} onChange={setPicked} />
      {state.kind === 'loading' && <p className="muted">Scanning…</p>}
      {state.kind === 'error' && (
        <p role="alert" className="down">
          ATS match unavailable: {state.message}
        </p>
      )}
      {state.kind === 'ready' &&
        (state.match.state === 'SCANNED' && state.match.score !== null ? (
          <Scanned match={state.match} />
        ) : (
          <>
            <Unscored state={state.match.state} />
            {state.match.state === 'NO_KNOWN_KEYWORDS' && <SkillGaps skills={state.match.skillGaps} />}
          </>
        ))}
    </section>
  )
}

/** The resume version picker, newest first with the latest marked; nothing when no version is stored. */
export function ResumeVersionPicker({
  versions,
  value,
  onChange,
}: {
  versions: ResumeVersion[]
  value: string
  onChange: (hash: string) => void
}) {
  if (versions.length === 0) return null
  return (
    <label className="ats-picker">
      Resume version{' '}
      <select value={value} onChange={(event) => onChange(event.target.value)}>
        {versions.map((version, index) => (
          <option key={version.hash} value={version.hash}>
            {version.label} · {formatIstDate(version.uploadedAt)}
            {index === 0 ? ' (latest)' : ''}
          </option>
        ))}
      </select>
    </label>
  )
}

/** The keywords a description mentions: the missing ones first, then the ones found, each with its weight. */
export function KeywordBreakdown({ keywords }: { keywords: Keyword[] }) {
  const missing = keywords.filter((keyword) => !keyword.found)
  const found = keywords.filter((keyword) => keyword.found)
  return (
    <>
      {missing.length > 0 ? (
        <>
          <h4>Missing</h4>
          <KeywordList label="Missing keywords" keywords={missing} />
        </>
      ) : (
        <p className="muted">Every keyword this description mentions is in the resume.</p>
      )}
      {found.length > 0 && (
        <>
          <h4>Found</h4>
          <KeywordList label="Found keywords" keywords={found} />
        </>
      )}
    </>
  )
}

/**
 * The skills the description names, from the built-in skill dictionary, that the resume lacks and the ATS vocabulary
 * did not match in it (CAP-20): most mentioned first. They never change the score. Nothing when there are none.
 */
export function SkillGaps({ skills }: { skills: string[] }) {
  if (skills.length === 0) return null
  return (
    <>
      <h4>Other skills this job names</h4>
      <ul className="ats-keywords" aria-label="Other skills this job names">
        {skills.map((skill) => (
          <li key={skill}>{skill}</li>
        ))}
      </ul>
      <p className="muted" data-testid="ats-skill-gaps-note">
        These do not affect the score. If you have the skill, add it to your resume; to score it, add it to{' '}
        <code>ats.keywords</code>, or, if it is already there under another spelling, add this spelling as an alias.
        Never add a skill you don&apos;t have.
      </p>
    </>
  )
}

function Scanned({ match }: { match: Match }) {
  return (
    <>
      <p className="ats-score">
        <strong data-testid="ats-score">{match.score}%</strong>{' '}
        <span className={match.pass ? 'up' : 'warn'} data-testid="ats-verdict">
          Keywords: {match.pass ? 'Pass' : 'Needs work'}
        </span>{' '}
        <span className="muted">
          (pass mark {match.passMark}%; weighted over the keywords this description mentions)
        </span>
      </p>
      <KeywordBreakdown keywords={match.keywords} />
      <p className="muted">{KEYWORD_NOTE}</p>
      <SkillGaps skills={match.skillGaps} />
    </>
  )
}
