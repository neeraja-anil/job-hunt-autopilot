import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import type { components } from './api/schema'
import { TRACK_DELAY_MS } from './postingActions'
import { json, type Route, stubBackend } from './test/fakeBackend'
import { posting } from './test/fixtures'

type Posting = components['schemas']['InboxPosting']

type Answer = { postings?: Posting[]; total?: number; sources?: string[]; runStartedAt?: string | null }

/**
 * The shell's count reads, and All jobs answering `answer` for every query, or a problem when it returns a Response;
 * `actions` answers anything else first (a posting action). Returns the All jobs queries made, as `URLSearchParams`
 * strings.
 */
function stubAllJobs(answer: (params: URLSearchParams) => Answer | Response, actions?: Route) {
  const queries: string[] = []
  stubBackend(async (request, url) => {
    const acted = await actions?.(request, url)
    if (acted) return acted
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

/** The collapsed More filters section, and its summary (which counts the folded filters set). */
function moreFilters() {
  return moreSummary().closest('details')
}

function moreSummary() {
  return screen.getByText(/^More filters/)
}

afterEach(() => {
  vi.useRealTimers()
})

describe('All jobs', () => {
  it('lists every posting with its status and summary, title linking to the posting, with its quick actions', async () => {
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
    // Track and Dismiss on a qualifying posting, Restore on a dropped one, nothing on one processing or applied.
    expect(
      within(jobs())
        .getAllByRole('listitem')
        .map((item) => within(item).queryAllByRole('button').map((button) => button.textContent)),
    ).toEqual([
      ['Track', 'Dismiss'],
      [],
      [],
      [],
      ['Restore'],
      ['Restore'],
      ['Restore'],
      [],
      ['Restore'],
    ])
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

  it('filters by a source from the collapsed More filters, counting it in the summary', async () => {
    const queries = stubAllJobs(() => ({ postings: [posting()], sources: ['himalayas', 'naukri'] }))
    window.location.hash = '#/all'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('list', { name: 'Postings' })
    expect(moreFilters()).not.toHaveAttribute('open')
    expect(moreSummary()).toHaveTextContent(/^More filters$/)
    const select = screen.getByRole('combobox', { name: 'Source' })
    expect(within(select).getAllByRole('option').map((option) => option.textContent)).toEqual([
      'Any source',
      'Himalayas',
      'Naukri alert',
    ])
    await user.click(moreSummary())
    await user.selectOptions(select, 'naukri')
    await waitFor(() => expect(window.location.hash).toBe('#/all?source=naukri'))
    await waitFor(() => expect(queries).toContain('source=naukri'))
    expect(moreFilters()).toHaveAttribute('open')
    expect(moreSummary()).toHaveTextContent(/^More filters \(1\)$/)

    await user.selectOptions(screen.getByRole('combobox', { name: 'Source' }), '')
    await waitFor(() => expect(window.location.hash).toBe('#/all'))
    expect(moreFilters()).toHaveAttribute('open')
    expect(moreSummary()).toHaveTextContent(/^More filters$/)
  })

  it('counts a source set by the link in the More filters summary', async () => {
    stubAllJobs(() => ({ postings: [posting()], sources: ['himalayas', 'naukri'] }))
    window.location.hash = '#/all?source=himalayas'
    render(<App />)

    await screen.findByRole('list', { name: 'Postings' })
    expect(moreSummary()).toHaveTextContent(/^More filters \(1\)$/)
    expect(screen.getByRole('combobox', { name: 'Source' })).toHaveValue('himalayas')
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

  it('reloads the list after a Dismiss, the row updating in place at the same filters', async () => {
    let row = posting({ title: 'Kochi Java', stage: 'SCORED' })
    const queries = stubAllJobs(
      () => ({ postings: [row] }),
      (request, url) => {
        if (request.method !== 'POST' || url.pathname !== `/api/postings/${row.id}/dismiss`) return undefined
        row = { ...row, stage: 'DROPPED', dropReason: 'USER_DISMISSED' }
        return new Response(null, { status: 204 })
      },
    )
    window.location.hash = '#/all?q=kochi'
    const user = userEvent.setup()
    render(<App />)

    await waitFor(() => expect(screen.getByTestId('job-status')).toHaveTextContent('Qualified'))
    await user.click(screen.getByRole('button', { name: 'Dismiss Kochi Java at Acme' }))

    await screen.findByText('Dismissed “Kochi Java”.')
    await waitFor(() => expect(screen.getByTestId('job-status')).toHaveTextContent('Dismissed'))
    expect(screen.getByRole('button', { name: 'Restore Kochi Java at Acme' })).toBeInTheDocument()
    expect(queries).toEqual(['q=kochi', 'q=kochi'])
    expect(window.location.hash).toBe('#/all?q=kochi')
  })

  it('posts a waiting Track at once when the filters change', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const row = posting({ title: 'Kochi Java', stage: 'SCORED' })
    const tracks: Request[] = []
    stubAllJobs(
      () => ({ postings: [row] }),
      (request, url) => {
        if (request.method !== 'POST' || url.pathname !== `/api/tracking/postings/${row.id}/applications`) {
          return undefined
        }
        tracks.push(request)
        return new Response(JSON.stringify({ status: 409, title: 'Conflict' }), {
          status: 409,
          headers: { 'Content-Type': 'application/problem+json' },
        })
      },
    )
    window.location.hash = '#/all'
    render(<App />)

    fireEvent.click(await screen.findByRole('button', { name: 'Track Kochi Java at Acme' }))
    act(() => vi.advanceTimersByTime(1000))
    expect(tracks).toHaveLength(0)
    fireEvent.click(chip('Too old'))

    await waitFor(() => expect(tracks).toHaveLength(1))
    expect(window.location.hash).toBe('#/all?status=too-old')
    act(() => vi.advanceTimersByTime(TRACK_DELAY_MS * 2))
    expect(tracks).toHaveLength(1)
  })
})
