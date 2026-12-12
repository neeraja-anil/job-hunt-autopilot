import type { components } from '../api/schema'

type Posting = components['schemas']['InboxPosting']
type PostingDetail = components['schemas']['InboxPostingDetail']
type Application = components['schemas']['TrackerApplication']
type ApplicationDetail = components['schemas']['TrackerApplicationDetail']
type ApplicationStatus = Application['status']

let next = 0

/** A fresh UUID-shaped id, as the hash routes require. */
export function uuid(): string {
  next += 1
  return `00000000-0000-4000-8000-${String(next).padStart(12, '0')}`
}

export function posting(overrides: Partial<Posting> = {}): Posting {
  return {
    id: uuid(),
    title: 'Java Backend Engineer',
    company: 'Acme',
    location: 'Kochi',
    workMode: 'HYBRID',
    stage: 'SCORED',
    score: 80,
    scoreKind: 'FULL',
    scoreEngine: 'KEYWORD',
    scoreBand: 'STRONG',
    awaitingScore: false,
    contactCount: 0,
    contactsNotFound: false,
    credits: [],
    disqualifier: null,
    dropReason: null,
    firstSeenAt: '2026-11-22T06:00:00+05:30',
    postedAt: null,
    prefilterRule: null,
    salaryText: null,
    summary: null,
    userRestored: false,
    ...overrides,
  }
}

/** A posting's detail page data: a scored posting with no contacts, draft, referrals or application. */
export function postingDetail(overrides: Partial<PostingDetail> = {}): PostingDetail {
  return {
    posting: posting(),
    insights: [],
    experienceFit: 'WITHIN',
    description: 'Java backend role.',
    applyUrl: null,
    restoredAt: null,
    contacts: [],
    peopleSearchLinks: [],
    contactsRemoved: false,
    referrals: { candidates: [], candidatesRemoved: false, editable: true, searchLinks: [] },
    runActive: false,
    ...overrides,
  }
}

export function application(status: ApplicationStatus, overrides: Partial<Application> = {}): Application {
  return {
    id: uuid(),
    title: 'Java Developer',
    company: 'Acme',
    status,
    appliedAt: '2026-11-20T10:00:00+05:30',
    channel: 'EMAIL',
    contactEmail: null,
    contactName: null,
    jobUrl: null,
    location: null,
    postingId: null,
    referral: null,
    repliedBy: null,
    replyReceivedAt: null,
    workMode: 'REMOTE',
    ...overrides,
  }
}

export function applicationDetail(overrides: Partial<ApplicationDetail> = {}): ApplicationDetail {
  return {
    ...application('REPLIED'),
    contactNotFound: false,
    contactPhone: null,
    contactRole: null,
    contactsRemoved: false,
    createdAt: '2026-11-20T10:00:00+05:30',
    draftId: null,
    history: [],
    resumeHash: null,
    undoable: false,
    ...overrides,
  }
}

type Run = components['schemas']['RunHealthRun']
type RunHealth = components['schemas']['RunHealth']
type SearchLink = components['schemas']['SearchLinkView']

/** A finished full Run started 4 Nov 2026, 5:30 am IST, with no source rows. */
export function run(overrides: Partial<Run> = {}): Run {
  return {
    id: uuid(),
    kind: 'FULL',
    trigger: 'CRON',
    status: 'SUCCESS',
    startedAt: '2026-11-04T05:30:00+05:30',
    finishedAt: '2026-11-04T05:40:00+05:30',
    error: null,
    llmCalls: 0,
    llmInputTokens: 0,
    llmOutputTokens: 0,
    sources: [],
    ...overrides,
  }
}

/** Run health with `lastRun` (none when null) and the free keyword engine. */
export function runHealth(lastRun: Run | null): RunHealth {
  return {
    ...(lastRun ? { lastRun } : {}),
    running: lastRun?.status === 'RUNNING',
    scoring: { engine: 'KEYWORD', llmConfigured: false },
    zeroResultSources: [],
  }
}

/** Today's checklist with one link per entry, opened when true. */
export function checklist(opened: boolean[]) {
  const links: SearchLink[] = opened.map((isOpened, index) => ({
    id: uuid(),
    label: `Search ${index + 1}`,
    openedAt: isOpened ? '2026-11-04T08:00:00+05:30' : null,
    site: 'LINKEDIN',
    url: `https://www.linkedin.com/jobs/search/?n=${index}`,
  }))
  return { istDate: '2026-11-04', links }
}
