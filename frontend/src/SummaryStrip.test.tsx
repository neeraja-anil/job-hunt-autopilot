import { render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SummaryStrip } from './SummaryStrip'
import { json, problem, stubBackend } from './test/fakeBackend'
import { checklist, run, runHealth } from './test/fixtures'
import type { Counts } from './useCounts'

type Answer = Response | 'network'

/** Run health and today's checklist answer as given; a `network` answer rejects, as with the backend down. */
function stubStrip(health: Answer, links: Answer) {
  return stubBackend((_request, url) => {
    const answer = url.pathname === '/api/run-health' ? health : url.pathname === '/api/sourcing/checklist/today' ? links : undefined
    if (answer === 'network') throw new TypeError('Failed to fetch')
    return answer
  })
}

function item(testId: string) {
  return screen.getByTestId(testId)
}

const COUNTS: Counts = { today: 12, week: 40, tracker: 5, reply: 2 }

afterEach(() => {
  vi.useRealTimers()
})

describe('SummaryStrip', () => {
  it('shows new jobs, replies, an OK last run with its IST start and checklist progress, each linking to its page', async () => {
    stubStrip(json(runHealth(run({ status: 'SUCCESS' }))), json(checklist([true, true, true, false, false])))
    render(<SummaryStrip counts={COUNTS} />)

    const strip = screen.getByRole('list', { name: 'Today at a glance' })
    expect(within(strip).getAllByRole('listitem')).toHaveLength(4)
    await waitFor(() => expect(item('strip-run')).toHaveTextContent('Last runOK'))
    expect(item('strip-run')).toHaveTextContent('4 Nov 2026, 5:30 am IST')
    expect(within(item('strip-run')).getByRole('link')).toHaveAttribute('href', '#/runs')
    await waitFor(() => expect(item('strip-links')).toHaveTextContent('Search links3 of 5 opened'))
    expect(within(item('strip-links')).getByRole('link')).toHaveAttribute('href', '#/links')
    expect(item('strip-new')).toHaveTextContent('New jobs12')
    expect(within(item('strip-new')).queryByRole('link')).toBeNull()
    expect(item('strip-replies')).toHaveTextContent('Replies waiting2')
    expect(within(item('strip-replies')).getByRole('link')).toHaveAttribute('href', '#/tracker?reply=1')
  })

  it.each([
    ['PARTIAL', 'Partial'],
    ['FAILED', 'Failed'],
    ['RUNNING', 'Running…'],
  ] as const)('names a %s last run %s', async (status, label) => {
    stubStrip(json(runHealth(run({ status, finishedAt: status === 'RUNNING' ? null : run().finishedAt }))), json(checklist([])))
    render(<SummaryStrip counts={COUNTS} />)

    await waitFor(() => expect(item('strip-run')).toHaveTextContent(`Last run${label}`))
    expect(item('strip-run')).toHaveTextContent('4 Nov 2026, 5:30 am IST')
    await waitFor(() => expect(item('strip-links')).toHaveTextContent('0 of 0 opened'))
  })

  it('re-reads run health every 3 s while the last Run is running, so Running… turns into OK', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let status: 'RUNNING' | 'SUCCESS' = 'RUNNING'
    stubBackend((_request, url) => {
      if (url.pathname === '/api/run-health') return json(runHealth(run({ status, finishedAt: null })))
      if (url.pathname === '/api/sourcing/checklist/today') return json(checklist([]))
      return undefined
    })
    render(<SummaryStrip counts={COUNTS} />)

    await waitFor(() => expect(item('strip-run')).toHaveTextContent('Last runRunning…'))
    status = 'SUCCESS'
    await vi.advanceTimersByTimeAsync(3000)
    await waitFor(() => expect(item('strip-run')).toHaveTextContent('Last runOK'))
  })

  it('says No run yet on a fresh install', async () => {
    stubStrip(json(runHealth(null)), json(checklist([false])))
    render(<SummaryStrip counts={{ today: 0, reply: 0 }} />)

    await waitFor(() => expect(item('strip-run')).toHaveTextContent('Last runNo run yet'))
    expect(item('strip-new')).toHaveTextContent('New jobs0')
    expect(item('strip-replies')).toHaveTextContent('Replies waiting0')
  })

  it('shows — for an item that fails, and the rest as usual', async () => {
    stubStrip(json(runHealth(run({ status: 'SUCCESS' }))), problem(500))
    render(<SummaryStrip counts={{ today: 3, reply: undefined }} />)

    await waitFor(() => expect(item('strip-links')).toHaveTextContent('Search links—'))
    await waitFor(() => expect(item('strip-run')).toHaveTextContent('Last runOK'))
    expect(item('strip-new')).toHaveTextContent('New jobs3')
    expect(item('strip-replies')).toHaveTextContent('Replies waiting—')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('shows — for run health when the network is down', async () => {
    stubStrip('network', json(checklist([true])))
    render(<SummaryStrip counts={COUNTS} />)

    await waitFor(() => expect(item('strip-run')).toHaveTextContent('Last run—'))
    await waitFor(() => expect(item('strip-links')).toHaveTextContent('1 of 1 opened'))
  })
})
