---
title: 'Compact Tracker filters'
type: 'feature'
created: '2026-12-12'
baseline_commit: '428e46e65bdb72b44f5348f6a71ff6b0402bfd1a'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/SPEC.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/20-summary-strip-all-jobs-pages.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The Tracker (and Got reply) puts seven filters above the list (search, nine status checkboxes, company, work mode, referral state, has contact email, got reply), so the list starts far down the page. SPEC constraint: list screens put the list first, with only text search and status chips visible.

**Approach:** Keep the search box visible, turn the status checkboxes into the same toggle chips All jobs uses, and fold company, work mode, referral state, has contact email and got reply into a collapsed "More filters" section whose summary shows how many of them are set. Layout only; filter semantics, URLs and the Got reply route are unchanged. Applies the list-first constraint to CAP-7.

## Boundaries & Constraints

**Always:**
- Status chips are multi-select toggles (`aria-pressed`), same look as All jobs' chips, one per application status; none pressed = every status (as today with no checkbox ticked).
- "More filters" is a closed `<details>` by default; its summary reads "More filters" with nothing set, and "More filters (N)" when N of its filters are set (Got reply on counts as one). A filtered list is never mistaken for the full one.
- The open/closed state survives typing and list reloads on the page (it does not snap shut when a filter changes).
- Clear filters stays, resets every filter including chips, and is visible whenever any filter (visible or folded) is set.
- The "Add an application" section and every list row are unchanged.
- All jobs' existing "More filters" summary gets the same "(N)" count for its folded source filter, so both list screens follow one rule.

**Never:** changes to the tracker API, filter results, the `#/tracker` / Got reply routes, or the application form.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Fresh Tracker | no filters | search + status chips visible, "More filters" closed, no count, list right below | N/A |
| Folded filter set | company = Acme, work mode = Remote | summary "More filters (2)"; list filtered as today | N/A |
| Got reply route | `#/tracker` Got reply page | summary "More filters (1)" | N/A |
| Chip toggle | press Applied, then Interviewing | list shows both statuses; both chips pressed | N/A |
| Clear | chips + folded filters set | Clear filters resets all; count gone | N/A |
| All jobs | source = Himalayas | its summary "More filters (1)" | N/A |

</frozen-after-approval>

## Code Map

- `frontend/src/Tracker.tsx` -- the filter form (`tracker-filters`): search input, status `fieldset` of checkboxes (`toggleStatus`), company/work mode/referral selects, has-contact-email and got-reply (`trackerHash`) checkboxes, Clear filters (`otherFilters`). Restructure only; reuse `Filters`, `NO_FILTERS`, `toggleStatus`.
- `frontend/src/AllJobs.tsx` -- the chip markup (`.chips`, `.chip`, `aria-pressed`) and the `more-filters` `<details>` with `moreOpen` state to copy; add the count to its summary.
- `frontend/src/index.css` -- `.chips`, `.chip`, `.more-filters`; reuse, add little.
- `frontend/src/App.test.tsx:47` -- an existing Tracker filter test ("reopens the Tracker with its filters reset"); keep it passing.
- `README.md` -- Tracker section describes the filters.

## Tasks & Acceptance

**Execution:**
- [x] `frontend/src/Tracker.tsx` -- chips for statuses; folded section with count; Clear filters covering both.
- [x] `frontend/src/AllJobs.tsx` -- count on its More filters summary.
- [x] `frontend/src/index.css` -- any layout touch-ups (chips wrap on narrow screens).
- [x] `frontend/src/Tracker.test.tsx` (new) + `AllJobs.test.tsx` -- every matrix row.
- [x] `README.md` -- Tracker filter layout.

**Acceptance Criteria:**
- Given a filtered Tracker, when the page is reloaded through the sidebar, then filters reset as today (existing behaviour kept).
- Given a narrow window (375 px), when the Tracker opens, then the first application row is visible without scrolling past the filters.

## Implementation Notes

## Spec Change Log

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | blind + edge + verify | Clear filters ignores Got reply: hidden when only Got reply is set, and "(1)" stays after Clear | medium | `otherFilters` omits `reply`; Clear only resets local state; frozen spec says Clear resets every filter | patch (Clear also returns to the plain Tracker route, an existing route; shown when Got reply is on) |
| 2 | blind | Spec notes and change log empty | false | the orchestrator fills them at review | reject |
| 3 | blind | All jobs opens More filters when a link sets the source; Tracker always starts closed | low | spec says closed by default; All jobs behaviour predates this story | reject |
| 4 | blind + verify | 375 px criterion has no check | false | checked by headless-Chrome screenshots at 375 px during implementation (first row visible) | reject |
| 5 | blind | Full-width checkbox labels: a stray click far right toggles Got reply (a route change) | low | `.more-filters label.checkbox { display: flex }`; direct CSS correction | patch |
| 6 | blind | No All chip, so "none pressed = every status" is invisible | low | All jobs has an All chip; adding one is a direct addition | patch |
| 7 | blind | Folded-filter conditions written twice (`otherFilters`, `folded`) | low | a filter added to one list drifts from the other; direct correction | patch |
| 8 | blind | Summary label built differently on each screen | low | cosmetic | reject |
| 9 | blind | Tests miss: open state after Clear, Clear on Got reply, search reset | low | not asserted | patch (with #1) |
| 10 | blind | Test helpers cast away nulls | low | test-only clarity | reject |
| 11 | blind | README Tracker paragraph omits referral and Got reply; API line omits `referral=`; two long lines | low | text as quoted | patch |

## Verification

**Commands:**
- `cd frontend && npm test && npm run build && npx oxlint` -- expected: success.

**Manual checks:**
- After `docker compose up -d --build app`: Tracker shows the list right under search and chips; setting a folded filter shows "More filters (1)".
