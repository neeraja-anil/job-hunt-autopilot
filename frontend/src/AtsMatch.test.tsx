import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { components } from './api/schema'
import { AtsMatch } from './AtsMatch'
import { PostingDetail } from './PostingDetail'
import { json, problem, stubBackend } from './test/fakeBackend'
import { posting, postingDetail, uuid } from './test/fixtures'

type Match = components['schemas']['AtsPostingMatch']
type Tailoring = components['schemas']['Tailoring']
type Version = components['schemas']['ResumeVersionView']

const LATEST = 'b'.repeat(64)
const OLDER = 'a'.repeat(64)

const VERSIONS: Version[] = [
  { hash: LATEST, label: 'Backend v2', fileName: 'v2.pdf', sizeBytes: 1000, uploadedAt: '2026-11-20T10:00:00+05:30' },
  { hash: OLDER, label: 'Backend v1', fileName: 'v1.pdf', sizeBytes: 1000, uploadedAt: '2026-11-10T10:00:00+05:30' },
]

const NO_TAILORING: Tailoring = { add: [], gaps: [], leadWith: [] }

/** Kafka backed by a list fact, Terraform by a work fact, Docker and Rust real gaps; Java and Redis to lead with. */
const TAILORING: Tailoring = {
  add: [
    {
      term: 'Apache Kafka',
      source: 'KEYWORD',
      factId: 'messaging',
      factText: 'Apache Kafka and MQTT messaging.',
      matched: 'Apache Kafka',
      where: 'SKILLS',
    },
    {
      term: 'Terraform',
      source: 'SKILL',
      factId: 'infra',
      factText: 'Provisioned the staging cluster with Terraform.',
      matched: 'Terraform',
      where: 'SKILLS_AND_EXPERIENCE',
    },
  ],
  gaps: [
    { term: 'Docker', source: 'KEYWORD' },
    { term: 'Rust', source: 'SKILL' },
  ],
  leadWith: ['Java', 'Redis'],
}

function unscored(
  state: Match['state'],
  resumeHash: string | null = LATEST,
  skillGaps: string[] = [],
  tailoring: Tailoring = NO_TAILORING,
): Match {
  return { state, resumeHash, score: null, passMark: 80, pass: null, keywords: [], skillGaps, tailoring }
}

/** Java 3, Kafka 2, Redis 2 mentioned; the latest version has Java and Redis, the older one all three. */
function scanned(resumeHash: string): Match {
  const all = resumeHash === OLDER
  return {
    state: 'SCANNED',
    resumeHash,
    score: all ? 100 : 71,
    passMark: 80,
    pass: all,
    keywords: [
      { term: 'Java', weight: 3, found: true },
      { term: 'Apache Kafka', weight: 2, found: all },
      { term: 'Redis', weight: 2, found: true },
    ],
    skillGaps: [],
    tailoring: NO_TAILORING,
  }
}

/** Answers the versions list and the scan; `match` is given the version asked for (null: the latest). */
function stubAts(
  match: (resume: string | null) => Match | Response,
  versions: Version[] = VERSIONS,
): ReturnType<typeof stubBackend> {
  return stubBackend((_request, url) => {
    if (url.pathname === '/api/resumes') return json({ versions })
    if (url.pathname.startsWith('/api/ats/postings/')) {
      const answer = match(url.searchParams.get('resume'))
      return answer instanceof Response ? answer : json(answer)
    }
    return undefined
  })
}

function section() {
  return screen.getByRole('region', { name: 'ATS match' })
}

describe('AtsMatch', () => {
  it('scans the latest version: score, Needs work, missing keywords first with their weight, then found ones', async () => {
    const fetch = stubAts((resume) => scanned(resume ?? LATEST))
    render(<AtsMatch postingId={uuid()} />)

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    expect(screen.getByTestId('ats-verdict')).toHaveTextContent('Keywords: Needs work')
    const missing = screen.getByRole('list', { name: 'Missing keywords' })
    expect(within(missing).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Apache Kafka weight 2 · strong',
    ])
    const found = screen.getByRole('list', { name: 'Found keywords' })
    expect(within(found).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Java weight 3 · must-have',
      'Redis weight 2 · strong',
    ])
    const headings = within(section()).getAllByRole('heading', { level: 4 }).map((h) => h.textContent)
    expect(headings).toEqual(['Missing', 'Found'])
    expect(within(section()).getByText('Add a keyword only where the skill is real.')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Resume version' })).toHaveValue(LATEST))
    const scans = fetch.mock.calls.map(([input]) => new Request(input).url).filter((u) => u.includes('/api/ats/'))
    expect(scans).toHaveLength(1)
    expect(new URL(scans[0]).searchParams.has('resume')).toBe(false)
  })

  it('rescans against the version picked', async () => {
    const fetch = stubAts((resume) => scanned(resume ?? LATEST))
    const user = userEvent.setup()
    render(<AtsMatch postingId={uuid()} />)
    const picker = await screen.findByRole('combobox', { name: 'Resume version' })
    expect(within(picker).getAllByRole('option').map((option) => option.textContent)).toEqual([
      expect.stringMatching(/^Backend v2 · .* \(latest\)$/),
      expect.stringMatching(/^Backend v1 · /),
    ])
    await screen.findByTestId('ats-score')

    await user.selectOptions(picker, OLDER)

    await waitFor(() => expect(screen.getByTestId('ats-score')).toHaveTextContent('100%'))
    expect(screen.getByTestId('ats-verdict')).toHaveTextContent('Keywords: Pass')
    expect(screen.queryByRole('list', { name: 'Missing keywords' })).not.toBeInTheDocument()
    expect(picker).toHaveValue(OLDER)
    const last = fetch.mock.calls.map(([input]) => new Request(input).url).filter((u) => u.includes('/api/ats/')).at(-1)
    expect(new URL(last!).searchParams.get('resume')).toBe(OLDER)
  })

  it('lists other skills the job names under the keyword breakdown, with a note that they leave the score alone', async () => {
    stubAts(() => ({ ...scanned(LATEST), skillGaps: ['Terraform', 'Golang'] }))
    render(<AtsMatch postingId={uuid()} />)

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    const gaps = screen.getByRole('list', { name: 'Other skills this job names' })
    expect(within(gaps).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Terraform', 'Golang'])
    expect(within(section()).getAllByRole('heading', { level: 4 }).map((h) => h.textContent)).toEqual([
      'Missing',
      'Found',
      'Other skills this job names',
    ])
    const note = screen.getByTestId('ats-skill-gaps-note')
    expect(note).toHaveTextContent('do not affect the score')
    expect(note).toHaveTextContent('If you have the skill, add it to your resume; to score it, add it to ats.keywords')
    expect(note).toHaveTextContent('if it is already there under another spelling, add this spelling as an alias')
    expect(note).toHaveTextContent("Never add a skill you don't have.")
    expect(
      screen.getByText('Add a keyword only where the skill is real.').compareDocumentPosition(gaps) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
  })

  it('hides the other skills when there are none', async () => {
    stubAts(() => scanned(LATEST))
    render(<AtsMatch postingId={uuid()} />)

    await screen.findByTestId('ats-score')
    expect(screen.queryByRole('list', { name: 'Other skills this job names' })).not.toBeInTheDocument()
    expect(screen.queryByTestId('ats-skill-gaps-note')).not.toBeInTheDocument()
  })

  it('lists other skills under the no-known-keywords message', async () => {
    stubAts(() => unscored('NO_KNOWN_KEYWORDS', LATEST, ['Golang', 'Rust']))
    render(<AtsMatch postingId={uuid()} />)

    expect(await screen.findByTestId('ats-no-keywords')).toHaveTextContent('No known keywords')
    const gaps = screen.getByRole('list', { name: 'Other skills this job names' })
    expect(within(gaps).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Golang', 'Rust'])
    expect(screen.getByTestId('ats-skill-gaps-note')).toHaveTextContent('do not affect the score')
    expect(screen.queryByTestId('ats-score')).not.toBeInTheDocument()
  })

  it('suggests how to tailor the resume after the other skills, leaving the score alone', async () => {
    stubAts(() => ({ ...scanned(LATEST), skillGaps: ['Terraform', 'Rust'], tailoring: TAILORING }))
    render(<AtsMatch postingId={uuid()} />)

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    expect(within(section()).getAllByRole('heading', { level: 4 }).map((h) => h.textContent)).toEqual([
      'Missing',
      'Found',
      'Other skills this job names',
      'Tailor this resume',
    ])
    expect(within(section()).getAllByRole('heading', { level: 5 }).map((h) => h.textContent)).toEqual([
      'Add — your profile backs these',
      'Real gaps — learn or leave out',
      'Lead with these in your summary',
    ])
    const add = screen.getByRole('list', { name: 'Add — your profile backs these' })
    expect(within(add).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Apache Kafka (raises the ATS score): add it to your Skills section. Your profile says ' +
        '“Apache Kafka and MQTT messaging.”',
      'Terraform: add it to Skills, and mention it in the experience this fact describes. Your profile says ' +
        '“Provisioned the staging cluster with Terraform.”',
    ])
    const gaps = screen.getByRole('list', { name: 'Real gaps — learn or leave out' })
    expect(within(gaps).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Docker (an ATS keyword: lowers the score)',
      'Rust',
    ])
    const lead = screen.getByRole('list', { name: 'Lead with these in your summary' })
    expect(within(lead).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Java', 'Redis'])
    expect(screen.getByTestId('ats-tailoring-note')).toHaveTextContent(
      'These are suggestions only: nothing in your resume or profile is changed.',
    )
    expect(
      screen.getByRole('list', { name: 'Other skills this job names' }).compareDocumentPosition(add) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
  })

  it('names the word a fact was found by only when it is not the skill’s own term', async () => {
    const tailoring: Tailoring = {
      add: [
        {
          term: 'Redis',
          source: 'KEYWORD',
          factId: 'perf',
          factText: 'Added caching to the search service.',
          matched: 'caching',
          where: 'SKILLS_AND_EXPERIENCE',
        },
        {
          term: 'Kafka',
          source: 'SKILL',
          factId: 'events',
          factText: 'Event pipelines on Apache Kafka',
          matched: 'Apache Kafka',
          where: 'SKILLS',
        },
        {
          term: 'Python',
          source: 'SKILL',
          factId: 'scripts',
          factText: 'Scripts in python3 and Bash.',
          matched: 'python3',
          where: 'SKILLS',
        },
      ],
      gaps: [],
      leadWith: [],
    }
    stubAts(() => ({ ...scanned(LATEST), tailoring }))
    render(<AtsMatch postingId={uuid()} />)

    const add = await screen.findByRole('list', { name: 'Add — your profile backs these' })
    expect(within(add).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Redis (raises the ATS score): add it to Skills, and mention it in the experience this fact describes. ' +
        'Your profile mentions “caching”, which your ATS keywords count as Redis: “Added caching to the search service.”',
      'Kafka: add it to your Skills section. Your profile mentions “Apache Kafka”, another name for Kafka: ' +
        '“Event pipelines on Apache Kafka.”',
      'Python: add it to your Skills section. Your profile says “Scripts in python3 and Bash.”',
    ])
    expect(add).not.toHaveTextContent('perf')
    expect(add).not.toHaveTextContent('events')
  })

  it('hides an empty tailoring list, and the whole section when every list is empty', async () => {
    let tailoring: Tailoring = { ...TAILORING, add: [], leadWith: [] }
    const user = userEvent.setup()
    stubAts((resume) => ({ ...scanned(resume ?? LATEST), tailoring }))
    render(<AtsMatch postingId={uuid()} />)

    expect(await screen.findByRole('list', { name: 'Real gaps — learn or leave out' })).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Add — your profile backs these' })).not.toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Lead with these in your summary' })).not.toBeInTheDocument()

    tailoring = NO_TAILORING
    await user.selectOptions(await screen.findByRole('combobox', { name: 'Resume version' }), OLDER)

    await waitFor(() => expect(screen.getByTestId('ats-score')).toHaveTextContent('100%'))
    expect(screen.queryByRole('heading', { name: 'Tailor this resume' })).not.toBeInTheDocument()
    expect(screen.queryByTestId('ats-tailoring-note')).not.toBeInTheDocument()
  })

  it('suggests tailoring under the no-known-keywords message too', async () => {
    const tailoring: Tailoring = { add: [TAILORING.add[1]], gaps: [{ term: 'Rust', source: 'SKILL' }], leadWith: [] }
    stubAts(() => unscored('NO_KNOWN_KEYWORDS', LATEST, ['Terraform', 'Rust'], tailoring))
    render(<AtsMatch postingId={uuid()} />)

    expect(await screen.findByTestId('ats-no-keywords')).toBeInTheDocument()
    const add = screen.getByRole('list', { name: 'Add — your profile backs these' })
    expect(within(add).getByText('Terraform')).toBeInTheDocument()
    expect(within(screen.getByRole('list', { name: 'Real gaps — learn or leave out' })).getByText('Rust'))
      .toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Lead with these in your summary' })).not.toBeInTheDocument()
  })

  it('shows no known keywords, and no percentage, when the description names none', async () => {
    stubAts(() => unscored('NO_KNOWN_KEYWORDS'))
    render(<AtsMatch postingId={uuid()} />)

    expect(await screen.findByTestId('ats-no-keywords')).toHaveTextContent('No known keywords')
    expect(screen.queryByTestId('ats-score')).not.toBeInTheDocument()
    expect(section()).not.toHaveTextContent('%')
  })

  it('asks for a description on a preliminary posting', async () => {
    stubAts(() => unscored('NO_DESCRIPTION'))
    render(<AtsMatch postingId={uuid()} />)

    expect(await within(section()).findByText(/Attach a description to scan/)).toBeInTheDocument()
    expect(screen.queryByTestId('ats-score')).not.toBeInTheDocument()
  })

  it('asks for a resume when none is uploaded, with no version picker', async () => {
    stubAts(() => unscored('NO_RESUME', null, ['Golang']), [])
    render(<AtsMatch postingId={uuid()} />)

    expect(await within(section()).findByText(/Upload a resume to scan/)).toBeInTheDocument()
    expect(within(section()).getByRole('link', { name: 'Go to Resumes' })).toHaveAttribute('href', '#/resumes')
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Other skills this job names' })).not.toBeInTheDocument()
  })

  it('says an ATS would read nothing from a PDF without text', async () => {
    stubAts(() => unscored('NO_RESUME_TEXT', LATEST, ['Golang']))
    render(<AtsMatch postingId={uuid()} />)

    const message = await screen.findByTestId('ats-no-text')
    expect(message).toHaveTextContent('An ATS would read nothing from this file')
    expect(message).toHaveTextContent('a scan, an image, or an encrypted or damaged file')
    expect(screen.queryByTestId('ats-score')).not.toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Other skills this job names' })).not.toBeInTheDocument()
  })

  it('says when the scan fails', async () => {
    stubAts(() => problem(404))
    render(<AtsMatch postingId={uuid()} />)

    expect(await within(section()).findByRole('alert')).toHaveTextContent('ATS match unavailable: HTTP 404')
  })

  it('appears on a posting detail page, scanning that posting against the latest version', async () => {
    const detail = postingDetail({ description: 'Java, Kafka and Redis.' })
    const fetch = stubBackend((_request, url) => {
      if (url.pathname === `/api/inbox/postings/${detail.posting.id}`) return json(detail)
      if (url.pathname === '/api/resumes') return json({ versions: VERSIONS })
      if (url.pathname === `/api/ats/postings/${detail.posting.id}`) return json(scanned(LATEST))
      return undefined
    })
    render(<PostingDetail id={detail.posting.id} />)

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    expect(screen.getByTestId('ats-verdict')).toHaveTextContent('Keywords: Needs work')
    expect(within(screen.getByRole('list', { name: 'Missing keywords' })).getByText('Apache Kafka')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => new Request(input).url.includes(`/api/ats/postings/${detail.posting.id}`)))
      .toBe(true)
  })

  it('rescans once a description is attached to a preliminary posting', async () => {
    const id = uuid()
    let description: string | null = null
    const scans: string[] = []
    stubBackend(async (request, url) => {
      if (url.pathname === `/api/inbox/postings/${id}`) {
        const stage = description === null ? 'PRELIM_SCORED' : 'NEW'
        return json(postingDetail({ posting: posting({ id, stage, scoreKind: 'PRELIM' }), description }))
      }
      if (url.pathname === `/api/postings/${id}/description` && request.method === 'POST') {
        description = ((await request.json()) as { description: string }).description
        return json({ postingId: id, outcome: 'UPDATED', stage: 'NEW', dropReason: null, runId: null })
      }
      if (url.pathname === '/api/resumes') return json({ versions: VERSIONS })
      if (url.pathname === `/api/ats/postings/${id}`) {
        scans.push(url.href)
        return json(description === null ? unscored('NO_DESCRIPTION') : scanned(LATEST))
      }
      return undefined
    })
    const user = userEvent.setup()
    render(<PostingDetail id={id} />)

    expect(await within(await screen.findByRole('region', { name: 'ATS match' })).findByText(/Attach a description to scan/))
      .toBeInTheDocument()
    expect(scans).toHaveLength(1)

    await user.type(screen.getByLabelText('Attach the full description'), 'Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Attach and score' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    expect(scans).toHaveLength(2)
  })
})
