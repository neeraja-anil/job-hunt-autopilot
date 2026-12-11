import { useEffect, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'

type Checklist = components['schemas']['SearchChecklist']
type SearchLink = components['schemas']['SearchLinkView']
type Site = SearchLink['site']

const SITES: { site: Site; name: string }[] = [
  { site: 'LINKEDIN', name: 'LinkedIn' },
  { site: 'NAUKRI', name: 'Naukri' },
  { site: 'INDEED', name: 'Indeed' },
]

type State =
  | { kind: 'loading' }
  | { kind: 'ready'; checklist: Checklist }
  | { kind: 'error'; message: string }

/** "Tuesday, 3 November 2026" for the checklist's IST date (a plain date, so formatted without a time zone shift). */
function formatIstDate(istDate: string): string {
  return new Date(`${istDate}T00:00:00Z`).toLocaleDateString('en-IN', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  })
}

/**
 * Today's LinkedIn, Naukri and Indeed search links (AD-21). Clicking a link ticks it; its checkbox ticks or unticks it. Ticks
 * are saved on the server, so they survive reloads and restarts.
 */
export function SearchChecklist() {
  const [state, setState] = useState<State>({ kind: 'loading' })
  const [saveError, setSaveError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    function load() {
      api
        .GET('/api/sourcing/checklist/today')
        .then((result) => {
          if (cancelled) return
          if (result.data) setState({ kind: 'ready', checklist: result.data })
          else setState({ kind: 'error', message: `HTTP ${result.response.status}` })
        })
        .catch((err: unknown) => {
          if (!cancelled) setState({ kind: 'error', message: String(err) })
        })
    }
    // A tab left open past IST midnight must show the new day's links, not tick yesterday's.
    function onVisibilityChange() {
      if (document.visibilityState === 'visible') load()
    }
    load()
    document.addEventListener('visibilitychange', onVisibilityChange)
    return () => {
      cancelled = true
      document.removeEventListener('visibilitychange', onVisibilityChange)
    }
  }, [])

  function replaceLink(updated: SearchLink) {
    setState((current) =>
      current.kind === 'ready'
        ? {
            kind: 'ready',
            checklist: {
              ...current.checklist,
              links: current.checklist.links.map((link) => (link.id === updated.id ? updated : link)),
            },
          }
        : current,
    )
  }

  async function setOpened(link: SearchLink, opened: boolean) {
    if ((link.openedAt != null) === opened) return
    try {
      const result = await api.PUT('/api/sourcing/checklist/links/{id}/opened', {
        params: { path: { id: link.id } },
        body: { opened },
      })
      if (result.data) {
        replaceLink(result.data)
        setSaveError(null)
      } else {
        setSaveError(`Could not save the tick (HTTP ${result.response.status}).`)
      }
    } catch (err: unknown) {
      setSaveError(`Could not save the tick: ${String(err)}`)
    }
  }

  if (state.kind === 'loading') return <p>Loading today’s search links…</p>
  if (state.kind === 'error') {
    return (
      <p role="alert" className="down">
        Search links unavailable: {state.message}
      </p>
    )
  }

  const { checklist } = state
  return (
    <section aria-labelledby="checklist-heading" className="checklist">
      <h2 id="checklist-heading">Today’s searches</h2>
      <p className="muted">
        <time dateTime={checklist.istDate} data-testid="checklist-date">
          {formatIstDate(checklist.istDate)}
        </time>{' '}
        (IST) · last 24 hours
      </p>
      {saveError && (
        <p role="alert" className="down">
          {saveError}
        </p>
      )}
      {SITES.map(({ site, name }) => {
        const links = checklist.links.filter((link) => link.site === site)
        if (links.length === 0) return null
        const opened = links.filter((link) => link.openedAt != null).length
        return (
          <div key={site} className="site">
            <h3>
              {name}{' '}
              <span className="muted">
                {opened}/{links.length} opened
              </span>
            </h3>
            <ul>
              {links.map((link) => {
                const isOpened = link.openedAt != null
                return (
                  <li key={link.id} className={isOpened ? 'opened' : undefined}>
                    <input
                      type="checkbox"
                      checked={isOpened}
                      onChange={(event) => void setOpened(link, event.target.checked)}
                      aria-label={`${name} ${link.label} opened`}
                    />
                    <a
                      href={link.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      onClick={() => void setOpened(link, true)}
                      onAuxClick={(event) => {
                        if (event.button === 1) void setOpened(link, true)
                      }}
                    >
                      {link.label}
                    </a>
                  </li>
                )
              })}
            </ul>
          </div>
        )
      })}
    </section>
  )
}
