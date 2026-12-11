import type { components, paths } from './api/schema'
import { qualifying } from './format'

type Posting = components['schemas']['InboxPosting']
export type JobStatus = NonNullable<
  NonNullable<paths['/api/inbox/postings/all']['get']['parameters']['query']>['status']
>

/** All jobs' filters (CAP-19), as they sit in the hash (`#/all?q=…&source=…&status=…&run=…`); '' when not set. */
export type AllJobsFilters = { q: string; source: string; status: string; run: string }

export const NO_JOB_FILTERS: AllJobsFilters = { q: '', source: '', status: '', run: '' }

/** The status chips, in order, after All. */
export const JOB_STATUSES: readonly JobStatus[] = [
  'qualified',
  'below',
  'too-old',
  'excluded',
  'dismissed',
  'applied',
  'processing',
]

export const JOB_STATUS_LABELS: Record<JobStatus, string> = {
  qualified: 'Qualified',
  below: 'Below threshold',
  'too-old': 'Too old',
  excluded: 'Excluded',
  dismissed: 'Dismissed',
  applied: 'Applied',
  processing: 'Processing',
}

/** The filters in a hash's query string (the part after `?`). */
export function parseJobFilters(query: string | undefined): AllJobsFilters {
  const params = new URLSearchParams(query ?? '')
  return {
    q: params.get('q') ?? '',
    source: params.get('source') ?? '',
    status: params.get('status') ?? '',
    run: params.get('run') ?? '',
  }
}

/** The All jobs hash for some filters, leaving out those not set. */
export function allJobsHash(filters: Partial<AllJobsFilters>): string {
  const params = new URLSearchParams()
  for (const key of ['q', 'source', 'status', 'run'] as const) {
    const value = filters[key]
    if (value) params.set(key, value)
  }
  const query = params.toString()
  return query ? `#/all?${query}` : '#/all'
}

/**
 * The status a posting is listed under, as the backend's `status` filter maps it: Qualified is a qualifying stage or
 * restored and waiting to be scored; Processing is any other `NEW` or `NEEDS_ATTENTION`.
 */
export function jobStatus(posting: Posting): JobStatus {
  if (qualifying(posting.stage) || (posting.stage === 'NEW' && posting.awaitingScore)) return 'qualified'
  if (posting.stage === 'APPLIED') return 'applied'
  if (posting.stage === 'DROPPED') {
    switch (posting.dropReason) {
      case 'BELOW_THRESHOLD':
        return 'below'
      case 'STALE':
        return 'too-old'
      case 'EXCLUDED':
        return 'excluded'
      case 'USER_DISMISSED':
        return 'dismissed'
    }
  }
  return 'processing'
}
