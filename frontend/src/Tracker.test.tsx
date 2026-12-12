import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import App from './App'
import { json, stubBackend } from './test/fakeBackend'
import { application } from './test/fixtures'

/**
 * The shell's count reads, and the tracker answering a fixed list (Got reply: only Replied ones). Returns the tracker
 * queries made, as `URLSearchParams` strings.
 */
function stubTracker() {
  const queries: string[] = []
  const applications = [
    application('APPLIED', { title: 'Java Developer', company: 'Acme' }),
    application('REPLIED', { title: 'Platform Engineer', company: 'Globex' }),
  ]
  stubBackend((_request, url) => {
    if (url.pathname === '/api/tracking/applications') {
      queries.push(url.searchParams.toString())
      const replied = url.searchParams.get('reply') === 'true'
      return json({
        applications: replied ? applications.filter((a) => a.status === 'REPLIED') : applications,
        companies: ['Acme', 'Globex'],
      })
    }
    if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
    return undefined
  })
  return queries
}

function filters() {
  return screen.getByRole('search')
}

function chip(name: string) {
  return within(within(filters()).getByRole('group', { name: 'Status' })).getByRole('button', { name })
}

function more() {
  return within(filters()).getByText(/^More filters/).closest('details') as HTMLDetailsElement
}

function summary() {
  return more().querySelector('summary')
}

describe('Tracker filters', () => {
  it('shows search and status chips, with the other filters folded and closed', async () => {
    stubTracker()
    window.location.hash = '#/tracker'
    render(<App />)

    expect(await screen.findByRole('list', { name: 'Applications' })).toBeInTheDocument()
    expect(within(filters()).getByRole('searchbox', { name: 'Search' })).toBeInTheDocument()
    const chips = within(within(filters()).getByRole('group', { name: 'Status' })).getAllByRole('button')
    expect(chips.map((button) => button.textContent)).toEqual([
      'All',
      'Applied',
      'Referral requested',
      'Referred',
      'Replied',
      'Interviewing',
      'Offer',
      'Rejected',
      'Withdrawn',
      'No response',
    ])
    expect(chips[0]).toHaveAttribute('aria-pressed', 'true')
    for (const button of chips.slice(1)) expect(button).toHaveAttribute('aria-pressed', 'false')
    expect(more()).not.toHaveAttribute('open')
    expect(summary()).toHaveTextContent(/^More filters$/)
    expect(within(more()).getByRole('combobox', { name: 'Company' })).toBeInTheDocument()
    expect(within(more()).getByRole('combobox', { name: 'Work mode' })).toBeInTheDocument()
    expect(within(more()).getByRole('combobox', { name: 'Referral state' })).toBeInTheDocument()
    expect(within(more()).getByRole('checkbox', { name: 'Has contact email' })).toBeInTheDocument()
    expect(within(more()).getByRole('checkbox', { name: 'Got reply' })).toBeInTheDocument()
    expect(within(filters()).queryByRole('button', { name: 'Clear filters' })).toBeNull()
  })

  it('counts the folded filters set, filters as before, and stays open while they change', async () => {
    const queries = stubTracker()
    window.location.hash = '#/tracker'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('list', { name: 'Applications' })
    await user.click(summary() as HTMLElement)
    expect(more()).toHaveAttribute('open')

    await user.selectOptions(within(more()).getByRole('combobox', { name: 'Company' }), 'Acme')
    await waitFor(() => expect(summary()).toHaveTextContent(/^More filters \(1\)$/))
    await user.selectOptions(within(more()).getByRole('combobox', { name: 'Work mode' }), 'REMOTE')
    await waitFor(() => expect(summary()).toHaveTextContent(/^More filters \(2\)$/))
    await waitFor(() => expect(queries).toContain('company=Acme&workMode=REMOTE'))
    expect(more()).toHaveAttribute('open')

    await user.type(within(filters()).getByRole('searchbox', { name: 'Search' }), 'java')
    await waitFor(() => expect(queries).toContain('q=java&company=Acme&workMode=REMOTE'))
    expect(more()).toHaveAttribute('open')
    expect(within(filters()).getByRole('button', { name: 'Clear filters' })).toBeInTheDocument()
  })

  it('counts Got reply as one folded filter on the Got reply page', async () => {
    const queries = stubTracker()
    window.location.hash = '#/tracker?reply=1'
    render(<App />)

    expect(await screen.findByRole('heading', { name: 'Got reply' })).toBeInTheDocument()
    await waitFor(() => expect(queries).toContain('reply=true'))
    expect(summary()).toHaveTextContent(/^More filters \(1\)$/)
    expect(more()).not.toHaveAttribute('open')
    expect(within(more()).getByRole('checkbox', { name: 'Got reply' })).toBeChecked()
  })

  it('keeps More filters open when Got reply is switched through the hash', async () => {
    stubTracker()
    window.location.hash = '#/tracker'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('list', { name: 'Applications' })
    await user.click(summary() as HTMLElement)
    await user.click(within(more()).getByRole('checkbox', { name: 'Got reply' }))
    await screen.findByRole('heading', { name: 'Got reply' })
    expect(window.location.hash).toBe('#/tracker?reply=1')
    expect(more()).toHaveAttribute('open')
    expect(summary()).toHaveTextContent(/^More filters \(1\)$/)
  })

  it('filters by several status chips at once', async () => {
    const queries = stubTracker()
    window.location.hash = '#/tracker'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('list', { name: 'Applications' })
    await user.click(chip('Applied'))
    await user.click(chip('Interviewing'))
    expect(chip('Applied')).toHaveAttribute('aria-pressed', 'true')
    expect(chip('Interviewing')).toHaveAttribute('aria-pressed', 'true')
    expect(chip('Replied')).toHaveAttribute('aria-pressed', 'false')
    expect(chip('All')).toHaveAttribute('aria-pressed', 'false')
    await waitFor(() => expect(queries).toContain('status=APPLIED&status=INTERVIEWING'))
    // Chips are not folded filters.
    expect(summary()).toHaveTextContent(/^More filters$/)

    await user.click(chip('Applied'))
    expect(chip('Applied')).toHaveAttribute('aria-pressed', 'false')
    await waitFor(() => expect(queries[queries.length - 1]).toBe('status=INTERVIEWING'))

    await user.click(chip('All'))
    expect(chip('All')).toHaveAttribute('aria-pressed', 'true')
    expect(chip('Interviewing')).toHaveAttribute('aria-pressed', 'false')
    await waitFor(() => expect(queries[queries.length - 1]).toBe(''))
  })

  it('clears the chips and the folded filters together', async () => {
    const queries = stubTracker()
    window.location.hash = '#/tracker'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('list', { name: 'Applications' })
    const search = within(filters()).getByRole('searchbox', { name: 'Search' })
    await user.type(search, 'java')
    await waitFor(() => expect(queries).toContain('q=java'))
    await user.click(chip('Offer'))
    await user.click(summary() as HTMLElement)
    await user.selectOptions(within(more()).getByRole('combobox', { name: 'Referral state' }), 'referred')
    await user.click(within(more()).getByRole('checkbox', { name: 'Has contact email' }))
    await waitFor(() => expect(summary()).toHaveTextContent(/^More filters \(2\)$/))

    await user.click(within(filters()).getByRole('button', { name: 'Clear filters' }))
    expect(summary()).toHaveTextContent(/^More filters$/)
    expect(more()).toHaveAttribute('open')
    expect(search).toHaveValue('')
    expect(chip('All')).toHaveAttribute('aria-pressed', 'true')
    expect(chip('Offer')).toHaveAttribute('aria-pressed', 'false')
    expect(within(more()).getByRole('combobox', { name: 'Referral state' })).toHaveValue('')
    expect(within(more()).getByRole('checkbox', { name: 'Has contact email' })).not.toBeChecked()
    expect(within(filters()).queryByRole('button', { name: 'Clear filters' })).toBeNull()
    await waitFor(() => expect(queries[queries.length - 1]).toBe(''))
  })

  it('shows Clear filters with only Got reply on, and Clear returns to the Tracker with the count gone', async () => {
    const queries = stubTracker()
    window.location.hash = '#/tracker?reply=1'
    const user = userEvent.setup()
    render(<App />)

    await screen.findByRole('heading', { name: 'Got reply' })
    await user.click(summary() as HTMLElement)
    expect(summary()).toHaveTextContent(/^More filters \(1\)$/)

    await user.click(within(filters()).getByRole('button', { name: 'Clear filters' }))
    expect(await screen.findByRole('heading', { name: 'Tracker' })).toBeInTheDocument()
    expect(window.location.hash).toBe('#/tracker')
    expect(summary()).toHaveTextContent(/^More filters$/)
    expect(more()).toHaveAttribute('open')
    expect(within(more()).getByRole('checkbox', { name: 'Got reply' })).not.toBeChecked()
    expect(within(filters()).queryByRole('button', { name: 'Clear filters' })).toBeNull()
    await waitFor(() => expect(queries[queries.length - 1]).toBe(''))
  })
})

describe('Tracker rows', () => {
  it('names the place once when the location only repeats the work mode', async () => {
    stubBackend((_request, url) => {
      if (url.pathname === '/api/tracking/applications') {
        return json({
          applications: [
            application('APPLIED', { title: 'Remote Role', workMode: 'REMOTE', location: ' remote ' }),
            application('APPLIED', { title: 'Hybrid Role', workMode: 'HYBRID', location: 'Kochi' }),
          ],
          companies: ['Acme'],
        })
      }
      if (url.pathname === '/api/inbox/postings') return json({ lastRunStartedAt: null, postings: [] })
      return undefined
    })
    window.location.hash = '#/tracker'
    render(<App />)

    const rows = await screen.findAllByTestId('application')
    expect(rows[0].querySelector('.posting-facts')).toHaveTextContent(/^Remote · Applied /)
    expect(rows[1].querySelector('.posting-facts')).toHaveTextContent(/^Hybrid · Kochi · Applied /)
  })
})
