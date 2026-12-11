import { useEffect, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatIst } from './format'
import type { Counts } from './useCounts'

type Run = components['schemas']['RunHealthRun']

const RUN_LABELS: Record<Run['status'], string> = {
  SUCCESS: 'OK',
  PARTIAL: 'Partial',
  FAILED: 'Failed',
  RUNNING: 'Running…',
}

const RUN_CLASSES: Record<Run['status'], string> = {
  SUCCESS: 'up',
  PARTIAL: 'warn',
  FAILED: 'down',
  RUNNING: 'muted',
}

/** An item's value: loading, failed (shown as "—"), or loaded. */
type Loaded<T> = { kind: 'loading' } | { kind: 'failed' } | { kind: 'ready'; value: T }

/** The last full Run, or null before the first one. */
type LastRun = Run | null

/** How many of today's search links are opened, of how many. */
type Progress = { opened: number; total: number }

/** How often the strip re-reads run health while the last Run is executing, as the Run health panel does. */
const POLL_RUNNING_MS = 3000

/**
 * Reads one strip item on mount (Today remounts the strip on every visit); a failed or rejected request is `failed`,
 * never an error, and a failed re-read keeps the last value. With `pollWhile`, the item is also re-read whenever the
 * tab becomes visible, and every 3 s while `pollWhile` holds for its value. `load` and `pollWhile` must be stable
 * (module-level functions).
 */
function useLoaded<T>(load: () => Promise<T | undefined>, pollWhile?: (value: T) => boolean): Loaded<T> {
  const [state, setState] = useState<Loaded<T>>({ kind: 'loading' })
  const [reads, setReads] = useState(0)
  useEffect(() => {
    let cancelled = false
    load()
      .catch(() => undefined)
      .then((value) => {
        if (cancelled) return
        setState((current) =>
          value !== undefined
            ? { kind: 'ready', value }
            : current.kind === 'ready'
              ? current
              : { kind: 'failed' },
        )
      })
    return () => {
      cancelled = true
    }
  }, [load, reads])

  useEffect(() => {
    if (!pollWhile) return
    function onVisibilityChange() {
      if (document.visibilityState === 'visible') setReads((n) => n + 1)
    }
    document.addEventListener('visibilitychange', onVisibilityChange)
    return () => document.removeEventListener('visibilitychange', onVisibilityChange)
  }, [pollWhile])

  const polling = state.kind === 'ready' && pollWhile !== undefined && pollWhile(state.value)
  useEffect(() => {
    if (!polling) return
    const timer = window.setInterval(() => setReads((n) => n + 1), POLL_RUNNING_MS)
    return () => window.clearInterval(timer)
  }, [polling])
  return state
}

async function lastRun(): Promise<LastRun | undefined> {
  const result = await api.GET('/api/run-health')
  return result.data ? (result.data.lastRun ?? null) : undefined
}

function running(run: LastRun): boolean {
  return run?.status === 'RUNNING'
}

async function checklistProgress(): Promise<Progress | undefined> {
  const result = await api.GET('/api/sourcing/checklist/today')
  if (!result.data) return undefined
  const links = result.data.links
  return { opened: links.filter((link) => link.openedAt != null).length, total: links.length }
}

const DASH = '—'

/**
 * The top of Today (CAP-16): new jobs today and replies waiting (the sidebar's counts, passed in), the last Run's
 * status with its IST start, and today's search-link progress. Each item but New jobs links to its page; an item that
 * fails to load shows "—" and never hides the rest.
 */
export function SummaryStrip({ counts }: { counts: Counts }) {
  const run = useLoaded(lastRun, running)
  const progress = useLoaded(checklistProgress)

  return (
    <ul className="summary-strip" aria-label="Today at a glance">
      <li data-testid="strip-new">
        <span className="strip-label">New jobs</span>
        <span className="strip-value">{counts.today ?? DASH}</span>
      </li>
      <li data-testid="strip-replies">
        <a href="#/tracker?reply=1">
          <span className="strip-label">Replies waiting</span>
          <span className="strip-value">{counts.reply ?? DASH}</span>
        </a>
      </li>
      <li data-testid="strip-run">
        <a href="#/runs">
          <span className="strip-label">Last run</span>
          <span className="strip-value">
            {run.kind === 'ready' ? (
              run.value ? (
                <>
                  <span className={RUN_CLASSES[run.value.status]}>{RUN_LABELS[run.value.status]}</span>{' '}
                  <time className="strip-time muted" dateTime={run.value.startedAt}>
                    {formatIst(run.value.startedAt)}
                  </time>
                </>
              ) : (
                'No run yet'
              )
            ) : run.kind === 'loading' ? (
              '…'
            ) : (
              DASH
            )}
          </span>
        </a>
      </li>
      <li data-testid="strip-links">
        <a href="#/links">
          <span className="strip-label">Search links</span>
          <span className="strip-value">
            {progress.kind === 'ready'
              ? `${progress.value.opened} of ${progress.value.total} opened`
              : progress.kind === 'loading'
                ? '…'
                : DASH}
          </span>
        </a>
      </li>
    </ul>
  )
}
