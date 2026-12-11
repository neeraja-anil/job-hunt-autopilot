import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import App from './App'
import { json, stubBackend } from './test/fakeBackend'
import { application, applicationDetail, checklist, posting, run, runHealth } from './test/fixtures'

/** A sidebar link by its label, whatever count it shows. */
function navLink(label: string) {
  return within(screen.getByRole('navigation', { name: 'Views' })).getByRole('link', {
    name: new RegExp(`^${label}( \\d+)?$`),
  })
}

/** The inbox and tracker reads the shell's counts make, over a fixed list; everything else is a 404. */
function stubLists(postings = [posting()], applications = [application('APPLIED')]) {
  return stubBackend((_request, url) => {
    if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings })
    if (url.pathname === '/api/tracking/applications') {
      const replied = url.searchParams.get('reply') === 'true'
      return json({
        applications: replied ? applications.filter((a) => a.status === 'REPLIED') : applications,
        companies: [],
      })
    }
    return undefined
  })
}

describe('App shell', () => {
  it('opens a Got reply application from a deep link with Got reply active', async () => {
    const detail = applicationDetail({ title: 'Platform Engineer', company: 'Globex' })
    stubBackend((_request, url) => {
      if (url.pathname === `/api/tracking/applications/${detail.id}`) return json(detail)
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
      if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
      return undefined
    })
    window.location.hash = `#/tracker/${detail.id}?reply=1`
    render(<App />)

    expect(await screen.findByRole('heading', { name: /Platform Engineer/ })).toBeInTheDocument()
    expect(navLink('Got reply')).toHaveAttribute('aria-current', 'page')
    expect(navLink('Tracker')).not.toHaveAttribute('aria-current')
  })

  it('reopens the Tracker with its filters reset when Tracker is clicked again', async () => {
    stubLists()
    window.location.hash = '#/tracker'
    const user = userEvent.setup()
    render(<App />)

    const search = await screen.findByRole('searchbox', { name: 'Search' })
    await user.type(search, 'globex')
    expect(search).toHaveValue('globex')

    await user.click(navLink('Tracker'))
    await waitFor(() => expect(screen.getByRole('searchbox', { name: 'Search' })).toHaveValue(''))
    expect(navLink('Tracker')).toHaveAttribute('aria-current', 'page')
  })

  it('keeps the sidebar on an unknown route and says the page was not found', async () => {
    stubLists()
    window.location.hash = '#/nope'
    render(<App />)

    expect(screen.getByRole('navigation', { name: 'Views' })).toBeInTheDocument()
    expect(screen.getByText(/Page not found/)).toBeInTheDocument()
    for (const label of ['Today', 'Last 7 days', 'Tracker', 'Got reply']) {
      expect(navLink(label)).not.toHaveAttribute('aria-current')
    }
    await waitFor(() => expect(screen.getByTestId('count-today')).toHaveTextContent('1'))
  })

  it('highlights nothing on a posting page', async () => {
    const shown = posting()
    stubBackend((_request, url) => {
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
      if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
      return undefined
    })
    window.location.hash = `#/posting/${shown.id}`
    render(<App />)

    expect(screen.getByRole('navigation', { name: 'Views' }).querySelector('[aria-current]')).toBeNull()
    await waitFor(() => expect(screen.getByTestId('count-today')).toHaveTextContent('0'))
  })

  it('reloads the counts on a route change, so a dismissal shows', async () => {
    let live = [posting({ title: 'Java Backend Engineer', company: 'Acme' }), posting({ title: 'Spring Developer' })]
    stubBackend(async (request, url) => {
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: live })
      const dismiss = /^\/api\/postings\/([^/]+)\/dismiss$/.exec(url.pathname)
      if (dismiss && request.method === 'POST') {
        live = live.filter((p) => p.id !== dismiss[1])
        return new Response(null, { status: 204 })
      }
      if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
      return undefined
    })
    window.location.hash = '#/'
    const user = userEvent.setup()
    render(<App />)

    await waitFor(() => expect(screen.getByTestId('count-today')).toHaveTextContent('2'))
    expect(screen.getByTestId('count-week')).toHaveTextContent('2')

    await user.click(await screen.findByRole('button', { name: 'Dismiss Java Backend Engineer at Acme' }))
    await screen.findByText('Dismissed “Java Backend Engineer”.')

    await user.click(navLink('Last 7 days'))
    await waitFor(() => expect(screen.getByTestId('count-today')).toHaveTextContent('1'))
    expect(screen.getByTestId('count-week')).toHaveTextContent('1')
    expect(navLink('Last 7 days')).toHaveAttribute('aria-current', 'page')
  })

  it('reloads the counts on a route change made without a sidebar click, once per change', async () => {
    let live = [posting({ title: 'Java Backend Engineer', company: 'Acme' }), posting({ title: 'Spring Developer' })]
    const countRequests: string[] = []
    stubBackend((request, url) => {
      if (url.pathname === '/api/inbox/postings') {
        countRequests.push(url.pathname + url.search)
        return json({ lastRunStartedAt: null, postings: live })
      }
      const dismiss = /^\/api\/postings\/([^/]+)\/dismiss$/.exec(url.pathname)
      if (dismiss && request.method === 'POST') {
        live = live.filter((p) => p.id !== dismiss[1])
        return new Response(null, { status: 204 })
      }
      if (url.pathname === '/api/tracking/applications') {
        countRequests.push(url.pathname + url.search)
        return json({ applications: [], companies: [] })
      }
      return undefined
    })
    window.location.hash = '#/'
    const user = userEvent.setup()
    render(<App />)

    await waitFor(() => expect(screen.getByTestId('count-today')).toHaveTextContent('2'))
    await user.click(await screen.findByRole('button', { name: 'Dismiss Java Backend Engineer at Acme' }))
    await screen.findByText('Dismissed “Java Backend Engineer”.')

    window.location.hash = '#/week'
    await waitFor(() => expect(screen.getByTestId('count-today')).toHaveTextContent('1'))
    expect(navLink('Last 7 days')).toHaveAttribute('aria-current', 'page')

    // A sidebar click to a page that reads neither list: the counts' four calls, made once.
    countRequests.length = 0
    await user.click(navLink('Resumes'))
    await waitFor(() => expect(navLink('Resumes')).toHaveAttribute('aria-current', 'page'))
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(countRequests.sort()).toEqual([
      '/api/inbox/postings?view=today',
      '/api/inbox/postings?view=week',
      '/api/tracking/applications',
      '/api/tracking/applications?reply=true',
    ])
  })

  it('marks Add job as the current page on #/add', () => {
    stubLists()
    window.location.hash = '#/add'
    render(<App />)

    expect(navLink('Add job')).toHaveAttribute('aria-current', 'page')
    expect(navLink('Today')).not.toHaveAttribute('aria-current')
  })

  it('opens the ATS scanner on #/ats with ATS scanner current', async () => {
    stubLists()
    window.location.hash = '#/ats'
    render(<App />)

    expect(await screen.findByRole('heading', { level: 2, name: 'ATS scanner' })).toBeInTheDocument()
    expect(navLink('ATS scanner')).toHaveAttribute('aria-current', 'page')
    expect(navLink('ATS scanner')).toHaveAttribute('href', '#/ats')
    expect(navLink('Resumes')).not.toHaveAttribute('aria-current')
  })

  it('opens Today with the summary strip above the list, and no run panel, checklist or platform status', async () => {
    stubBackend((_request, url) => {
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [posting()] })
      if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
      if (url.pathname === '/api/run-health') return json(runHealth(run()))
      if (url.pathname === '/api/sourcing/checklist/today') return json(checklist([true, false]))
      if (url.pathname === '/api/platform/status') return json({ database: 'UP', profile: 'loaded' })
      return undefined
    })
    window.location.hash = '#/'
    render(<App />)

    const strip = screen.getByRole('list', { name: 'Today at a glance' })
    const list = await screen.findByRole('heading', { level: 2, name: 'Today' })
    expect(strip.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    await waitFor(() => expect(screen.getByTestId('strip-new')).toHaveTextContent('New jobs1'))
    await waitFor(() => expect(screen.getByTestId('strip-links')).toHaveTextContent('1 of 2 opened'))
    await waitFor(() => expect(screen.getByTestId('strip-run')).toHaveTextContent('Last runOK'))
    expect(screen.queryByRole('heading', { name: 'Last run' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Today’s searches' })).not.toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Platform status' })).not.toBeInTheDocument()
    expect(screen.queryByTestId('database-status')).not.toBeInTheDocument()
  })

  it('opens the search checklist on #/links with Search links current', async () => {
    stubBackend((_request, url) => {
      if (url.pathname === '/api/sourcing/checklist/today') return json(checklist([true, false]))
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
      if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
      return undefined
    })
    window.location.hash = '#/links'
    render(<App />)

    expect(await screen.findByRole('heading', { name: 'Today’s searches' })).toBeInTheDocument()
    expect(navLink('Search links')).toHaveAttribute('aria-current', 'page')
    expect(screen.queryByRole('list', { name: 'Today at a glance' })).not.toBeInTheDocument()
  })

  it('opens run health and platform status on #/runs, each source linking to its All jobs', async () => {
    const last = run({
      sources: [
        { source: 'alerts', fetched: 20, newPostings: 15, eligible: 0, error: null },
        { source: 'himalayas', fetched: 50, newPostings: 3, eligible: 2, error: null },
      ],
    })
    stubBackend((_request, url) => {
      if (url.pathname === '/api/run-health') return json(runHealth(last))
      if (url.pathname === '/api/platform/status') return json({ database: 'UP', profile: 'loaded' })
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
      if (url.pathname === '/api/tracking/applications') return json({ applications: [], companies: [] })
      return undefined
    })
    window.location.hash = '#/runs'
    render(<App />)

    expect(await screen.findByRole('heading', { name: 'Last run' })).toBeInTheDocument()
    expect(navLink('Run health')).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('link', { name: 'Job-alert emails' })).toHaveAttribute(
      'href',
      `#/all?source=alerts&run=${last.id}`,
    )
    expect(screen.getByRole('link', { name: 'Himalayas' })).toHaveAttribute(
      'href',
      `#/all?source=himalayas&run=${last.id}`,
    )
    expect(await screen.findByTestId('database-status')).toHaveTextContent('UP')
    expect(screen.getByTestId('profile')).toHaveTextContent('loaded')
  })

  it('says No run yet on #/runs before the first Run', async () => {
    stubBackend((_request, url) => {
      if (url.pathname === '/api/run-health') return json(runHealth(null))
      return undefined
    })
    window.location.hash = '#/runs'
    render(<App />)

    expect(await screen.findByText(/^No run yet\./)).toBeInTheDocument()
  })
})
