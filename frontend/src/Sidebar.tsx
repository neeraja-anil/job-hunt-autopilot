import { type KeyboardEvent, useRef, useState } from 'react'
import type { View } from './PostingList'
import type { Counts } from './useCounts'

/** Every sidebar destination; the active one (App's mapping of the route) gets `aria-current="page"`. */
export type NavItem = View | 'all' | 'links' | 'tracker' | 'reply' | 'resumes' | 'ats' | 'watchlist' | 'runs' | 'add'

type Link = { item: NavItem; href: string; label: string; count?: keyof Counts }

const GROUPS: { id: string; heading: string; links: Link[] }[] = [
  {
    id: 'jobs',
    heading: 'Jobs',
    links: [
      { item: 'today', href: '#/', label: 'Today', count: 'today' },
      { item: 'week', href: '#/week', label: 'Last 7 days', count: 'week' },
      { item: 'below', href: '#/below', label: 'Below threshold' },
      { item: 'dismissed', href: '#/dismissed', label: 'Dismissed' },
      { item: 'all', href: '#/all', label: 'All jobs' },
      { item: 'links', href: '#/links', label: 'Search links' },
    ],
  },
  {
    id: 'applications',
    heading: 'Applications',
    links: [
      { item: 'tracker', href: '#/tracker', label: 'Tracker', count: 'tracker' },
      { item: 'reply', href: '#/tracker?reply=1', label: 'Got reply', count: 'reply' },
    ],
  },
  {
    id: 'tools',
    heading: 'Tools',
    links: [
      { item: 'resumes', href: '#/resumes', label: 'Resumes' },
      { item: 'ats', href: '#/ats', label: 'ATS scanner' },
      { item: 'watchlist', href: '#/watchlist', label: 'Watch list' },
      { item: 'runs', href: '#/runs', label: 'Run health' },
    ],
  },
]

/**
 * The app shell's navigation (CAP-16): the Jobs, Applications and Tools groups with live counts, then Add job. A
 * left column from 768px wide (fixed, scrolling on its own); below that a top bar whose Menu button opens the same
 * list, which closes again when an item is chosen or on Escape. `onNavigate` runs on every click, so App can reopen
 * the chosen view afresh even when it is already shown.
 */
export function Sidebar({
  current,
  counts,
  onNavigate,
}: {
  current: NavItem | null
  counts: Counts
  onNavigate: () => void
}) {
  const [open, setOpen] = useState(false)
  // The menu closes whenever the active item changes, however the route changed (Back, an in-page link, a click).
  const [openedFor, setOpenedFor] = useState(current)
  if (openedFor !== current) {
    setOpenedFor(current)
    setOpen(false)
  }
  const menuButton = useRef<HTMLButtonElement>(null)

  function choose() {
    setOpen(false)
    onNavigate()
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.key === 'Escape' && open) {
      setOpen(false)
      menuButton.current?.focus()
    }
  }

  return (
    <header className={open ? 'sidebar open' : 'sidebar'} onKeyDown={onKeyDown}>
      <div className="sidebar-bar">
        <h1 className="brand">Job Hunt Autopilot</h1>
        <button
          ref={menuButton}
          type="button"
          className="menu-button"
          aria-expanded={open}
          aria-controls="sidebar-nav"
          onClick={() => setOpen((value) => !value)}
        >
          Menu
        </button>
      </div>
      <nav id="sidebar-nav" aria-label="Views" className="sidebar-nav">
        {GROUPS.map((group) => (
          <div key={group.id} className="nav-group">
            <h2 id={`nav-${group.id}`} className="nav-heading">
              {group.heading}
            </h2>
            <ul aria-labelledby={`nav-${group.id}`}>
              {group.links.map((link) => {
                const count = link.count === undefined ? undefined : counts[link.count]
                return (
                  <li key={link.item}>
                    <a
                      href={link.href}
                      aria-current={current === link.item ? 'page' : undefined}
                      onClick={choose}
                    >
                      <span>{link.label}</span>
                      {/* A space for the link's accessible name ("Today 12"); flex layout drops it visually. */}
                      {count !== undefined && ' '}
                      {count !== undefined && (
                        <span className="nav-count" data-testid={`count-${link.item}`}>
                          {count}
                        </span>
                      )}
                    </a>
                  </li>
                )
              })}
            </ul>
          </div>
        ))}
        <a
          href="#/add"
          className="add-job"
          aria-current={current === 'add' ? 'page' : undefined}
          onClick={choose}
        >
          <span aria-hidden="true">+ </span>Add job
        </a>
      </nav>
    </header>
  )
}
