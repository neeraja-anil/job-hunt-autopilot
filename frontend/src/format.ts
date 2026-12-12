import type { components } from './api/schema'

type Posting = components['schemas']['InboxPosting']
export type Stage = Posting['stage']
type WorkMode = Posting['workMode']
type DropReason = NonNullable<Posting['dropReason']>

const SOURCE_NAMES: Record<string, string> = {
  himalayas: 'Himalayas',
  infopark: 'Infopark Kochi',
  jobicy: 'Jobicy',
  greenhouse: 'Greenhouse',
  lever: 'Lever',
  ashby: 'Ashby',
  workable: 'Workable',
  linkedin: 'LinkedIn alert',
  indeed: 'Indeed alert',
  naukri: 'Naukri alert',
  alerts: 'Job-alert emails',
  paste: 'Pasted by you',
}

/** "1,832": a count in the Indian grouping the app uses. */
export function formatCount(value: number): string {
  return value.toLocaleString('en-IN')
}

/** The source name of a job the user pasted. */
export const PASTE_SOURCE = 'paste'

/** A source's display name, or its stored name when it has none. */
export function sourceName(source: string): string {
  return SOURCE_NAMES[source] ?? source
}

const IST_DATE_TIME = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  dateStyle: 'medium',
  timeStyle: 'short',
})

const IST_DATE = new Intl.DateTimeFormat('en-IN', { timeZone: 'Asia/Kolkata', dateStyle: 'medium' })

/** "4 Nov 2026, 5:30 am IST" from an ISO date-time, in IST whatever the browser's zone; the raw text if unparseable. */
export function formatIst(dateTime: string): string {
  const date = new Date(dateTime)
  return isNaN(date.getTime()) ? dateTime : `${IST_DATE_TIME.format(date)} IST`
}

/** "4 Nov 2026", the IST calendar date of an ISO date-time; the raw text if unparseable. */
export function formatIstDate(dateTime: string): string {
  const date = new Date(dateTime)
  return isNaN(date.getTime()) ? dateTime : IST_DATE.format(date)
}

export const WORK_MODE_LABELS: Record<WorkMode, string> = {
  REMOTE: 'Remote',
  HYBRID: 'Hybrid',
  ONSITE: 'On-site',
  UNKNOWN: 'Work mode not stated',
}

/**
 * The location, or null when it is blank or only repeats the work mode ("Remote" for a remote role), so a line that
 * also shows the work mode names the place once.
 */
export function locationBesidesWorkMode(location: string | null | undefined, workMode: WorkMode): string | null {
  const trimmed = location?.trim() ?? ''
  if (!trimmed) return null
  return trimmed.toLowerCase() === WORK_MODE_LABELS[workMode].toLowerCase() ? null : trimmed
}

export const STAGE_LABELS: Record<Stage, string> = {
  NEW: 'New (being scored)',
  PRELIM_SCORED: 'Preliminary score',
  SCORED: 'Scored',
  CONTACTS_READY: 'Contacts ready',
  DRAFTED: 'Draft ready',
  APPLIED: 'Applied',
  DROPPED: 'Dropped',
  NEEDS_ATTENTION: 'Needs attention',
}

export const DROP_REASON_LABELS: Record<DropReason, string> = {
  EXCLUDED: 'Excluded by a profile rule',
  BELOW_THRESHOLD: 'Below the score threshold',
  STALE: 'Older than 24 hours when first seen',
  USER_DISMISSED: 'Dismissed by you',
}

/** The stages the morning view lists, and from which a posting can be dismissed. */
const QUALIFYING: ReadonlySet<Stage> = new Set<Stage>(['SCORED', 'PRELIM_SCORED', 'CONTACTS_READY', 'DRAFTED'])

export function qualifying(stage: Stage): boolean {
  return QUALIFYING.has(stage)
}

/** The URL when it is http(s), so a scraped link can never run script; otherwise null (also when there is none). */
export function safeHref(url: string | null | undefined): string | null {
  if (!url) return null
  try {
    const parsed = new URL(url)
    return parsed.protocol === 'https:' || parsed.protocol === 'http:' ? parsed.href : null
  } catch {
    return null
  }
}

type Application = components['schemas']['TrackerApplication']
export type ApplicationStatus = Application['status']
export type Channel = Application['channel']
export type StatusActor = components['schemas']['TrackerStatusChange']['actor']

/** Every application status, in the order an application usually moves through them. */
export const APPLICATION_STATUSES: readonly ApplicationStatus[] = [
  'APPLIED',
  'REFERRAL_REQUESTED',
  'REFERRED',
  'REPLIED',
  'INTERVIEWING',
  'OFFER',
  'REJECTED',
  'WITHDRAWN',
  'NO_RESPONSE',
]

export const APPLICATION_STATUS_LABELS: Record<ApplicationStatus, string> = {
  APPLIED: 'Applied',
  REFERRAL_REQUESTED: 'Referral requested',
  REFERRED: 'Referred',
  REPLIED: 'Replied',
  INTERVIEWING: 'Interviewing',
  OFFER: 'Offer',
  REJECTED: 'Rejected',
  WITHDRAWN: 'Withdrawn',
  NO_RESPONSE: 'No response',
}

/** Rejected, Withdrawn and No response: the application no longer holds its posting's open slot. */
export function terminalStatus(status: ApplicationStatus): boolean {
  return status === 'REJECTED' || status === 'WITHDRAWN' || status === 'NO_RESPONSE'
}

export const CHANNELS: readonly Channel[] = ['PORTAL', 'EMAIL', 'BOTH']

export const CHANNEL_LABELS: Record<Channel, string> = {
  EMAIL: 'Email',
  PORTAL: 'Portal',
  BOTH: 'Email and portal',
}

export const ACTOR_LABELS: Record<StatusActor, string> = {
  USER: 'you',
  SYSTEM: 'the app',
}

export const WORK_MODES: readonly WorkMode[] = ['REMOTE', 'HYBRID', 'ONSITE', 'UNKNOWN']

const CALENDAR_DATE = new Intl.DateTimeFormat('en-IN', { timeZone: 'UTC', dateStyle: 'medium' })

/** "4 Nov 2026" from a calendar date ("2026-11-04"), with no time-zone shift; the raw text if unparseable. */
export function formatDate(date: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date)
  if (!match) return date
  const parsed = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])))
  return isNaN(parsed.getTime()) ? date : CALENDAR_DATE.format(parsed)
}

const IST_ISO_DATE = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Kolkata',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})

/** Today's date in IST as "2026-11-04", for date inputs. */
export function todayIst(): string {
  return IST_ISO_DATE.format(new Date())
}

/** The `detail` of an RFC 9457 problem, or "HTTP <status>". */
export function problemText(error: unknown, status: number): string {
  const detail = (error as { detail?: unknown } | undefined)?.detail
  return typeof detail === 'string' && detail ? detail : `HTTP ${status}`
}
