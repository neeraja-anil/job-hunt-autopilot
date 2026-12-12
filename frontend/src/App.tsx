import { useCallback, useEffect, useState } from 'react'
import { AddPosting } from './AddPosting'
import { AllJobs } from './AllJobs'
import { type AllJobsFilters, parseJobFilters } from './allJobsFilters'
import { api } from './api/client'
import { ApplicationDetail } from './ApplicationDetail'
import { AtsScanner } from './AtsScanner'
import { PostingDetail } from './PostingDetail'
import { PostingList, type View } from './PostingList'
import { Resumes } from './Resumes'
import { RunHealth } from './RunHealth'
import { SearchChecklist } from './SearchChecklist'
import { type NavItem, Sidebar } from './Sidebar'
import { SummaryStrip } from './SummaryStrip'
import { Tracker } from './Tracker'
import { RefreshCountsContext, useCounts } from './useCounts'
import { WatchList } from './WatchList'
import type { components } from './api/schema'

type PlatformStatus = components['schemas']['PlatformStatus']

type State =
  | { kind: 'loading' }
  | { kind: 'ready'; status: PlatformStatus }
  | { kind: 'error'; message: string }

/**
 * Hash routes, so Spring's static serving needs no fallback for deep links: `#/` Today (with the summary strip),
 * `#/week`, `#/below`, `#/dismissed`, `#/all` (All jobs, filtered by `q`, `source`, `status` and `run`), `#/links`
 * (the search checklist), `#/posting/<id>`, `#/add` (paste a posting), `#/tracker`, `#/tracker?reply=1` (Got reply),
 * `#/tracker/<id>` (`?reply=1` when opened from Got reply), `#/resumes`, `#/ats` (the ATS scanner), `#/watchlist` and
 * `#/runs` (run health and platform status).
 */
type Route =
  | { page: 'list'; view: View }
  | { page: 'all'; filters: AllJobsFilters }
  | { page: 'links' }
  | { page: 'runs' }
  | { page: 'posting'; id: string }
  | { page: 'add' }
  | { page: 'tracker'; reply: boolean }
  | { page: 'application'; id: string; reply: boolean }
  | { page: 'resumes' }
  | { page: 'ats' }
  | { page: 'watchlist' }
  | { page: 'unknown' }

const LIST_ROUTES: Record<string, View> = { '': 'today', '/': 'today', '/week': 'week', '/below': 'below', '/dismissed': 'dismissed' }

/** Whether a hash's query asks for the Got reply view (`reply=1`). */
function replyParam(query: string | undefined): boolean {
  const reply = new URLSearchParams(query ?? '').get('reply')
  return reply === '1' || reply === 'true'
}

function parseHash(hash: string): Route {
  const path = hash.replace(/^#/, '')
  const view = LIST_ROUTES[path]
  if (view) return { page: 'list', view }
  const posting = /^\/posting\/([0-9a-fA-F-]{36})$/.exec(path)
  if (posting) return { page: 'posting', id: posting[1] }
  const all = /^\/all(?:\?(.*))?$/.exec(path)
  if (all) return { page: 'all', filters: parseJobFilters(all[1]) }
  if (path === '/links') return { page: 'links' }
  if (path === '/runs') return { page: 'runs' }
  if (path === '/add') return { page: 'add' }
  const tracker = /^\/tracker(?:\?(.*))?$/.exec(path)
  if (tracker) return { page: 'tracker', reply: replyParam(tracker[1]) }
  const application = /^\/tracker\/([0-9a-fA-F-]{36})(?:\?(.*))?$/.exec(path)
  if (application) return { page: 'application', id: application[1], reply: replyParam(application[2]) }
  if (path === '/resumes') return { page: 'resumes' }
  if (path === '/ats') return { page: 'ats' }
  if (path === '/watchlist') return { page: 'watchlist' }
  return { page: 'unknown' }
}

function useHashRoute(): Route {
  const [route, setRoute] = useState<Route>(() => parseHash(window.location.hash))
  useEffect(() => {
    function onHashChange() {
      setRoute(parseHash(window.location.hash))
      window.scrollTo(0, 0)
    }
    window.addEventListener('hashchange', onHashChange)
    return () => window.removeEventListener('hashchange', onHashChange)
  }, [])
  return route
}

function App() {
  const [state, setState] = useState<State>({ kind: 'loading' })
  const route = useHashRoute()
  // Bumped by every nav click, so a nav link always opens its view afresh (the Tracker's filters reset), even when
  // it is the view already shown.
  const [navSeq, setNavSeq] = useState(0)
  // Bumped by a saved posting action (Track, Dismiss, Restore), which changes the counts without a route change.
  const [countsSeq, setCountsSeq] = useState(0)
  const refreshCounts = useCallback(() => setCountsSeq((seq) => seq + 1), [])
  // The sidebar counts reload on every route change and after every saved posting action.
  const counts = useCounts(JSON.stringify([route, countsSeq]))

  useEffect(() => {
    let cancelled = false
    api
      .GET('/api/platform/status')
      .then((result) => {
        if (cancelled) return
        const httpStatus = result.response.status
        if (result.data) setState({ kind: 'ready', status: result.data })
        else setState({ kind: 'error', message: `HTTP ${httpStatus}` })
      })
      .catch((err: unknown) => {
        if (!cancelled) setState({ kind: 'error', message: String(err) })
      })
    return () => {
      cancelled = true
    }
  }, [])

  const current: NavItem | null =
    route.page === 'list'
      ? route.view
      : route.page === 'tracker' || route.page === 'application'
        ? route.reply
          ? 'reply'
          : 'tracker'
        : route.page === 'resumes' ||
            route.page === 'ats' ||
            route.page === 'add' ||
            route.page === 'watchlist' ||
            route.page === 'all' ||
            route.page === 'links' ||
            route.page === 'runs'
          ? route.page
          : null
  return (
    <RefreshCountsContext value={refreshCounts}>
      <div className="shell">
        <Sidebar current={current} counts={counts} onNavigate={() => setNavSeq((seq) => seq + 1)} />
        <main>
          {state.kind === 'error' && (
            <p role="alert" className="down">
              Backend unreachable: {state.message}
            </p>
          )}
          {route.page === 'list' && route.view === 'today' && <SummaryStrip key={navSeq} counts={counts} />}
          {route.page === 'list' && <PostingList key={route.view} view={route.view} />}
          {route.page === 'all' && <AllJobs key={navSeq} filters={route.filters} />}
          {route.page === 'links' && <SearchChecklist />}
          {route.page === 'posting' && <PostingDetail key={route.id} id={route.id} />}
          {route.page === 'add' && <AddPosting />}
          {route.page === 'tracker' && <Tracker key={navSeq} reply={route.reply} />}
          {route.page === 'application' && <ApplicationDetail key={route.id} id={route.id} fromReply={route.reply} />}
          {route.page === 'resumes' && <Resumes />}
          {route.page === 'ats' && <AtsScanner />}
          {route.page === 'watchlist' && <WatchList />}
          {route.page === 'unknown' && (
            <p role="alert" className="down">
              Page not found. <a href="#/">Back to Today</a>
            </p>
          )}
          {route.page === 'runs' && (
            <>
              <RunHealth />
              {state.kind === 'loading' && <p>Checking status…</p>}
              {state.kind === 'ready' && (
                <dl aria-label="Platform status" className="platform-status">
                  <dt>Database</dt>
                  <dd className={state.status.database === 'UP' ? 'up' : 'down'} data-testid="database-status">
                    {state.status.database}
                  </dd>
                  <dt>Profile</dt>
                  <dd data-testid="profile">{state.status.profile}</dd>
                </dl>
              )}
            </>
          )}
        </main>
      </div>
    </RefreshCountsContext>
  )
}

export default App
