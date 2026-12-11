import { useCallback, useEffect, useRef, useState } from 'react'
import { allJobsHash } from './allJobsFilters'
import { api } from './api/client'
import type { components } from './api/schema'
import { formatCount, formatIst, sourceName } from './format'

type Health = components['schemas']['RunHealth']
type Run = components['schemas']['RunHealthRun']
type Scoring = components['schemas']['RunHealthScoring']
type Status = Run['status']

/** How often the panel re-reads run health while a Run is executing, and while idle (to notice scheduled Runs). */
const POLL_RUNNING_MS = 3000
const POLL_IDLE_MS = 60_000

const STATUS_LABELS: Record<Status, string> = {
  RUNNING: 'Running…',
  SUCCESS: 'Success',
  PARTIAL: 'Partial',
  FAILED: 'Failed',
}

const STATUS_CLASSES: Record<Status, string> = {
  RUNNING: 'muted',
  SUCCESS: 'up',
  PARTIAL: 'warn',
  FAILED: 'down',
}

const TRIGGER_LABELS: Record<Run['trigger'], string> = {
  CRON: 'morning schedule',
  DUE_CHECK: 'catch-up check',
  MANUAL: 'Run now',
  RESTORE: 'Restore',
  PASTE: 'a pasted posting',
  ATTACH: 'an attached description',
}

type Fetched = { ok: true; health: Health } | { ok: false; message: string }

/** Reads run health; never rejects. */
async function fetchHealth(): Promise<Fetched> {
  try {
    const result = await api.GET('/api/run-health')
    if (result.data) return { ok: true, health: result.data }
    return { ok: false, message: `HTTP ${result.response.status}` }
  } catch (err: unknown) {
    return { ok: false, message: String(err) }
  }
}

/** "keyword (no API key)" or "Claude": the engine the next Run scores with. */
function scoringLabel(scoring: Scoring): string {
  const engine = scoring.engine === 'KEYWORD' ? 'keyword' : 'Claude'
  return scoring.llmConfigured ? engine : `${engine} (no API key)`
}

/**
 * The last full Run's health (AD-22): the scoring engine in force, the Run's status, IST times, Claude calls and
 * tokens, per-source counts and errors, whether a Run is executing, and sources that fetched nothing on each of the
 * last two finished full Runs. Each source name opens All jobs at that source's new postings of the Run (CAP-19).
 * "Run now" starts a full Run and the panel re-reads health until it finishes.
 */
export function RunHealth() {
  const [health, setHealth] = useState<Health | null>(null)
  const [refreshError, setRefreshError] = useState<string | null>(null)
  const [starting, setStarting] = useState(false)
  const [startError, setStartError] = useState<string | null>(null)
  const requested = useRef(0)
  const applied = useRef(0)

  // Overlapping reads can finish out of order: only a response newer than the last applied one is used. A failed
  // read keeps the last good data and polling goes on.
  const load = useCallback(() => {
    const seq = ++requested.current
    fetchHealth().then((result) => {
      if (seq <= applied.current) return
      applied.current = seq
      if (result.ok) {
        setHealth(result.health)
        setRefreshError(null)
      } else {
        setRefreshError(result.message)
      }
    })
  }, [])

  useEffect(() => {
    function onVisibilityChange() {
      if (document.visibilityState === 'visible') load()
    }
    load()
    document.addEventListener('visibilitychange', onVisibilityChange)
    return () => document.removeEventListener('visibilitychange', onVisibilityChange)
  }, [load])

  const running = health?.running ?? false
  useEffect(() => {
    const timer = window.setInterval(load, running ? POLL_RUNNING_MS : POLL_IDLE_MS)
    return () => window.clearInterval(timer)
  }, [running, load])

  async function runNow() {
    setStarting(true)
    setStartError(null)
    try {
      const result = await api.POST('/api/runs')
      if (result.response.status === 409) setStartError('A Run is already active.')
      else if (!result.data) setStartError(`Could not start a Run (HTTP ${result.response.status}).`)
      load()
    } catch (err: unknown) {
      setStartError(`Could not start a Run: ${String(err)}`)
    } finally {
      setStarting(false)
    }
  }

  if (health === null) {
    if (refreshError === null) return <p>Loading run health…</p>
    return (
      <p role="alert" className="down">
        Run health unavailable: {refreshError}
      </p>
    )
  }

  const last = health.lastRun
  return (
    <section aria-labelledby="run-health-heading" className="run-health">
      <div className="run-health-header">
        <h2 id="run-health-heading">Last run</h2>
        <button type="button" onClick={() => void runNow()} disabled={starting || health.running}>
          {health.running ? 'Running…' : 'Run now'}
        </button>
      </div>
      {refreshError && (
        <p role="status" className="muted" data-testid="refresh-error">
          Couldn’t refresh run health ({refreshError}); retrying.
        </p>
      )}
      {startError && (
        <p role="alert" className="down">
          {startError}
        </p>
      )}
      {health.running && (
        <p role="status" className="muted" data-testid="run-running">
          A run is in progress. This panel updates when it finishes.
        </p>
      )}
      {health.zeroResultSources.length > 0 && (
        <p role="alert" className="warn" data-testid="zero-results">
          {health.zeroResultSources.map(sourceName).join(', ')} returned no jobs on the last two runs — check its error, or
          whether the site changed.
        </p>
      )}
      <p className="muted" data-testid="scoring-engine">
        Scoring: {scoringLabel(health.scoring)}
      </p>
      {last ? <LastRun run={last} /> : <p className="muted">No run yet. Scheduled Runs start at 05:30 IST; Run now starts one any time.</p>}
    </section>
  )
}

function LastRun({ run }: { run: Run }) {
  return (
    <>
      <dl aria-label="Last run">
        <dt>Status</dt>
        <dd className={STATUS_CLASSES[run.status]} data-testid="run-status">
          {STATUS_LABELS[run.status]}
          {run.kind === 'TARGETED' && <span className="muted"> (targeted)</span>}
        </dd>
        <dt>Started</dt>
        <dd>
          <time dateTime={run.startedAt}>{formatIst(run.startedAt)}</time>{' '}
          <span className="muted">by {TRIGGER_LABELS[run.trigger]}</span>
        </dd>
        <dt>Finished</dt>
        <dd>{run.finishedAt ? <time dateTime={run.finishedAt}>{formatIst(run.finishedAt)}</time> : '—'}</dd>
        <dt>Claude</dt>
        <dd data-testid="run-llm">
          {run.llmCalls === 0 ? (
            <span className="muted">no calls</span>
          ) : (
            <>
              {formatCount(run.llmCalls)} {run.llmCalls === 1 ? 'call' : 'calls'}{' '}
              <span className="muted">
                ({formatCount(run.llmInputTokens)} input, {formatCount(run.llmOutputTokens)} output tokens)
              </span>
            </>
          )}
        </dd>
        {run.error && (
          <>
            <dt>Error</dt>
            <dd className="down">{run.error}</dd>
          </>
        )}
      </dl>
      {run.sources.length > 0 && (
        <table className="run-sources">
          <thead>
            <tr>
              <th scope="col">Source</th>
              <th scope="col">Fetched</th>
              <th scope="col">New</th>
              <th scope="col">Eligible</th>
            </tr>
          </thead>
          <tbody>
            {run.sources.map((source) => (
              <tr key={source.source}>
                <th scope="row">
                  <a href={allJobsHash({ run: run.id, source: source.source })}>{sourceName(source.source)}</a>
                  {source.error && <div className="down source-error">{source.error}</div>}
                </th>
                <td>{source.fetched}</td>
                <td>{source.newPostings}</td>
                <td>{source.eligible}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </>
  )
}
