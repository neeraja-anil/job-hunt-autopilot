import type { components } from './api/schema'
import { formatIst, formatIstDate, PASTE_SOURCE, safeHref, sourceName, WORK_MODE_LABELS } from './format'

type Posting = components['schemas']['InboxPosting']
type Credit = components['schemas']['InboxCredit']

type ScoreBand = NonNullable<Posting['scoreBand']>

const BAND_LABELS: Record<ScoreBand, string> = {
  STRONG: 'strong match',
  BORDERLINE: 'borderline match',
  BELOW: 'below the threshold',
}

/** The band's name as the badge's tooltip, so it is not told by colour alone. */
const BAND_TITLES: Record<ScoreBand, string> = {
  STRONG: 'Strong match',
  BORDERLINE: 'Borderline match',
  BELOW: 'Below the threshold',
}

/**
 * The score as a badge coloured by its band (CAP-17), which the server computes from the profile's thresholds:
 * "82 · full score", or "55 · preliminary" for a score from title, company and location only; a score from the free
 * keyword engine adds "· keyword score". The band is also named, as a tooltip and for screen readers, not only shown
 * as a colour.
 */
export function Score({ posting }: { posting: Posting }) {
  if (posting.score == null) return <span className="score muted">No score</span>
  const preliminary = posting.scoreKind === 'PRELIM'
  const band = posting.scoreBand
  const className = ['score', 'score-badge', preliminary && 'prelim', band && `band-${band.toLowerCase()}`]
    .filter(Boolean)
    .join(' ')
  return (
    <span
      className={className}
      data-testid="score"
      data-band={band ?? undefined}
      title={band ? BAND_TITLES[band] : undefined}
    >
      <strong>{posting.score}</strong> · {preliminary ? 'preliminary' : 'full score'}
      {posting.scoreEngine === 'KEYWORD' && (
        <span className="score-engine" data-testid="score-engine">
          {' '}
          · keyword score
        </span>
      )}
      {band && <span className="visually-hidden">, {BAND_LABELS[band]}</span>}
    </span>
  )
}

/** The location, unless it only repeats the work mode ("Remote" for a remote role), which the facts line shows anyway. */
function shownLocation(posting: Posting): string | null {
  const location = posting.location.trim()
  if (!location) return null
  return location.toLowerCase() === WORK_MODE_LABELS[posting.workMode].toLowerCase() ? null : posting.location
}

/** A credit as a link opening in a new tab, or as text when it has no http(s) URL (a paste of text only). */
function CreditLink({ credit, label }: { credit: Credit; label: string }) {
  const href = safeHref(credit.sourceUrl)
  return href ? (
    <a href={href} target="_blank" rel="noopener noreferrer">
      {label}
    </a>
  ) : (
    <>{label}</>
  )
}

/**
 * One credit per source of the posting (AD-15): "Via Himalayas, Infopark Kochi" for the sources that listed it, and
 * "Added by you" (or "Added by you from LinkedIn", for a URL on an assisted site) for each paste, linking to the
 * pasted URL when there is one.
 */
export function Credits({ credits }: { credits: Credit[] }) {
  const listed = credits.filter((credit) => credit.sourceName !== PASTE_SOURCE)
  const pasted = credits.filter((credit) => credit.sourceName === PASTE_SOURCE)
  if (credits.length === 0) return null
  return (
    <span className="credits">
      {listed.length > 0 && (
        <>
          Via{' '}
          {listed.map((credit, index) => (
            <span key={`${credit.sourceName} ${credit.sourceUrl}`}>
              {index > 0 && ', '}
              <CreditLink credit={credit} label={sourceName(credit.sourceName)} />
            </span>
          ))}
        </>
      )}
      {pasted.map((credit, index) => (
        <span key={`paste ${index} ${credit.sourceUrl}`} data-testid="paste-credit">
          {(listed.length > 0 || index > 0) && ' · '}
          <CreditLink credit={credit} label={credit.site ? `Added by you from ${credit.site}` : 'Added by you'} />
        </span>
      ))}
    </span>
  )
}

/**
 * What every list and the detail page show of a posting: title, company, location (once, when it equals the work
 * mode), work mode, stated pay, posted date and first-seen time in IST, the score badge and its kind, the contact
 * count or "not found", the one-line summary and the credits. In a list the title links to the detail page.
 */
export function PostingSummary({ posting, linkTitle }: { posting: Posting; linkTitle: boolean }) {
  return (
    <>
      <div className="posting-heading">
        {linkTitle ? (
          <h3 className="posting-title">
            <a href={`#/posting/${posting.id}`}>{posting.title}</a>
          </h3>
        ) : (
          <h2 className="posting-title">{posting.title}</h2>
        )}
        <Score posting={posting} />
      </div>
      {(posting.awaitingScore || posting.userRestored || posting.contactCount > 0 || posting.contactsNotFound) && (
        <p className="badges">
          {posting.awaitingScore && <span className="badge warn">Restored — waiting to be scored</span>}
          {posting.userRestored && <span className="badge">Restored by you</span>}
          {posting.contactCount > 0 && (
            <span className="badge" data-testid="contact-count">
              {posting.contactCount === 1 ? '1 contact' : `${posting.contactCount} contacts`}
            </span>
          )}
          {posting.contactsNotFound && (
            <span className="badge warn" data-testid="contacts-not-found-badge">
              Contact not found
            </span>
          )}
        </p>
      )}
      <p className="posting-facts">
        <strong>{posting.company}</strong>
        {shownLocation(posting) && <> · {posting.location}</>} · {WORK_MODE_LABELS[posting.workMode]}
        {posting.salaryText && <> · {posting.salaryText}</>}
      </p>
      {posting.summary && <p className="posting-summary">{posting.summary}</p>}
      <p className="posting-meta muted">
        {posting.postedAt && (
          <>
            Posted <time dateTime={posting.postedAt}>{formatIstDate(posting.postedAt)}</time> ·{' '}
          </>
        )}
        First seen <time dateTime={posting.firstSeenAt}>{formatIst(posting.firstSeenAt)}</time>
        {posting.credits.length > 0 && ' · '}
        <Credits credits={posting.credits} />
      </p>
    </>
  )
}
