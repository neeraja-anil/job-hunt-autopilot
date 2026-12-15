import { useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatIstDate, problemText } from './format'
import { type ResumeVersion, useResumeVersions } from './resumes'

type Match = components['schemas']['AtsPostingMatch']
type Keyword = components['schemas']['AtsKeywordView']
type Tailoring = components['schemas']['Tailoring']
type Addition = components['schemas']['TailoringAddition']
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
 * then the ones found, each with its weight, then other skills the job names beyond the vocabulary, then tailoring
 * suggestions. Read-only: nothing changes the resume.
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
            {state.match.state === 'NO_KNOWN_KEYWORDS' && (
              <>
                <SkillGaps skills={state.match.skillGaps} />
                <TailoringSuggestions tailoring={state.match.tailoring} />
              </>
            )}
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

const WHERE_LABELS: Record<Addition['where'], string> = {
  SKILLS: 'add it to your Skills section',
  SKILLS_AND_EXPERIENCE: 'add it to Skills, and mention it in the experience this fact describes',
}

/** A version number at the end of a name: "C++17", "Python3". */
const TRAILING_VERSION = /\d+(?:\.\d+)*$/

/** Whether the fact names the skill only by another name: not its term, even ignoring case and a trailing version. */
function namedOtherwise({ term, matched }: Addition): boolean {
  const name = matched.toLowerCase()
  return name !== term.toLowerCase() && name.replace(TRAILING_VERSION, '') !== term.toLowerCase()
}

/** {@code text} ending in a full stop, unless it already ends in one, a question mark or an exclamation mark. */
function sentence(text: string): string {
  const trimmed = text.trim()
  return /[.!?]$/.test(trimmed) ? trimmed : `${trimmed}.`
}

/** Where the backing comes from: the fact quoted, and the name in it when that is not the skill's own term. */
function backing(addition: Addition): string {
  const fact = `“${sentence(addition.factText)}”`
  if (!namedOtherwise(addition)) return `Your profile says ${fact}`
  const counts =
    addition.source === 'KEYWORD'
      ? `which your ATS keywords count as ${addition.term}`
      : `another name for ${addition.term}`
  return `Your profile mentions “${addition.matched}”, ${counts}: ${fact}`
}

/**
 * How to tailor the resume to this job (CAP-21): the missing skills a profile fact backs, with where to put them and
 * the fact quoted (naming the word it was found by when that is another name, such as a profile alias, so the backing
 * can be judged), missing ATS keywords marked as raising the score; the real gaps no fact backs, missing ATS keywords
 * marked as lowering it; and the keywords the resume already has to lead with in its summary. Each list is hidden when
 * empty, and the whole section when all are. Suggestions only: nothing is changed.
 */
export function TailoringSuggestions({ tailoring }: { tailoring: Tailoring }) {
  const { add, gaps, leadWith } = tailoring
  if (add.length === 0 && gaps.length === 0 && leadWith.length === 0) return null
  return (
    <div className="ats-tailoring">
      <h4>Tailor this resume</h4>
      <p className="muted" data-testid="ats-tailoring-note">
        These are suggestions only: nothing in your resume or profile is changed.
      </p>
      {add.length > 0 && (
        <>
          <h5>Add — your profile backs these</h5>
          <ul className="ats-tailoring-add" aria-label="Add — your profile backs these">
            {add.map((addition) => (
              <li key={`${addition.source}:${addition.term}`}>
                <strong>{addition.term}</strong>
                {addition.source === 'KEYWORD' && <span className="ats-score-marker"> (raises the ATS score)</span>}:{' '}
                {WHERE_LABELS[addition.where]}. <span className="muted">{backing(addition)}</span>
              </li>
            ))}
          </ul>
        </>
      )}
      {gaps.length > 0 && (
        <>
          <h5>Real gaps — learn or leave out</h5>
          <ul className="ats-keywords" aria-label="Real gaps — learn or leave out">
            {gaps.map((gap) => (
              <li key={`${gap.source}:${gap.term}`}>
                {gap.term}
                {gap.source === 'KEYWORD' && <span className="ats-score-marker"> (an ATS keyword: lowers the score)</span>}
              </li>
            ))}
          </ul>
        </>
      )}
      {leadWith.length > 0 && (
        <>
          <h5>Lead with these in your summary</h5>
          <ul className="ats-keywords" aria-label="Lead with these in your summary">
            {leadWith.map((term) => (
              <li key={term}>{term}</li>
            ))}
          </ul>
        </>
      )}
    </div>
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
      <TailoringSuggestions tailoring={match.tailoring} />
    </>
  )
}
