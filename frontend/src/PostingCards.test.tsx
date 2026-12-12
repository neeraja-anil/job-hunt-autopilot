import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import type { components } from './api/schema'
import { TRACK_DELAY_MS } from './postingActions'
import { PostingSummary } from './PostingSummary'
import { json, problem, stubBackend } from './test/fakeBackend'
import { application, applicationDetail, posting, postingDetail } from './test/fixtures'

type Posting = components['schemas']['InboxPosting']
type Application = components['schemas']['TrackerApplication']

afterEach(() => {
  vi.useRealTimers()
})

/** The sidebar's count of `name` (today, week, tracker, reply). */
function count(name: string) {
  return screen.getByTestId(`count-${name}`)
}

/** One card's list item, by its posting's title. */
function card(title: string) {
  return screen.getByRole('link', { name: title }).closest('li') as HTMLElement
}

/**
 * A small live backend: the morning views list `live` postings by stage, the tracker lists `applied`, and Track,
 * Dismiss and Restore change them. `trackStatus` makes Track fail with that status. Returns the requests made.
 */
function stubLive(initial: Posting[], options: { trackStatus?: number } = {}) {
  const state = { live: [...initial], applied: [] as Application[] }
  const requests: Request[] = []
  const fetch = stubBackend((request, url) => {
    requests.push(request)
    if (url.pathname === '/api/inbox/postings') {
      const view = url.searchParams.get('view')
      const postings = state.live.filter((p) =>
        view === 'dismissed'
          ? p.dropReason === 'USER_DISMISSED'
          : view === 'below'
            ? p.dropReason === 'BELOW_THRESHOLD'
            : p.stage !== 'DROPPED' && p.stage !== 'APPLIED',
      )
      return json({ lastRunStartedAt: null, postings })
    }
    if (url.pathname === '/api/tracking/applications') {
      const replied = url.searchParams.get('reply') === 'true'
      return json({ applications: replied ? [] : state.applied, companies: [] })
    }
    const track = /^\/api\/tracking\/postings\/([^/]+)\/applications$/.exec(url.pathname)
    if (track && request.method === 'POST') {
      if (options.trackStatus) return problem(options.trackStatus)
      const tracked = state.live.find((p) => p.id === track[1])!
      state.live = state.live.map((p) => (p.id === tracked.id ? { ...p, stage: 'APPLIED' } : p))
      const added = application('APPLIED', { title: tracked.title, company: tracked.company, postingId: tracked.id })
      state.applied = [...state.applied, added]
      return json({ ...applicationDetail(), ...added, resume: { hash: 'abc', label: 'Backend v3', uploadedAt: '2026-11-20T10:00:00+05:30' } }, 201)
    }
    const restore = /^\/api\/postings\/([^/]+)\/restore$/.exec(url.pathname)
    if (restore && request.method === 'POST') {
      state.live = state.live.map((p) =>
        p.id === restore[1] ? { ...p, stage: 'NEW', dropReason: null, awaitingScore: true } : p,
      )
      return json({ id: null }, 202)
    }
    const dismiss = /^\/api\/postings\/([^/]+)\/dismiss$/.exec(url.pathname)
    if (dismiss && request.method === 'POST') {
      state.live = state.live.map((p) =>
        p.id === dismiss[1] ? { ...p, stage: 'DROPPED', dropReason: 'USER_DISMISSED' } : p,
      )
      return new Response(null, { status: 204 })
    }
    return undefined
  })
  return { state, requests, fetch }
}

function trackRequests(requests: Request[]) {
  return requests.filter((request) => request.method === 'POST' && request.url.includes('/api/tracking/postings/'))
}

describe('Score badge', () => {
  it('shows a strong full score as a strong badge, keeping "full score" and "keyword score"', () => {
    render(<PostingSummary posting={posting({ score: 82, scoreKind: 'FULL', scoreBand: 'STRONG' })} linkTitle />)

    const badge = screen.getByTestId('score')
    expect(badge).toHaveClass('score-badge', 'band-strong')
    expect(badge).toHaveTextContent('82 · full score · keyword score, strong match')
    expect(badge).toHaveAttribute('title', 'Strong match')
  })

  it('marks a borderline preliminary score as preliminary', () => {
    render(
      <PostingSummary
        posting={posting({ score: 45, scoreKind: 'PRELIM', scoreBand: 'BORDERLINE', scoreEngine: 'CLAUDE' })}
        linkTitle
      />,
    )

    const badge = screen.getByTestId('score')
    expect(badge).toHaveClass('band-borderline', 'prelim')
    expect(badge).toHaveTextContent('45 · preliminary, borderline match')
    expect(badge).toHaveAttribute('title', 'Borderline match')
    expect(screen.queryByTestId('score-engine')).not.toBeInTheDocument()
  })

  it('takes the band from the server, so a raised profile threshold makes 85 borderline', () => {
    render(<PostingSummary posting={posting({ score: 85, scoreKind: 'FULL', scoreBand: 'BORDERLINE' })} linkTitle />)

    expect(screen.getByTestId('score')).toHaveClass('band-borderline')
    expect(screen.getByTestId('score')).not.toHaveClass('band-strong')
  })

  it('shows a score under the threshold as a below badge', () => {
    render(<PostingSummary posting={posting({ score: 31, scoreKind: 'FULL', scoreBand: 'BELOW' })} linkTitle />)

    expect(screen.getByTestId('score')).toHaveClass('band-below')
    expect(screen.getByTestId('score')).toHaveTextContent('31 · full score · keyword score, below the threshold')
    expect(screen.getByTestId('score')).toHaveAttribute('title', 'Below the threshold')
  })

  it('says No score when there is none', () => {
    render(
      <PostingSummary posting={posting({ score: null, scoreKind: null, scoreEngine: null, scoreBand: null })} linkTitle />,
    )

    expect(screen.getByText('No score')).toBeInTheDocument()
    expect(screen.queryByTestId('score')).not.toBeInTheDocument()
  })
})

describe('Facts line', () => {
  it('shows a location equal to the work mode once', () => {
    render(<PostingSummary posting={posting({ company: 'Acme', location: 'Remote', workMode: 'REMOTE' })} linkTitle />)

    expect(screen.getByText(/^Acme/).closest('p')).toHaveTextContent(/^Acme · Remote$/)
  })

  it('compares case-insensitively', () => {
    render(<PostingSummary posting={posting({ company: 'Acme', location: 'remote', workMode: 'REMOTE' })} linkTitle />)

    expect(screen.getByText(/^Acme/).closest('p')).toHaveTextContent(/^Acme · Remote$/)
  })

  it('keeps a location that differs from the work mode', () => {
    render(<PostingSummary posting={posting({ company: 'Acme', location: 'Kochi', workMode: 'HYBRID' })} linkTitle />)

    expect(screen.getByText(/^Acme/).closest('p')).toHaveTextContent(/^Acme · Kochi · Hybrid$/)
  })
})

describe('Posting card actions', () => {
  it('opens the first http(s) source URL in a new tab, and has no Open job without one', async () => {
    const linked = posting({
      title: 'Linked',
      credits: [
        { sourceName: 'paste', sourceUrl: 'javascript:alert(1)', site: null },
        { sourceName: 'himalayas', sourceUrl: 'https://himalayas.app/jobs/1', site: null },
        { sourceName: 'infopark', sourceUrl: 'https://infopark.in/jobs/2', site: null },
      ],
    })
    const unlinked = posting({ title: 'Unlinked', credits: [] })
    stubLive([linked, unlinked])
    window.location.hash = '#/'
    render(<App />)

    const open = await within(await waitFor(() => card('Linked'))).findByRole('link', {
      name: 'Open job Linked at Acme',
    })
    expect(open).toHaveAttribute('href', 'https://himalayas.app/jobs/1')
    expect(open).toHaveAttribute('target', '_blank')
    expect(open.getAttribute('rel')).toContain('noopener')
    expect(within(card('Unlinked')).queryByRole('link', { name: /^Open job/ })).not.toBeInTheDocument()
  })

  it.each([
    ['#/dismissed', 'Dismissed (last 7 days)', 'USER_DISMISSED'],
    ['#/below', 'Below threshold (last 7 days)', 'BELOW_THRESHOLD'],
  ] as const)('offers Restore and Open job, not Track or Dismiss, on %s', async (hash, heading, dropReason) => {
    stubLive([
      posting({
        title: 'Dropped',
        stage: 'DROPPED',
        dropReason,
        credits: [{ sourceName: 'himalayas', sourceUrl: 'https://himalayas.app/jobs/1', site: null }],
      }),
    ])
    window.location.hash = hash
    render(<App />)

    await screen.findByRole('heading', { name: heading })
    const item = await waitFor(() => card('Dropped'))
    expect(within(item).getByRole('button', { name: 'Restore Dropped at Acme' })).toBeInTheDocument()
    expect(within(item).getByRole('link', { name: 'Open job Dropped at Acme' })).toBeInTheDocument()
    expect(within(item).queryByRole('button', { name: /^Track/ })).not.toBeInTheDocument()
    expect(within(item).queryByRole('button', { name: /^Dismiss/ })).not.toBeInTheDocument()
  })

  it('reloads the sidebar counts after a Dismiss, without navigating', async () => {
    stubLive([posting({ title: 'Java Backend Engineer' }), posting({ title: 'Spring Developer' })])
    window.location.hash = '#/'
    const user = userEvent.setup()
    render(<App />)

    await waitFor(() => expect(count('today')).toHaveTextContent('2'))
    await user.click(await screen.findByRole('button', { name: 'Dismiss Java Backend Engineer at Acme' }))
    await screen.findByText('Dismissed “Java Backend Engineer”.')

    await waitFor(() => expect(count('today')).toHaveTextContent('1'))
    expect(count('week')).toHaveTextContent('1')
    expect(window.location.hash).toBe('#/')
  })

  it('reloads the list and sidebar counts after a Restore', async () => {
    stubLive([posting({ title: 'Dismissed Job', stage: 'DROPPED', dropReason: 'USER_DISMISSED' })])
    window.location.hash = '#/dismissed'
    const user = userEvent.setup()
    render(<App />)

    await waitFor(() => expect(count('today')).toHaveTextContent('0'))
    await user.click(await screen.findByRole('button', { name: 'Restore Dismissed Job at Acme' }))
    await screen.findByText('Restored “Dismissed Job”; it will be scored in a Run.')

    await waitFor(() => expect(screen.queryByRole('link', { name: 'Dismissed Job' })).not.toBeInTheDocument())
    expect(await screen.findByTestId('empty')).toBeInTheDocument()
    await waitFor(() => expect(count('today')).toHaveTextContent('1'))
    expect(count('week')).toHaveTextContent('1')
    expect(window.location.hash).toBe('#/dismissed')
  })
})

describe('Track with Undo', () => {
  it('posts only after the Undo window; the card leaves Today and the Tracker count rises', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { requests } = stubLive([posting({ title: 'Java Backend Engineer' }), posting({ title: 'Spring Developer' })])
    window.location.hash = '#/'
    render(<App />)

    await waitFor(() => expect(count('tracker')).toHaveTextContent('0'))
    fireEvent.click(await screen.findByRole('button', { name: 'Track Java Backend Engineer at Acme' }))

    const item = card('Java Backend Engineer')
    expect(within(item).getByRole('status')).toHaveTextContent('Marking as applied…')
    expect(within(item).getByRole('button', { name: 'Dismiss Java Backend Engineer at Acme' })).toBeDisabled()
    act(() => vi.advanceTimersByTime(TRACK_DELAY_MS - 100))
    expect(trackRequests(requests)).toHaveLength(0)

    act(() => vi.advanceTimersByTime(100))
    expect(trackRequests(requests)).toHaveLength(1)
    await screen.findByText('Marked “Java Backend Engineer” as applied with resume “Backend v3”; it is in the tracker.')
    await waitFor(() => expect(screen.queryByRole('link', { name: 'Java Backend Engineer' })).not.toBeInTheDocument())
    await waitFor(() => expect(count('tracker')).toHaveTextContent('1'))
    expect(count('today')).toHaveTextContent('1')
    expect(window.location.hash).toBe('#/')
  })

  it('moves focus to Undo on Track, and back to Track on Undo', async () => {
    stubLive([posting({ title: 'Java Backend Engineer' })])
    window.location.hash = '#/'
    const user = userEvent.setup()
    render(<App />)

    await user.click(await screen.findByRole('button', { name: 'Track Java Backend Engineer at Acme' }))
    expect(screen.getByRole('button', { name: 'Undo tracking Java Backend Engineer at Acme' })).toHaveFocus()

    await user.click(screen.getByRole('button', { name: 'Undo tracking Java Backend Engineer at Acme' }))
    expect(screen.getByRole('button', { name: 'Track Java Backend Engineer at Acme' })).toHaveFocus()
  })

  it('writes nothing when undone within the window, and leaves the card as it was', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { requests } = stubLive([posting({ title: 'Java Backend Engineer' })])
    window.location.hash = '#/'
    render(<App />)

    fireEvent.click(await screen.findByRole('button', { name: 'Track Java Backend Engineer at Acme' }))
    act(() => vi.advanceTimersByTime(3000))
    fireEvent.click(screen.getByRole('button', { name: 'Undo tracking Java Backend Engineer at Acme' }))
    act(() => vi.advanceTimersByTime(TRACK_DELAY_MS * 2))

    expect(trackRequests(requests)).toHaveLength(0)
    const item = card('Java Backend Engineer')
    expect(within(item).getByRole('button', { name: 'Track Java Backend Engineer at Acme' })).toBeEnabled()
    expect(within(item).getByRole('button', { name: 'Dismiss Java Backend Engineer at Acme' })).toBeEnabled()
    expect(within(item).queryByText('Marking as applied…')).not.toBeInTheDocument()
  })

  it('posts at once, with keepalive, when the view changes during the window', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { requests } = stubLive([posting({ title: 'Java Backend Engineer' })])
    window.location.hash = '#/'
    render(<App />)

    fireEvent.click(await screen.findByRole('button', { name: 'Track Java Backend Engineer at Acme' }))
    act(() => vi.advanceTimersByTime(2000))
    act(() => {
      window.location.hash = '#/week'
      window.dispatchEvent(new HashChangeEvent('hashchange'))
    })

    await waitFor(() => expect(trackRequests(requests)).toHaveLength(1))
    expect(trackRequests(requests)[0].keepalive).toBe(true)
    // The counts reload once the Track is saved, even though the list that asked is gone.
    await waitFor(() => expect(count('tracker')).toHaveTextContent('1'))
    act(() => vi.advanceTimersByTime(TRACK_DELAY_MS * 2))
    expect(trackRequests(requests)).toHaveLength(1)
  })

  it('posts at once when the page is left during the window', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { requests } = stubLive([posting({ title: 'Java Backend Engineer' })])
    window.location.hash = '#/'
    render(<App />)

    fireEvent.click(await screen.findByRole('button', { name: 'Track Java Backend Engineer at Acme' }))
    act(() => {
      window.dispatchEvent(new Event('pagehide'))
    })

    expect(trackRequests(requests)).toHaveLength(1)
    expect(trackRequests(requests)[0].keepalive).toBe(true)
    act(() => vi.advanceTimersByTime(TRACK_DELAY_MS * 2))
    expect(trackRequests(requests)).toHaveLength(1)
  })

  it('warns on a 409 and reloads the list', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { requests } = stubLive([posting({ title: 'Java Backend Engineer' })], { trackStatus: 409 })
    window.location.hash = '#/'
    render(<App />)

    fireEvent.click(await screen.findByRole('button', { name: 'Track Java Backend Engineer at Acme' }))
    const listReads = () =>
      requests.filter((request) => request.method === 'GET' && request.url.endsWith('/api/inbox/postings?view=today'))
        .length
    const before = listReads()
    act(() => vi.advanceTimersByTime(TRACK_DELAY_MS))

    const notice = await screen.findByTestId('notice')
    expect(notice).toHaveClass('warn')
    expect(notice).toHaveTextContent('Could not mark “Java Backend Engineer” as applied: HTTP 409')
    // The list and the counts (which also read Today) are read again.
    await waitFor(() => expect(listReads()).toBeGreaterThanOrEqual(before + 2))
    expect(within(card('Java Backend Engineer')).getByRole('button', { name: /^Track/ })).toBeEnabled()
  })
})

describe('Posting detail actions', () => {
  function stubDetail(detail: ReturnType<typeof postingDetail>) {
    return stubBackend((_request, url) => {
      if (url.pathname === `/api/inbox/postings/${detail.posting.id}`) return json(detail)
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
      if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
      return undefined
    })
  }

  it('offers Open job, Track and Dismiss on a qualifying posting, with its score badge', async () => {
    const shown = posting({
      title: 'Detail Job',
      credits: [{ sourceName: 'himalayas', sourceUrl: 'https://himalayas.app/jobs/9', site: null }],
    })
    stubDetail(postingDetail({ posting: shown }))
    window.location.hash = `#/posting/${shown.id}`
    render(<App />)

    expect(await screen.findByRole('button', { name: 'Track Detail Job at Acme' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Dismiss Detail Job at Acme' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open job Detail Job at Acme' })).toHaveAttribute(
      'href',
      'https://himalayas.app/jobs/9',
    )
    expect(screen.getByTestId('score')).toHaveClass('band-strong')
    expect(screen.queryByRole('button', { name: 'Mark as applied' })).not.toBeInTheDocument()
  })

  it('offers no Track once the posting has an application', async () => {
    const shown = posting({ title: 'Detail Job' })
    stubDetail(
      postingDetail({
        posting: shown,
        application: { id: application('APPLIED').id, appliedAt: '2026-11-20', status: 'APPLIED', fromDraft: false },
      }),
    )
    window.location.hash = `#/posting/${shown.id}`
    render(<App />)

    await screen.findByTestId('applied')
    expect(screen.queryByRole('button', { name: /^Track/ })).not.toBeInTheDocument()
  })
})
