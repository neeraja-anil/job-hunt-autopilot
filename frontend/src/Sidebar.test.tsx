import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { Sidebar } from './Sidebar'
import { json, problem, stubBackend } from './test/fakeBackend'
import { application, posting } from './test/fixtures'
import { useCounts } from './useCounts'

/** The sidebar as App wires it: counts from `useCounts`, Today active. */
function Shell({ onNavigate = () => {} }: { onNavigate?: () => void }) {
  const counts = useCounts(0)
  return <Sidebar current="today" counts={counts} onNavigate={onNavigate} />
}

/** A sidebar link by its label, whatever count it shows. */
function navLink(label: string) {
  return within(screen.getByRole('navigation', { name: 'Views' })).getByRole('link', {
    name: new RegExp(`^${label}( \\d+)?$`),
  })
}

type Backend = { today: number; week: number; applications: ReturnType<typeof application>[]; replied: number }

/** How the inbox calls fail, if they do: an error status, or a rejected fetch (network down). */
type InboxFailure = 'none' | 'status' | 'network'

function stubCounts({ today, week, applications, replied }: Backend, inbox: InboxFailure = 'none') {
  return stubBackend((_request, url) => {
    if (url.pathname === '/api/inbox/postings') {
      if (inbox === 'status') return problem(500)
      if (inbox === 'network') throw new TypeError('Failed to fetch')
      const view = url.searchParams.get('view')
      const count = view === 'today' ? today : view === 'week' ? week : undefined
      if (count === undefined) return problem(400)
      return json({ lastRunStartedAt: null, postings: Array.from({ length: count }, () => posting()) })
    }
    if (url.pathname === '/api/tracking/applications') {
      const list =
        url.searchParams.get('reply') === 'true'
          ? Array.from({ length: replied }, () => application('REPLIED'))
          : applications
      return json({ applications: list, companies: [] })
    }
    return undefined
  })
}

describe('Sidebar', () => {
  it('shows the three groups in order with counts beside Today, Last 7 days, Tracker and Got reply only', async () => {
    stubCounts({
      today: 12,
      week: 48,
      applications: [application('APPLIED'), application('INTERVIEWING'), application('REJECTED')],
      replied: 1,
    })
    render(<Shell />)

    const nav = screen.getByRole('navigation', { name: 'Views' })
    expect(within(nav).getAllByRole('heading').map((heading) => heading.textContent)).toEqual([
      'Jobs',
      'Applications',
      'Tools',
    ])
    expect(within(screen.getByRole('list', { name: 'Jobs' })).getAllByRole('link').map((a) => a.getAttribute('href')))
      .toEqual(['#/', '#/week', '#/below', '#/dismissed', '#/all', '#/links'])
    expect(
      within(screen.getByRole('list', { name: 'Applications' }))
        .getAllByRole('link')
        .map((a) => a.getAttribute('href')),
    ).toEqual(['#/tracker', '#/tracker?reply=1'])
    expect(within(screen.getByRole('list', { name: 'Tools' })).getAllByRole('link').map((a) => a.getAttribute('href')))
      .toEqual(['#/resumes', '#/ats', '#/watchlist', '#/runs'])
    expect(within(nav).getByRole('link', { name: 'Add job' })).toHaveAttribute('href', '#/add')

    await waitFor(() => expect(screen.getByTestId('count-reply')).toHaveTextContent('1'))
    expect(screen.getByTestId('count-today')).toHaveTextContent('12')
    expect(screen.getByTestId('count-week')).toHaveTextContent('48')
    expect(screen.getByTestId('count-tracker')).toHaveTextContent('2')
    expect(within(screen.getByRole('list', { name: 'Tools' })).getAllByRole('link').map((a) => a.textContent))
      .toEqual(['Resumes', 'ATS scanner', 'Watch list', 'Run health'])
    expect(within(screen.getByRole('list', { name: 'Jobs' })).getAllByRole('link').map((a) => a.textContent))
      .toEqual(['Today 12', 'Last 7 days 48', 'Below threshold', 'Dismissed', 'All jobs', 'Search links'])
    for (const label of [
      'Below threshold',
      'Dismissed',
      'All jobs',
      'Search links',
      'Resumes',
      'ATS scanner',
      'Watch list',
      'Run health',
    ]) {
      expect(navLink(label)).toHaveTextContent(new RegExp(`^${label}$`))
    }
    expect(navLink('Today')).toHaveAttribute('aria-current', 'page')
    expect(navLink('Tracker')).not.toHaveAttribute('aria-current')
  })

  it('shows zero counts rather than hiding them', async () => {
    stubCounts({ today: 0, week: 0, applications: [], replied: 0 })
    render(<Shell />)

    await waitFor(() => expect(screen.getByTestId('count-reply')).toHaveTextContent('0'))
    expect(screen.getByTestId('count-today')).toHaveTextContent('0')
    expect(screen.getByTestId('count-week')).toHaveTextContent('0')
    expect(screen.getByTestId('count-tracker')).toHaveTextContent('0')
  })

  it('omits only the counts whose call fails', async () => {
    stubCounts({ today: 3, week: 5, applications: [application('APPLIED')], replied: 2 }, 'status')
    render(<Shell />)

    await waitFor(() => expect(screen.getByTestId('count-reply')).toHaveTextContent('2'))
    expect(screen.getByTestId('count-tracker')).toHaveTextContent('1')
    expect(screen.queryByTestId('count-today')).not.toBeInTheDocument()
    expect(screen.queryByTestId('count-week')).not.toBeInTheDocument()
    expect(navLink('Today')).toHaveTextContent(/^Today$/)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('omits only the counts whose call rejects when the network is down', async () => {
    stubCounts({ today: 3, week: 5, applications: [application('APPLIED')], replied: 2 }, 'network')
    render(<Shell />)

    await waitFor(() => expect(screen.getByTestId('count-reply')).toHaveTextContent('2'))
    expect(screen.getByTestId('count-tracker')).toHaveTextContent('1')
    expect(screen.queryByTestId('count-today')).not.toBeInTheDocument()
    expect(screen.queryByTestId('count-week')).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('opens the grouped list from the Menu button and closes it when an item is chosen', async () => {
    stubCounts({ today: 0, week: 0, applications: [], replied: 0 })
    const onNavigate = vi.fn()
    const user = userEvent.setup()
    render(<Shell onNavigate={onNavigate} />)

    const menu = screen.getByRole('button', { name: 'Menu' })
    expect(menu).toHaveAttribute('aria-expanded', 'false')
    expect(menu).toHaveAttribute('aria-controls', 'sidebar-nav')
    expect(screen.getByRole('navigation', { name: 'Views' })).toHaveAttribute('id', 'sidebar-nav')

    await user.click(menu)
    expect(menu).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('banner')).toHaveClass('open')

    await user.click(navLink('Below threshold'))
    expect(menu).toHaveAttribute('aria-expanded', 'false')
    expect(screen.getByRole('banner')).not.toHaveClass('open')
    expect(onNavigate).toHaveBeenCalledOnce()

    await user.click(menu)
    await user.tab()
    expect(navLink('Today')).toHaveFocus()
    await user.keyboard('{Escape}')
    expect(menu).toHaveAttribute('aria-expanded', 'false')
    expect(menu).toHaveFocus()
  })

  it('closes the menu when the active item changes without a click', async () => {
    const user = userEvent.setup()
    const { rerender } = render(<Sidebar current="today" counts={{}} onNavigate={() => {}} />)

    const menu = screen.getByRole('button', { name: 'Menu' })
    await user.click(menu)
    expect(menu).toHaveAttribute('aria-expanded', 'true')

    rerender(<Sidebar current="week" counts={{}} onNavigate={() => {}} />)
    expect(menu).toHaveAttribute('aria-expanded', 'false')
  })
})
