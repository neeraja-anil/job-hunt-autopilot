import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { components } from './api/schema'
import { AtsScanner } from './AtsScanner'
import { json, problem, stubBackend } from './test/fakeBackend'

type Scan = components['schemas']['AtsDescriptionScan']
type Check = components['schemas']['AtsFormatCheckView']
type Tailoring = components['schemas']['Tailoring']
type Version = components['schemas']['ResumeVersionView']

const LATEST = 'b'.repeat(64)
const OLDER = 'a'.repeat(64)

const VERSIONS: Version[] = [
  { hash: LATEST, label: 'Backend v2', fileName: 'v2.pdf', sizeBytes: 1000, uploadedAt: '2026-11-20T10:00:00+05:30' },
  { hash: OLDER, label: 'Backend v1', fileName: 'v1.pdf', sizeBytes: 1000, uploadedAt: '2026-11-10T10:00:00+05:30' },
]

const LABELS: Record<Check['check'], string> = {
  HEADINGS: 'Standard section headings extract (any common wording)',
  TITLE_IN_HEADER: 'A target title appears in the header',
  EMAIL: 'Email present',
  PHONE: 'Phone present',
  CITY_IN_HEADER: 'A target city appears in the header',
}

const NO_TAILORING: Tailoring = { add: [], gaps: [], leadWith: [] }

/** Kafka backed by a list fact, AWS through its alias Azure, Rust a real gap; Java and Redis to lead with. */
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
      term: 'AWS',
      source: 'KEYWORD',
      factId: 'cloud',
      factText: 'Deployed on Azure.',
      matched: 'Azure',
      where: 'SKILLS',
    },
  ],
  gaps: [{ term: 'Rust', source: 'SKILL' }],
  leadWith: ['Java', 'Redis'],
}

/** The five checks, all passing except those named. */
function checks(...failing: Check['check'][]): Check[] {
  return (Object.keys(LABELS) as Check['check'][]).map((check) => ({
    check,
    label: LABELS[check],
    pass: !failing.includes(check),
    missing: [],
  }))
}

/** Java 3, Kafka 2, Redis 2 mentioned; `all` found or only Java and Redis. */
function scanned(resumeHash: string, all: boolean, failing: Check['check'][] = []): Scan {
  const pass = all
  return {
    state: 'SCANNED',
    resumeHash,
    score: all ? 100 : 71,
    passMark: 80,
    pass,
    keywords: [
      { term: 'Java', weight: 3, found: true },
      { term: 'Apache Kafka', weight: 2, found: all },
      { term: 'Redis', weight: 2, found: true },
    ],
    skillGaps: [],
    tailoring: NO_TAILORING,
    checks: checks(...failing),
    verdict: pass && failing.length === 0 ? 'PASS' : 'NEEDS_WORK',
  }
}

function unscored(
  state: Scan['state'],
  withChecks: boolean,
  resumeHash: string | null = LATEST,
  skillGaps: string[] = [],
  tailoring: Tailoring = NO_TAILORING,
): Scan {
  return {
    state,
    resumeHash,
    score: null,
    passMark: 80,
    pass: null,
    keywords: [],
    skillGaps,
    tailoring,
    checks: withChecks ? checks() : [],
    verdict: null,
  }
}

type Body = { description: string; resume?: string | null }

/** Answers the versions list and the scan; `answer` gets the request body. */
function stubScanner(answer: (body: Body) => Scan | Response, versions: Version[] = VERSIONS) {
  const bodies: Body[] = []
  const fetch = stubBackend(async (request, url) => {
    if (url.pathname === '/api/resumes') return json({ versions })
    if (url.pathname === '/api/ats/scan' && request.method === 'POST') {
      const body = (await request.json()) as Body
      bodies.push(body)
      const result = answer(body)
      return result instanceof Response ? result : json(result)
    }
    return undefined
  })
  return { fetch, bodies }
}

async function paste(text: string) {
  const user = userEvent.setup()
  await user.type(screen.getByLabelText('Job description'), text)
  return user
}

function results() {
  return screen.getByRole('region', { name: 'Scan results' })
}

function checkRows() {
  return within(screen.getByRole('list', { name: 'Format checks' }))
    .getAllByRole('listitem')
    .map((item) => item.textContent)
}

describe('AtsScanner', () => {
  it('scans the pasted description against the latest version: score, verdict, missing, found, checks and the note', async () => {
    const { bodies } = stubScanner(() => scanned(LATEST, true))
    render(<AtsScanner />)
    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Resume version' })).toHaveValue(LATEST))

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('100%')
    expect(screen.getByTestId('ats-verdict')).toHaveTextContent('Pass')
    expect(screen.queryByRole('list', { name: 'Missing keywords' })).not.toBeInTheDocument()
    expect(within(screen.getByRole('list', { name: 'Found keywords' })).getAllByRole('listitem').map((i) => i.textContent))
      .toEqual(['Java weight 3 · must-have', 'Apache Kafka weight 2 · strong', 'Redis weight 2 · strong'])
    expect(checkRows()).toEqual([
      'Pass Standard section headings extract (any common wording)',
      'Pass A target title appears in the header',
      'Pass Email present',
      'Pass Phone present',
      'Pass A target city appears in the header',
    ])
    expect(within(results()).getByText('Add a keyword only where the skill is real.')).toBeInTheDocument()
    expect(screen.getByTestId('ats-scanned-version')).toHaveTextContent('Scanned against Backend v2')
    expect(bodies).toEqual([{ description: 'Java, Kafka and Redis.', resume: null }])
  })

  it('lists missing keywords first, then found, and needs work when keywords fall short', async () => {
    stubScanner(() => scanned(LATEST, false))
    render(<AtsScanner />)

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    expect(screen.getByTestId('ats-verdict')).toHaveTextContent('Needs work')
    expect(within(results()).getAllByRole('heading', { level: 4 }).map((h) => h.textContent)).toEqual([
      'Missing',
      'Found',
      'Format checks',
    ])
    expect(within(screen.getByRole('list', { name: 'Missing keywords' })).getAllByRole('listitem').map((i) => i.textContent))
      .toEqual(['Apache Kafka weight 2 · strong'])
  })

  it('needs work when the keywords pass but a format check fails', async () => {
    const scan = { ...scanned(LATEST, true, ['PHONE']), score: 90 }
    stubScanner(() => scan)
    render(<AtsScanner />)

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('90%')
    expect(within(results()).getByText('(Keywords: Pass)')).toBeInTheDocument()
    expect(screen.getByTestId('ats-verdict')).toHaveTextContent('Needs work')
    expect(checkRows()).toContain('Fail Phone present')
    expect(results()).toHaveTextContent(
      '(Pass needs a keyword match of 80% or more and every format check passing)',
    )
    expect(results()).toHaveTextContent('(pass mark 80%; weighted over the keywords this description mentions)')
  })

  it('names the missing sections under a failed headings check', async () => {
    const scan = scanned(LATEST, true, ['HEADINGS'])
    scan.checks[0] = { ...scan.checks[0], missing: ['Experience', 'Education'] }
    stubScanner(() => scan)
    render(<AtsScanner />)

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-check-missing-HEADINGS')).toHaveTextContent('Missing: Experience, Education')
    expect(checkRows()[0]).toBe('Fail Standard section headings extract (any common wording)Missing: Experience, Education')
    expect(screen.getByTestId('ats-verdict')).toHaveTextContent('Needs work')
  })

  it('shows no missing line when the headings check passes', async () => {
    stubScanner(() => scanned(LATEST, true))
    render(<AtsScanner />)

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-verdict')).toHaveTextContent('Pass')
    expect(screen.queryByTestId('ats-check-missing-HEADINGS')).not.toBeInTheDocument()
    expect(results()).not.toHaveTextContent('Missing:')
  })

  it('lists other skills the description names between the keywords and the format checks', async () => {
    stubScanner(() => ({ ...scanned(LATEST, false), skillGaps: ['Terraform', 'Golang'] }))
    render(<AtsScanner />)

    const user = await paste('Java, Kafka, Redis, Terraform and Golang.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    const gaps = screen.getByRole('list', { name: 'Other skills this job names' })
    expect(within(gaps).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Terraform', 'Golang'])
    expect(within(results()).getAllByRole('heading', { level: 4 }).map((h) => h.textContent)).toEqual([
      'Missing',
      'Found',
      'Other skills this job names',
      'Format checks',
    ])
    expect(screen.getByTestId('ats-skill-gaps-note')).toHaveTextContent('do not affect the score')
    expect(
      screen.getByText('Add a keyword only where the skill is real.').compareDocumentPosition(gaps) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
  })

  it('lists other skills under the no-known-keywords message', async () => {
    stubScanner(() => unscored('NO_KNOWN_KEYWORDS', true, LATEST, ['Golang', 'Rust']))
    render(<AtsScanner />)

    const user = await paste('Golang and Rust.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-no-keywords')).toHaveTextContent('No known keywords')
    expect(within(screen.getByRole('list', { name: 'Other skills this job names' })).getAllByRole('listitem').map(
      (item) => item.textContent,
    )).toEqual(['Golang', 'Rust'])
    expect(checkRows()).toHaveLength(5)
  })

  it('suggests how to tailor the resume between the other skills and the format checks', async () => {
    stubScanner(() => ({ ...scanned(LATEST, false), skillGaps: ['Rust'], tailoring: TAILORING }))
    render(<AtsScanner />)

    const user = await paste('Java, Kafka, Redis and Rust.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    expect(within(results()).getAllByRole('heading', { level: 4 }).map((h) => h.textContent)).toEqual([
      'Missing',
      'Found',
      'Other skills this job names',
      'Tailor this resume',
      'Format checks',
    ])
    const add = screen.getByRole('list', { name: 'Add — your profile backs these' })
    expect(within(add).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Apache Kafka (raises the ATS score): add it to your Skills section. Your profile says ' +
        '“Apache Kafka and MQTT messaging.”',
      'AWS (raises the ATS score): add it to your Skills section. Your profile mentions “Azure”, which your ATS ' +
        'keywords count as AWS: “Deployed on Azure.”',
    ])
    expect(within(screen.getByRole('list', { name: 'Real gaps — learn or leave out' })).getByText('Rust'))
      .toBeInTheDocument()
    expect(
      within(screen.getByRole('list', { name: 'Lead with these in your summary' }))
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual(['Java', 'Redis'])
    expect(screen.getByTestId('ats-tailoring-note')).toHaveTextContent('nothing in your resume or profile is changed')
    expect(add).not.toHaveTextContent('messaging)')
    expect(add).not.toHaveTextContent('cloud')
  })

  it('suggests tailoring under the no-known-keywords message, with nothing to lead with', async () => {
    const tailoring: Tailoring = { ...TAILORING, add: [], leadWith: [] }
    stubScanner(() => unscored('NO_KNOWN_KEYWORDS', true, LATEST, ['Rust'], tailoring))
    render(<AtsScanner />)

    const user = await paste('Rust.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-no-keywords')).toBeInTheDocument()
    expect(within(screen.getByRole('list', { name: 'Real gaps — learn or leave out' })).getByText('Rust'))
      .toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Add — your profile backs these' })).not.toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Lead with these in your summary' })).not.toBeInTheDocument()
    expect(checkRows()).toHaveLength(5)
  })

  it('hides the tailoring section when it has nothing to suggest', async () => {
    stubScanner(() => scanned(LATEST, false))
    render(<AtsScanner />)

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('71%')
    expect(screen.queryByRole('heading', { name: 'Tailor this resume' })).not.toBeInTheDocument()
    expect(screen.queryByTestId('ats-tailoring-note')).not.toBeInTheDocument()
  })

  it('shows the format checks but no score or verdict when the description names no known keyword', async () => {
    stubScanner(() => unscored('NO_KNOWN_KEYWORDS', true))
    render(<AtsScanner />)

    const user = await paste('We are hiring a pastry chef.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-no-keywords')).toHaveTextContent('No known keywords')
    expect(checkRows()).toHaveLength(5)
    expect(screen.queryByTestId('ats-score')).not.toBeInTheDocument()
    expect(screen.queryByTestId('ats-verdict')).not.toBeInTheDocument()
    expect(results()).not.toHaveTextContent('%')
    expect(screen.queryByRole('list', { name: 'Other skills this job names' })).not.toBeInTheDocument()
  })

  it('says an ATS would read nothing from a PDF without text, with no checks', async () => {
    stubScanner(() => unscored('NO_RESUME_TEXT', false))
    render(<AtsScanner />)

    const user = await paste('Java')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-no-text')).toHaveTextContent('An ATS would read nothing from this file')
    expect(screen.queryByRole('list', { name: 'Format checks' })).not.toBeInTheDocument()
    expect(screen.queryByTestId('ats-verdict')).not.toBeInTheDocument()
  })

  it('asks for a resume when none is uploaded, with no version picker', async () => {
    stubScanner(() => unscored('NO_RESUME', false, null), [])
    render(<AtsScanner />)

    const user = await paste('Java')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await within(results()).findByText(/Upload a resume to scan/)).toBeInTheDocument()
    expect(within(results()).getByRole('link', { name: 'Go to Resumes' })).toHaveAttribute('href', '#/resumes')
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Format checks' })).not.toBeInTheDocument()
  })

  it('keeps Scan disabled until a description is pasted, and for whitespace alone', async () => {
    const { fetch } = stubScanner(() => scanned(LATEST, true))
    render(<AtsScanner />)
    const button = screen.getByRole('button', { name: 'Scan' })
    expect(button).toBeDisabled()

    await paste('   ')
    expect(button).toBeDisabled()

    await paste('Java')
    expect(button).toBeEnabled()
    expect(fetch.mock.calls.some(([input]) => new Request(input).url.includes('/api/ats/scan'))).toBe(false)
  })

  it('keeps Scan disabled for a description over 50,000 characters, naming the limit', async () => {
    stubScanner(() => scanned(LATEST, true))
    render(<AtsScanner />)

    fireEvent.change(screen.getByLabelText('Job description'), { target: { value: 'x'.repeat(50_001) } })

    expect(screen.getByRole('button', { name: 'Scan' })).toBeDisabled()
    expect(screen.getByTestId('character-count')).toHaveTextContent(
      '50,001 / 50,000 characters — 1 too many; shorten the description to scan.',
    )
  })

  it('scans the version picked, and says when the inputs changed since the scan', async () => {
    const { bodies } = stubScanner((body) => scanned(body.resume ?? LATEST, body.resume === OLDER))
    render(<AtsScanner />)
    const picker = await screen.findByRole('combobox', { name: 'Resume version' })
    expect(within(picker).getAllByRole('option').map((option) => option.textContent)).toEqual([
      expect.stringMatching(/^Backend v2 · .* \(latest\)$/),
      expect.stringMatching(/^Backend v1 · /),
    ])

    const user = await paste('Java, Kafka and Redis.')
    await user.selectOptions(picker, OLDER)
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByTestId('ats-score')).toHaveTextContent('100%')
    expect(screen.getByTestId('ats-scanned-version')).toHaveTextContent('Scanned against Backend v1')
    expect(bodies).toEqual([{ description: 'Java, Kafka and Redis.', resume: OLDER }])
    expect(screen.queryByTestId('ats-stale')).not.toBeInTheDocument()

    await user.selectOptions(picker, LATEST)
    expect(screen.getByTestId('ats-stale')).toHaveTextContent('scan again')
    await user.click(screen.getByRole('button', { name: 'Scan' }))
    await waitFor(() => expect(screen.getByTestId('ats-score')).toHaveTextContent('71%'))
    expect(screen.queryByTestId('ats-stale')).not.toBeInTheDocument()
  })

  it('says the result is stale once the description is edited, until it is scanned again', async () => {
    const { bodies } = stubScanner(() => scanned(LATEST, true))
    render(<AtsScanner />)
    await screen.findByRole('combobox', { name: 'Resume version' })

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))
    await screen.findByTestId('ats-score')
    expect(screen.queryByTestId('ats-stale')).not.toBeInTheDocument()

    await user.type(screen.getByLabelText('Job description'), ' And AWS.')
    expect(screen.getByTestId('ats-stale')).toHaveTextContent('scan again')

    await user.click(screen.getByRole('button', { name: 'Scan' }))
    await waitFor(() => expect(screen.queryByTestId('ats-stale')).not.toBeInTheDocument())
    expect(bodies.at(-1)).toEqual({ description: 'Java, Kafka and Redis. And AWS.', resume: null })
  })

  it('is not stale when the latest version is picked again after another', async () => {
    stubScanner((body) => scanned(body.resume ?? LATEST, body.resume === OLDER))
    render(<AtsScanner />)
    const picker = await screen.findByRole('combobox', { name: 'Resume version' })

    const user = await paste('Java, Kafka and Redis.')
    await user.click(screen.getByRole('button', { name: 'Scan' }))
    await screen.findByTestId('ats-score')

    await user.selectOptions(picker, OLDER)
    expect(screen.getByTestId('ats-stale')).toBeInTheDocument()
    await user.selectOptions(picker, LATEST)
    expect(screen.queryByTestId('ats-stale')).not.toBeInTheDocument()
  })

  it('shows the problem when the scan is refused', async () => {
    stubScanner(
      () =>
        new Response(JSON.stringify({ status: 404, detail: 'No resume version abc.' }), {
          status: 404,
          headers: { 'Content-Type': 'application/problem+json' },
        }),
    )
    render(<AtsScanner />)

    const user = await paste('Java')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Scan failed: No resume version abc.')
  })

  it('shows the status when the scan fails without a detail', async () => {
    stubScanner(() => problem(500))
    render(<AtsScanner />)

    const user = await paste('Java')
    await user.click(screen.getByRole('button', { name: 'Scan' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Scan failed: HTTP 500')
  })
})
