import type { components } from './api/schema'
import { type ApplicationStatus, type Channel, todayIst } from './format'

type Detail = components['schemas']['TrackerApplicationDetail']
export type WorkMode = Detail['workMode']
export type EditRequest = components['schemas']['ApplicationEditRequest']

/** What the form holds: text as typed, so blank fields can be sent as absent. */
export type ApplicationFormFields = {
  company: string
  title: string
  status: ApplicationStatus
  jobUrl: string
  workMode: WorkMode
  location: string
  appliedAt: string
  channel: Channel
  contactName: string
  contactRole: string
  contactEmail: string
  contactPhone: string
  contactNotFound: boolean
  /** The resume version sent, by its hash; '' for none; undefined to leave it out (an edit then keeps it). */
  resumeHash: string | undefined
}

export function emptyFields(): ApplicationFormFields {
  return {
    company: '',
    title: '',
    status: 'APPLIED',
    jobUrl: '',
    workMode: 'UNKNOWN',
    location: '',
    appliedAt: todayIst(),
    channel: 'PORTAL',
    contactName: '',
    contactRole: '',
    contactEmail: '',
    contactPhone: '',
    contactNotFound: false,
    resumeHash: '',
  }
}

export function fieldsOf(detail: Detail): ApplicationFormFields {
  return {
    company: detail.company,
    title: detail.title,
    status: detail.status,
    jobUrl: detail.jobUrl ?? '',
    workMode: detail.workMode,
    location: detail.location ?? '',
    appliedAt: detail.appliedAt,
    channel: detail.channel,
    contactName: detail.contactName ?? '',
    contactRole: detail.contactRole ?? '',
    contactEmail: detail.contactEmail ?? '',
    contactPhone: detail.contactPhone ?? '',
    contactNotFound: detail.contactNotFound,
    resumeHash: detail.resumeHash ?? '',
  }
}

/** The fields every write shares; blank text is sent as absent and the backend says what is wrong. */
export function editRequest(fields: ApplicationFormFields): EditRequest {
  const value = (text: string) => (text.trim() === '' ? null : text.trim())
  const notFound = fields.contactNotFound
  return {
    company: fields.company.trim(),
    title: fields.title.trim(),
    jobUrl: value(fields.jobUrl),
    workMode: fields.workMode,
    location: value(fields.location),
    appliedAt: value(fields.appliedAt),
    channel: fields.channel,
    contactName: notFound ? null : value(fields.contactName),
    contactRole: notFound ? null : value(fields.contactRole),
    contactEmail: notFound ? null : value(fields.contactEmail),
    contactPhone: notFound ? null : value(fields.contactPhone),
    contactNotFound: notFound,
    // Absent keeps an edit's current resume; null clears it.
    ...(fields.resumeHash === undefined ? {} : { resumeHash: value(fields.resumeHash) }),
  }
}

export type ReplyRequest = components['schemas']['ReplyRequest']

/** The longest "who replied" the backend takes. */
export const MAX_REPLIED_BY = 200

/** What the Mark replied form holds: the IST date ("2026-11-05") and who replied, as typed. */
export type ReplyFormFields = { replyReceivedAt: string; repliedBy: string }

/** The form's start: the recorded reply when editing it, otherwise today and nobody. */
export function replyFieldsOf(detail: Detail): ReplyFormFields {
  return { replyReceivedAt: detail.replyReceivedAt ?? todayIst(), repliedBy: detail.repliedBy ?? '' }
}

/** Whether `date` is a whole calendar date such as "2026-11-05" (a date input gives '' while it is partial). */
function validDate(date: string): boolean {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date)
  if (!match) return false
  const parsed = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])))
  return parsed.toISOString().slice(0, 10) === date
}

/**
 * What is wrong with a reply date, or null: it must be a whole date, not after `today` (IST, read when the form opens
 * or is submitted) and not before the date applied.
 */
export function replyDateProblem(date: string, appliedAt: string, today: string): string | null {
  if (!validDate(date)) return 'Enter a valid date'
  if (date > today) return 'Reply date cannot be in the future.'
  if (date < appliedAt) return 'Reply date cannot be before the date applied.'
  return null
}

/** The Mark replied request, from fields whose date `replyDateProblem` accepted. */
export function replyRequest(fields: ReplyFormFields): ReplyRequest {
  return { replyReceivedAt: fields.replyReceivedAt, repliedBy: fields.repliedBy.trim() }
}

/** The hash of the tracker, or of its Got reply view. */
export function trackerHash(reply: boolean): string {
  return reply ? '#/tracker?reply=1' : '#/tracker'
}
