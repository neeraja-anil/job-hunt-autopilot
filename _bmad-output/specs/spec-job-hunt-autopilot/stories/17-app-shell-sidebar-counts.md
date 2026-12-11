---
title: 'App shell with grouped sidebar and live counts'
type: 'feature'
created: '2026-11-22'
status: 'done'
baseline_commit: '3d942639d65908d53edff46bf24c1e7cde2ec0ff'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/SPEC.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Nine links of three different kinds (job lists, an action, tools) sit in one top row that wraps onto two lines and shows nothing about what is waiting, so the app reads like a document, not a tool (CAP-16).

**Approach:** Replace the top row with a grouped left sidebar showing live counts and an Add job button, keeping every hash route as it is. First add a frontend test harness so the shell, and every UI story after it, ships with component tests.

## Boundaries & Constraints

**Always:**
- **Groups, in order:** JOBS: Today, Last 7 days, Below threshold, Dismissed. APPLICATIONS: Tracker, Got reply. TOOLS: Resumes, Watch list. Then a prominent **+ Add job** button (`#/add`). Story 18 adds Search links (JOBS) and Run health (TOOLS); Run health and the checklist stay on Today until then.
- **Counts** (SPEC assumption): Today = postings in `GET /api/inbox/postings?view=today`; Last 7 days = `view=week`; Tracker = applications in `GET /api/tracking/applications` whose status is not terminal (`terminalStatus` in `format.ts`); Got reply = `?reply=true`. No other item shows a count. Counts reload on every route change. A count that fails to load is simply not shown; the page itself never errors because of it.
- **Routes unchanged:** every existing hash route and deep link works as before; the active item uses `aria-current="page"` with today's mapping (an application detail highlights Tracker or Got reply as now; a posting detail highlights nothing). Clicking a sidebar item still remounts its view (the Tracker's filters reset), as the current nav does.
- **Layout:** the sidebar is fixed on the left at 1024px and wider and scrolls on its own; content sits beside it. Below 768px it collapses into a top bar with a **Menu** button that opens the same grouped list. It is a `<nav aria-label="Views">` with group headings, usable by keyboard.
- **Styling:** plain CSS in `index.css` using its existing colour tokens, working in both its light and dark themes. No UI component library.
- **Tests:** Vitest + Testing Library + jsdom, run by `npm test` (`vitest run`). Shell tests stub `fetch`; they never call the backend.

**Never:** changing any page's content (summary strip, cards and filters are stories 18–20); a backend change; new routes; dark-mode work beyond keeping both existing themes readable.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Counts | 12 today, 48 week, 2 open + 1 rejected applications, 1 replied | Today 12, Last 7 days 48, Tracker 2, Got reply 1; others none | N/A |
| Zero | Nothing anywhere | Counts show 0 (not hidden) | N/A |
| Count fails | Inbox call returns 500 | Today and Last 7 days show no count; other counts and the page are fine | Silently omitted |
| Deep link | Open `#/tracker/<id>?reply=1` directly | Application page; Got reply active | N/A |
| Re-click | On Tracker with a filter set, click Tracker | Tracker reopens with filters reset | N/A |
| Unknown route | `#/nope` | Sidebar shown; "Page not found" as now | N/A |
| Narrow | 700px wide window | Top bar with Menu; Menu opens the grouped list; choosing an item closes it | N/A |
| Count refresh | Dismiss a Today posting, then click Last 7 days | Counts reflect the dismissal | N/A |

</frozen-after-approval>

## Code Map

- `frontend/src/App.tsx` -- `NAV`, `parseHash`, `useHashRoute`, the `current` mapping and `navSeq` remount logic; the nav markup to replace. Keep routing as is.
- `frontend/src/format.ts` -- `terminalStatus(status)`: reuse for the Tracker count.
- `frontend/src/api/client.ts` -- the typed `openapi-fetch` client to use for the count calls.
- `frontend/src/index.css` -- `:root` tokens with a `prefers-color-scheme: dark` block; `.nav` rules (around line 185) to replace; `main` width rules to adapt to a two-column layout.
- `frontend/vite.config.ts`, `frontend/package.json` -- add Vitest config (`test` block: jsdom, a setup file importing `@testing-library/jest-dom/vitest`) and the `test` script.
- `Dockerfile` -- runs `npm ci` and `npm run build` only; tests stay out of the image build.

## Tasks & Acceptance

**Execution:**
- [x] `frontend/package.json`, `vite.config.ts`, `src/test/setup.ts` -- add `vitest`, `jsdom`, `@testing-library/react`, `@testing-library/user-event`, `@testing-library/jest-dom` (exact versions); `npm test` runs once and exits.
- [x] `frontend/src/useCounts.ts` -- loads the four counts per the rules above; reloads on route change; a failure leaves that count undefined.
- [x] `frontend/src/Sidebar.tsx` -- grouped nav, counts, Add job button, Menu toggle below 768px.
- [x] `frontend/src/App.tsx` -- render the sidebar in place of the top nav; routing untouched.
- [x] `frontend/src/index.css` -- sidebar and two-column layout, both themes, the 768px breakpoint.
- [x] `frontend/src/Sidebar.test.tsx`, `App.test.tsx` -- one test per matrix row.

**Acceptance Criteria:**
- Given the app open on Today, when the user reads the sidebar, then every view is one click away in three labelled groups, with counts beside Today, Last 7 days, Tracker and Got reply.
- Given `npm test`, `npm run build` and `npx oxlint` in `frontend/`, then all pass; the backend build is unchanged.

## Implementation Notes

- Between the breakpoints the spec names: from 768px to 1023px the sidebar is a 12rem left column (still fixed, scrolling on its own); from 1024px it is 15rem. Below 768px it is the top bar with Menu.
- The breakpoints are checked by hand in a browser: jsdom ignores media queries, so the component tests cover the Menu's state (`aria-expanded`, the `open` class), not what is visible at each width.

## Spec Change Log

## Review Triage Log

| ID | Finding | Verdict | Evidence | Route |
|----|---------|---------|----------|-------|
| B1/E1 | Each sidebar click loads the counts twice (8 requests, 4 discarded) | low | `useCounts` key holds `navSeq` and the route; a click bumps `navSeq`, then `hashchange` changes the route. The spec's trigger is a route change only, so keying on the route alone is a direct correction | patch |
| B2/E2 | Counts go stale after an in-page action (dismiss, status change) until the next navigation | medium | Real and met daily, but the frozen intent sets the trigger to a route change (matrix row "Count refresh … then click Last 7 days"). Story 19 adds quick actions on the same flows; refreshing after actions belongs there | defer |
| B3 | Focus falls to body after choosing an item in the narrow menu | low | Only below 768px; laptop use; the fix adds focus management | reject |
| B4/E5 | Narrow menu stays open after Back/Forward or an in-page link | low | `open` is reset only in `choose()`; closing when `current` changes is a one-line direct correction | patch |
| E4/E6/E7/E8 | Escape outside the header, outside click, resize, 100vh on mobile | low | Narrow-window edge cases on a laptop app; each fix adds a handler or layout rule | reject |
| B5 | Screen readers hear a bare number after the label | low | Single sighted user; fix adds hidden text per link | reject |
| E3 | A good count disappears when a reload fails | false | Spec: "A count that fails to load is simply not shown"; the code does exactly that | reject |
| B9 | `stubBackend` quietly 404s unrouted requests | low | General test-infra hardening; the concrete gap (G3) is patched | reject |
| E9 | `stubBackend` drops `fetch(url, init)`'s method and body | low | `new Request(input)` ignores `init`; one-argument direct correction | patch |
| G1/B6 | No test of a reload from a route change without a sidebar click | gap | Pre-verified by mutation (key `navSeq` only: all pass) | patch |
| G2 | Escape focus-return assertion passes without the focus call | gap | Pre-verified by mutation | patch |
| G3 | Today count's `view` not checked by the stub | gap | Pre-verified (`view=below` passes) | patch |
| G4/B7 | No test of a count call rejecting (network down) | gap | Pre-verified (removing `.catch` passes) | patch |
| G5/B8 | Add job `aria-current` untested | gap | Pre-verified by mutation | patch |
| B10/G-O | README's test line omits `npm test` | low | Doc direct correction | patch |
| B11 | 768–1023px behaviour (12rem column) not recorded | low | Spec silent between breakpoints; record in Implementation Notes | patch |

## Verification

**Commands:**
- `cd frontend && npm test` -- expected: all tests pass.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

**Manual checks:**
- After `docker compose up -d --build app`, the app at `localhost:8080` shows the sidebar; resizing below 768px shows the Menu bar.
