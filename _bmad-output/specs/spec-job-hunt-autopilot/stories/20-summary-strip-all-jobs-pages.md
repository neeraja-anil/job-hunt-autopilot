---
title: 'Today summary strip, All jobs, Search links and Run health pages'
type: 'feature'
created: '2026-11-26'
baseline_commit: '22c0768aa0f28b7007b8d9121364ac3527a9bfc3'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/SPEC.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/17-app-shell-sidebar-counts.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Today ends in a long tail (run health, search checklist, platform status), and 1,832 stored jobs are reachable only through four 7-day views, so the 15 Naukri alert jobs and every older job cannot be found; the Run health table's rows lead nowhere (CAP-16 home half, CAP-19).

**Approach:** Today opens with a slim summary strip; the run panel and the checklist move to their own pages; a new Jobs → All jobs page lists every stored posting with search and filters; each Run health source row opens All jobs filtered to that row.

## Boundaries & Constraints

**Always:**
- **Summary strip** (top of Today, above the list): four items. *New jobs* = the sidebar's Today count (no link, the list is below). *Replies waiting* = the Got reply count → `#/tracker?reply=1`. *Last run* = OK / Partial / Failed / Running… / No run yet, with its IST start time → `#/runs`. *Search links* = "opened of total" for today's checklist (e.g. "3 of 12 opened") → `#/links`. An item that fails to load shows "—"; it never hides the strip or the list.
- **Routes and sidebar:** `#/all` (query `q`, `source`, `status`, `run`), `#/links`, `#/runs`. JOBS gains **All jobs** and **Search links** after Dismissed; TOOLS gains **Run health** after Watch list. Every existing route keeps working.
- **Pages:** `#/links` shows the existing `SearchChecklist`; `#/runs` shows the existing `RunHealth` plus the Database/Profile status block. Neither stays on Today.
- **All jobs:** a search box (title, company or location; case-insensitive), a source dropdown (sources that have postings), and status chips: All, Qualified, Below threshold, Too old, Excluded, Dismissed, Applied, Processing. Status mapping: Qualified = a qualifying stage (or restored awaiting a score); Below threshold / Too old / Excluded / Dismissed = DROPPED with BELOW_THRESHOLD / STALE / EXCLUDED / USER_DISMISSED; Applied = APPLIED; Processing = NEW or NEEDS_ATTENTION. Newest first-seen first, at most 200 rows, with "Showing 200 of N; narrow the search" when cut. Each row shows the status, uses the existing posting summary (title links to `#/posting/<id>`) and has no actions (story 21 adds them). Filters live in the hash, so Back and reload keep them.
- **Run health links:** in the source table each source name links to `#/all?run=<runId>&source=<name>`. All jobs then shows a removable banner naming the source and the Run's IST start, and lists that source's postings first seen during that Run (start to finish): the jobs behind the "New" column, not every fetched one (user decision 2026-11-26; no per-Run table). The `alerts` row covers the LinkedIn, Naukri and Indeed alert sources.
- **API:** one read-only `GET /api/inbox/postings/all` with optional `q`, `source`, `status`, `run`; returns the postings (the existing `InboxPosting` item shape) and the total before the cut. Unknown `status` → 400; unknown `run` → 404; `run` without `source` → 400.
- Component tests: strip states (run OK, Partial, Failed, Running, none yet; a failed item), All jobs filters and banner, the routes and sidebar items. A backend test per status mapping and the Run filter.

**Never:** changing the four existing list views or their counts; moving or rewriting `RunHealth`/`SearchChecklist` internals beyond the source-name link; posting actions on All jobs; a migration.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Alert jobs | Click "Job-alert emails" on Run health | All jobs lists the 15 Naukri alert jobs as Too old | N/A |
| Search | `q=kochi`, status Qualified | Qualified postings whose title, company or location contains "kochi" | N/A |
| Over the cap | 1,832 postings, no filter | 200 newest; "Showing 200 of 1,832" | N/A |
| No run yet | Fresh install | Strip says "No run yet"; Run health page says so | N/A |
| Strip item fails | Checklist request errors | "Search links —", rest of strip and list shown | N/A |
| Bad filter | `status=FOO` | 400; page shows an error and a "Clear filters" link | 400 problem |

</frozen-after-approval>

## Code Map

- `frontend/src/App.tsx` -- hash router (`parseHash`, `Route`, `current` mapping) and the Today tail to move; add the three routes.
- `frontend/src/Sidebar.tsx` -- `GROUPS` and `NavItem`; add `all`, `links`, `runs`.
- `frontend/src/useCounts.ts` -- reuse its `today` and `reply` counts in the strip (pass from App; no second fetch).
- `frontend/src/RunHealth.tsx` -- `LastRun` source table: make the source name a link (`sourceName()` label kept). Reuse as is otherwise.
- `frontend/src/SearchChecklist.tsx` -- reuse unchanged; the strip reads `/api/sourcing/checklist/today` itself (`links[].openedAt`).
- `frontend/src/PostingSummary.tsx` -- `PostingSummary({posting, linkTitle})` for All jobs rows.
- `frontend/src/test/fakeBackend.ts`, `fixtures.ts` -- extend for the new endpoint.
- `backend/.../inbox/postings/InboxPostingsController.java`, `InboxPostingsService.java` -- add the All jobs read beside `list`; reuse `posting(...)`, `scores.scoresFor`, `postings.credits`, `contacts.summaries`.
- `backend/.../sourcing/PostingQueries.java` (+ `posting/PostingQueryService.java`) -- add a filtered query (text, source names, stage/drop-reason set, source first-seen window) with a count; `Stage.qualifying()` defines Qualified.
- `backend/.../pipeline` `RunHistory` -- add a lookup of one Run's start and finish by id.
- `backend/.../sourcing/source/alerts/AlertSite.java` -- source names `linkedin`, `indeed`, `naukri` behind the `alerts` run row (`AlertJobSource.NAME`); posting credits use the site name, run rows use `alerts`. Expose the mapping, don't hard-code it in `inbox`.
- `frontend/src/api/openapi.json` -- regenerate the snapshot.

## Tasks & Acceptance

**Execution:**
- [x] Backend -- `RunHistory` lookup, filtered `PostingQueries` read, `GET /api/inbox/postings/all`, tests for each status mapping, text search, the cap and total, the Run filter (incl. `alerts`), and the 400/404 cases; OpenAPI snapshot.
- [x] `frontend/src/AllJobs.tsx` -- the page, filters in the hash, banner, cap note; component tests.
- [x] `frontend/src/SummaryStrip.tsx` -- the strip; component tests for each state.
- [x] `frontend/src/App.tsx`, `Sidebar.tsx`, `RunHealth.tsx` -- routes, sidebar items, Today tail moved, source-name links; update existing tests.
- [x] `README.md` -- the new pages in the UI section.

**Acceptance Criteria:**
- Given the running app, when the user opens Today, then the strip sits above the list and the run panel, checklist and platform status are gone from Today and present on Run health / Search links.
- Given the Run health page, when the user clicks a source name, then All jobs opens filtered to that source and Run, and removing the banner shows all jobs.
- Given `./mvnw verify` and `npm test && npm run build && npx oxlint`, then all pass.

## Implementation Notes

- `status` values: `qualified`, `below`, `too-old`, `excluded`, `dismissed`, `applied`, `processing`. A restored `NEW` posting (awaiting a score) is Qualified, so Processing is `NEW` without a restore, or `NEEDS_ATTENTION`; the statuses never overlap. The frontend derives each row's status from `stage`, `dropReason` and `awaitingScore` (`allJobsFilters.ts`), mirroring `AllJobsStatus`.
- Run filter ("the jobs behind the New column"): postings first seen within the Run's start..finish (or now while running) that have a source row of the filtered source(s) stored at the same instant as the posting. `PostingStore.insert` writes both with one `now`; a duplicate credited later has a later source row, so it is not counted, as the New column does not count it.
- `source` accepts a credit name or a Run row name; `PostingQueries.creditNamesOf` maps `alerts` to `AlertJobSource.creditNames()` (the `AlertSite` names), so `inbox` holds no mapping.
- The response also carries `sources` (credited names in use, for the dropdown) and `runStartedAt` (for the banner), so the page makes one request.
- The source dropdown sits under a collapsed **More filters** (SPEC: list screens collapse every filter but search and status chips); it opens by itself when a source is set. With a Run filter the banner replaces it; **Remove filter** clears `run` and `source` and keeps `q` and `status`.
- A debounced search update replaces the current history entry (`location.replace`); chips, source and Remove filter push one, so Back never walks partial queries.
- The strip re-reads run health on `visibilitychange` and every 3 s while the last Run is RUNNING, as `RunHealth` does.
- Strip New jobs / Replies waiting read `useCounts`, which does not tell loading from failed, so both show "—" until the counts arrive.

## Spec Change Log

## Review Triage Log

| ID | Finding | Verdict | Evidence | Route |
|----|---------|---------|----------|-------|
| G1 | `%` escape test cannot fail; `!` untested | gap | Pre-verified: no seeded row contains "100" | patch |
| G2 | Run filter's same-instant rule never exercised through a real insert | gap | Pre-verified: `AllJobsIT` seeds both rows by SQL; a clock change in `PostingStore.insert` would empty every Run link silently | patch |
| G3 | Remove filter keeping `q`/`status` untested | gap | Pre-verified: `navigate({})` passes the banner test | patch |
| G4 | Search box keeping its own typed text untested | gap | Pre-verified: unconditional `setQuery` passes; would eat a trailing space | patch |
| G5 | Latest-answer-wins guard untested | low | Needs a deferred-answer stub helper; localhost answers in order in practice; same untested pattern in `PostingList` | reject |
| B1 | Each debounced search adds a history entry, so Back walks partial queries | low | `navigate` sets `location.hash` on every pause; `location.replace` for typing is a direct correction | patch |
| B3/E3 | Old list, total and banner time shown under new filters until the answer arrives | low | State becomes `loading` only on mount; set it at fetch start | patch |
| B4/E1 | "Clear filters" does nothing when no filter is set (error on bare `#/all`) | low | No hashchange, no refetch; show the link only when filtered | patch |
| B5/E2 | Banner reads "Job-alert emails jobs new in the Run"; empty name for `run` without `source` | low | Text fix | patch |
| B6/E7 | Source dropdown shows raw "paste" | low | `SOURCE_NAMES` lacks `paste`; `PostingSummary` filters by `PASTE_SOURCE`, not the label | patch |
| B9/E9 | README says Remove filter "shows all jobs again" | low | Button keeps `q`/`status`; doc direct correction | patch |
| B13 | Strip keeps "Running…" after the Run finishes until navigation | low | Reads run health once per mount; Today is left open during the morning Run; other panels re-read on visibility | patch |
| B15 | `formatCount` duplicated in `AllJobs` and `RunHealth` | low | Direct correction: move to `format.ts` | patch |
| E4 | Picking "Any source" collapses More filters while in use | low | `open={… \|\| undefined}` drops the attribute; own open state | patch |
| B2/E5 | Filter changes refetch sidebar counts and scroll to top | low | Filters sit at the top of the page; four localhost reads | reject |
| B6b | Dropdown cannot pick all alert emails at once | low | Each alert site is selectable; Run links cover `alerts` | reject |
| B7 | Link on the source name, also for rows with New 0 | low | Frozen intent: "each source name links" | reject |
| B8 | Matrix "Alert jobs" row holds only while those jobs are in the last Run | low | Fix edits the frozen spec | reject |
| B10 | Missing IT cases: `run=abc`, blank source with run, null location, `paste` in sources | low | UUID param binding as other endpoints; `location` is `not null` (coalesce is moot) | reject |
| B11 | Missing FE tests: empty states, unknown status, extra source option | low | No named harm | reject |
| B12 | Status mapping duplicated FE/BE; fallback is Processing | low | DB check forces a drop reason on DROPPED; enum covered; a server-sent status adds API surface | reject |
| B14 | Chips use `aria-pressed`, not radios | low | Toggle buttons are announced with state; no named harm | reject |
| B16 | `openapi.json` not in the diff | false | Excluded on purpose; `OpenApiSnapshotTest` runs in verify | reject |
| B17 | `.gitignore` change unrelated | false | User agreed to commit it with the story 20 spec | reject |
| B18 | Spec status/logs stale; fakeBackend not extended | false | Status and logs are the orchestrator's; inline stubs serve the same purpose | reject |
| E6 | New jobs / Replies show "—" while counts load | low | Milliseconds on localhost; telling loading from failed adds a `useCounts` flag | reject |
| E8 | `status` not trimmed or lower-cased | low | The page always sends lower case | reject |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm test && npm run build && npx oxlint` -- expected: success.

**Manual checks:**
- After `docker compose up -d --build app`: Run health → "Job-alert emails" lists the Naukri alert jobs; Jobs → All jobs finds an older job by company name.
