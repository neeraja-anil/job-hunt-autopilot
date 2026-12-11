import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import App from './App'
import type { components } from './api/schema'
import { json, stubBackend } from './test/fakeBackend'
import { posting } from './test/fixtures'

type Posting = components['schemas']['InboxPosting']

type Answer = { postings?: Posting[]; total?: number; sources?: string[]; runStartedAt?: string | null }

/**
 * The shell's count reads, and All jobs answering `answer` for every query, or a problem when it returns a Response.
 * Returns the All jobs queries made, as `URLSearchParams` strings.
 */
function stubAllJobs(answer: (params: URLSearchParams) => Answer | Response) {
  const queries: string[] = []
  stubBackend((_request, url) => {
    if (url.pathname === '/api/inbox/postings/all') {
      queries.push(url.searchParams.toString())
      const result = answer(url.searchParams)
      if (result instanceof Response) return result
      const postings = result.postings ?? []
      return json({
        postings,
        total: result.total ?? postings.length,
        sources: result.sources ?? [],
        runStartedAt: result.runStartedAt ?? null,
      })
    }
    if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
    if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
    return undefined
  })
  return queries
}

function jobs() {
  return screen.getByRole('list', { name: 'Postings' })
}

function chip(name: string) {
  return within(screen.getByRole('group', { name: 'Status' })).getByRole('button', { name })
}

describe('All jobs', () => {
  it('lists every posting with its status and summary, title linking to the posting, with no actions', async () => {
    const stale = posting({ title: 'Naukri Java Developer', stage: 'DROPPED', dropReason: 'STALE', score: 45 })
    const listed = [
      posting({ title: 'Qualified', stage: 'SCORED' }),
      posting({ title: 'Restored', stage: 'NEW', awaitingScore: true, score: null }),
      posting({ title: 'Fresh', stage: 'NEW', score: null }),
      posting({ title: 'Stuck', stage: 'NEEDS_ATTENTION', score: null }),
      posting({ title: 'Below', stage: 'DROPPED', dropReason: 'BELOW_THRESHOLD' }),
      posting({ title: 'Excluded', stage: 'DROPPED', dropReason: 'EXCLUDED' }),
      posting({ title: 'Dismissed', stage: 'DROPPED', dropReason: 'USER_DISMISSED' }),
      posting({ title: 'Applied', stage: 'APPLIED' }),
      stale,
    ]
    const queries = stubAllJobs(() => ({ postings: listed }))
    window.location.hash = '#/all'
    render(<App />)

    await waitFor(() => expect(within(jobs()).getAllByTestId('job-status')).toHaveLength(9))
    expect(within(jobs()).getAllByTestId('job-status').map((badge) => badge.textContent)).toEqual([
      'Qualified',
      'Qualified',
      'Processing',
      'Processing',
      'Below threshold',
      'Excluded',
      'Dismissed',
      'Applied',
      'Too old',
    ])
    expect(screen.getByRole('link', { name: 'Naukri Java Developer' })).toHaveAttribute('href', `#/posting/${stale.id}`)
    expect(within(jobs()).queryByRole('button')).toBeNull()
    expect(screen.getByTestId('job-total')).toHaveTextContent('9 jobs.')
    expect(chip('All')).toHaveAttribute('aria-pressed', 'true')
    expect(queries).toEqual([''])
    expect(within(screen.getByRole('navigation', { name: 'Views' })).getByRole('link', { name: 'All jobs' }))
      .toHaveAttribute('aria-current', 'page')
  })

  it('keeps the search and status in the hash, so Back and reload restore them', async () => {
    const queries = stubAllJobs((params) => ({
      postings: [posting({ title: `Result for ${params.get('q') ?? ''} ${params.get('status') ?? ''}` })],
    }))
    window.location.hash = '#/all?q=kochi&status=qualified'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('link', { name: 'Result for kochi qualified' })
    const search = screen.getByRole('searchbox', { name: 'Search' })
    expect(search).toHaveValue('kochi')
    expect(chip('Qualified')).toHaveAttribute('aria-pressed', 'true')
    expect(queries).toEqual(['q=kochi&status=qualified'])

    await user.click(chip('Too old'))
    await waitFor(() => expect(window.location.hash).toBe('#/all?q=kochi&status=too-old'))
    await screen.findByRole('link', { name: 'Result for kochi too-old' })
    expect(chip('Too old')).toHaveAttribute('aria-pressed', 'true')

    // The search updates the hash in place: no history entry per pause in typing.
    const entries = window.history.length
    await user.clear(search)
    await user.type(search, 'Acme ')
    await waitFor(() => expect(window.location.hash).toBe('#/all?q=Acme&status=too-old'))
    await screen.findByRole('link', { name: 'Result for Acme too-old' })
    expect(search).toHaveValue('Acme ')
    await user.type(search, 'Labs')
    await waitFor(() => expect(window.location.hash).toBe('#/all?q=Acme+Labs&status=too-old'))
    await screen.findByRole('link', { name: 'Result for Acme Labs too-old' })
    expect(search).toHaveValue('Acme Labs')
    expect(window.history.length).toBe(entries)

    // Back: the hash goes back to an earlier search, and the box follows it.
    window.location.hash = '#/all?q=kochi&status=qualified'
    await screen.findByRole('link', { name: 'Result for kochi qualified' })
    expect(screen.getByRole('searchbox', { name: 'Search' })).toHaveValue('kochi')

    await user.click(chip('All'))
    await waitFor(() => expect(window.location.hash).toBe('#/all?q=kochi'))
  })

  it('filters by a source from the collapsed More filters', async () => {
    const queries = stubAllJobs(() => ({ postings: [posting()], sources: ['himalayas', 'naukri'] }))
    window.location.hash = '#/all'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('list', { name: 'Postings' })
    const more = screen.getByText('More filters').closest('details')
    expect(more).not.toHaveAttribute('open')
    const select = screen.getByRole('combobox', { name: 'Source' })
    expect(within(select).getAllByRole('option').map((option) => option.textContent)).toEqual([
      'Any source',
      'Himalayas',
      'Naukri alert',
    ])
    await user.click(screen.getByText('More filters'))
    await user.selectOptions(select, 'naukri')
    await waitFor(() => expect(window.location.hash).toBe('#/all?source=naukri'))
    await waitFor(() => expect(queries).toContain('source=naukri'))
    expect(screen.getByText('More filters').closest('details')).toHaveAttribute('open')

    await user.selectOptions(screen.getByRole('combobox', { name: 'Source' }), '')
    await waitFor(() => expect(window.location.hash).toBe('#/all'))
    expect(screen.getByText('More filters').closest('details')).toHaveAttribute('open')
  })

  it('says how many it cut when over 200', async () => {
    stubAllJobs(() => ({ postings: Array.from({ length: 200 }, () => posting()), total: 1832 }))
    window.location.hash = '#/all'
    render(<App />)

    expect(await screen.findByTestId('job-total')).toHaveTextContent('Showing 200 of 1,832; narrow the search.')
  })

  it('opened from a Run health row, shows a removable banner naming the source and the Run', async () => {
    const runId = '00000000-0000-4000-8000-00000000abcd'
    const queries = stubAllJobs((params) =>
      params.get('run')
        ? {
            postings: [posting({ title: 'Naukri alert job', stage: 'DROPPED', dropReason: 'STALE' })],
            runStartedAt: '2026-11-04T05:30:00+05:30',
            sources: ['himalayas', 'naukri'],
          }
        : { postings: [posting({ title: 'Any job' }), posting({ title: 'Another job' })] },
    )
    window.location.hash = `#/all?q=java&status=too-old&run=${runId}&source=alerts`
    const user = userEvent.setup()
    render(<App />)

    const banner = await screen.findByTestId('run-banner')
    await waitFor(() =>
      expect(banner).toHaveTextContent('New from Job-alert emails in the Run started 4 Nov 2026, 5:30 am IST.'),
    )
    expect(within(jobs()).getByTestId('job-status')).toHaveTextContent('Too old')
    expect(queries).toEqual([`q=java&source=alerts&status=too-old&run=${runId}`])

    await user.click(within(banner).getByRole('button', { name: 'Remove filter' }))
    await waitFor(() => expect(window.location.hash).toBe('#/all?q=java&status=too-old'))
    await screen.findByRole('link', { name: 'Another job' })
    expect(screen.queryByTestId('run-banner')).not.toBeInTheDocument()
    expect(queries.at(-1)).toBe('q=java&status=too-old')
  })

  it('names no source in the banner for a run with none', async () => {
    stubAllJobs(() => new Response(JSON.stringify({ status: 400, title: 'Bad Request' }), {
      status: 400,
      headers: { 'Content-Type': 'application/problem+json' },
    }))
    window.location.hash = '#/all?run=00000000-0000-4000-8000-00000000abcd'
    render(<App />)

    expect(await screen.findByTestId('run-banner')).toHaveTextContent(/^New in the Run\.Remove filter$/)
  })

  it('offers no Clear filters link when no filter is set', async () => {
    stubAllJobs(() => new Response(JSON.stringify({ status: 500, title: 'Error' }), {
      status: 500,
      headers: { 'Content-Type': 'application/problem+json' },
    }))
    window.location.hash = '#/all'
    render(<App />)

    const error = await screen.findByText(/Jobs unavailable: HTTP 500/)
    expect(within(error).queryByRole('link')).toBeNull()
  })

  it('shows the error and a Clear filters link for a bad filter', async () => {
    stubAllJobs((params) =>
      params.get('status') === 'FOO'
        ? new Response(JSON.stringify({ status: 400, title: 'Bad Request', detail: 'Unknown status' }), {
            status: 400,
            headers: { 'Content-Type': 'application/problem+json' },
          })
        : { postings: [posting({ title: 'Any job' })] },
    )
    window.location.hash = '#/all?status=FOO'
    const user = userEvent.setup()
    render(<App />)

    const error = await screen.findByText(/Jobs unavailable: Unknown status/)
    const clear = within(error).getByRole('link', { name: 'Clear filters' })
    expect(clear).toHaveAttribute('href', '#/all')
    await user.click(clear)
    await screen.findByRole('link', { name: 'Any job' })
  })
})
