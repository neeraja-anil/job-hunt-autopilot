---
title: 'Posting cards with score badges and quick actions'
type: 'feature'
created: '2026-12-12'
baseline_commit: '874b70cda0c9ecdc5831a725274f6fd6036a53cd'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/SPEC.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/20-summary-strip-all-jobs-pages.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Posting cards show the score as plain text, offer only Dismiss/Restore, repeat the location when it equals the work mode ("Remote · Remote"), and marking a job applied means a trip through the tracker. Sidebar counts go stale after in-page actions until the next navigation (deferred from story 17).

**Approach:** Every posting card (Today, Last 7 days, Below threshold, Dismissed, All jobs, and the posting detail page) gets a coloured score badge and the quick actions Open job, Track (with a few seconds' Undo) and Dismiss/Restore; the sidebar counts reload after each action. Covers CAP-17.

## Boundaries & Constraints

**Always:**
- Badge bands (SPEC assumption), from the profile's `thresholds` (not hard-coded 60/40): strong = threshold + 20 or more, borderline = threshold to threshold + 19, below = under the threshold; full scores use `thresholds.full`, preliminary ones `thresholds.prelim`. Preliminary badges stay marked "preliminary"; keyword-engine scores keep "keyword score". No score → "No score" as today.
- The band is computed on the server and exposed read-only on each posting (inbox, All jobs, detail), so every view agrees with the profile.
- Track is offered only on qualifying postings and calls the existing `POST /api/tracking/postings/{postingId}/applications`. It is deferred: clicking Track shows "Marking as applied… Undo" for 5 seconds and only then posts; Undo within the window cancels it and nothing is written. Leaving the page or view during the window posts immediately (keepalive), so a click is never silently lost.
- Open job opens the posting's first http(s) source URL in a new tab (`noopener`); absent when there is none.
- Location equal to the work mode label (case-insensitive) is shown once.
- After a saved Track, Dismiss or Restore, the card's list reloads and the sidebar counts reload.
- Keep every existing view, route, filter and notice; buttons keep accessible names naming the job.

**Never:** a new backend write path or a change to the posting stage machine (APPLIED stays terminal; the existing undo-applied endpoint is for Open in Gmail drafts only and is not used here); hard-coded thresholds in the frontend.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Strong full | full score 82, full threshold 60 | green "82 · full score" strong badge | N/A |
| Borderline prelim | prelim score 45, prelim threshold 40 | amber badge marked preliminary | N/A |
| Edge | full score exactly 80 / 79 / 60 / 59 | strong / borderline / borderline / below | N/A |
| Track then wait | click Track, 5 s pass | POST sent; card leaves Today; Tracker count +1 | 409 → warn notice, list reloads |
| Track then Undo | click Track, Undo within 5 s | no request; card unchanged | N/A |
| Track then navigate | click Track, change view at 2 s | POST sent at once | failure → error notice if still mounted |
| Remote | location "Remote", work mode REMOTE | "Company · Remote" | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/inbox/postings/InboxPosting.java` + `InboxPostingsService.java` -- the posting record every view uses (inbox, `AllPostings`, `InboxPostingDetail`); add a nullable `scoreBand` (`STRONG`/`BORDERLINE`/`BELOW`). Thresholds come from the candidate profile; `inbox/package-info.java` `allowedDependencies` may gain `profile` (or read them through `scoring` if it already exposes them).
- `frontend/src/api/openapi.json` -- regenerate via the backend's OpenAPI snapshot test/flow used by earlier stories; `npm run gen:api` rebuilds `schema.d.ts`.
- `frontend/src/PostingSummary.tsx` -- `Score` (render as badge with band class) and the facts line (location-once rule).
- `frontend/src/PostingList.tsx` -- `PostingActions` (add Open job, Track/Undo; keep Dismiss/Restore); used by `PostingDetail.tsx` too.
- `frontend/src/postingActions.ts` -- `usePostingActions`: add deferred `track` with cancel and flush-on-unmount/pagehide; call a counts refresh after each saved action.
- `frontend/src/AllJobs.tsx` -- cards currently have no actions; add `PostingActions`.
- `frontend/src/App.tsx` (`useCounts(JSON.stringify(route))`) + `frontend/src/useCounts.ts` -- add a way for pages to request a counts reload (e.g. a context exposing `refreshCounts`).
- `frontend/src/index.css` -- `.score`, `.badge` styles; add band colours for light and dark.
- `README.md` -- the morning-view section: badges, Track/Undo, Open job.

## Tasks & Acceptance

**Execution:**
- [x] backend inbox posting + service + tests -- add `scoreBand` from profile thresholds; unit-test the band edges; refresh the OpenAPI snapshot.
- [x] `frontend/src/PostingSummary.tsx` -- badge by band; location-once.
- [x] `frontend/src/postingActions.ts`, `PostingList.tsx`, `AllJobs.tsx`, `PostingDetail.tsx` -- Open job, deferred Track with Undo, actions on All jobs cards.
- [x] `frontend/src/App.tsx`, `useCounts.ts` -- counts reload after in-page actions.
- [x] `frontend/src/index.css` -- band colours (light + dark), action row layout on narrow screens.
- [x] frontend tests (Vitest) -- every matrix row (fake timers for Undo), counts reload, Open job link.
- [x] `README.md` -- document the cards.

**Acceptance Criteria:**
- Given a profile with `thresholds.full: 70`, when a full score of 85 is shown, then its badge is borderline (70–89 band), proving bands follow the profile.
- Given the Dismissed and Below threshold views, when a card renders, then it shows Restore (not Track or Dismiss) and Open job.

## Implementation Notes

## Spec Change Log

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | blind + edge | A disqualified (Excluded) posting with a high score gets a green strong badge | medium | `InboxPostingsService:229` bands by score only; `Decision.of` excludes any disqualified score | patch (disqualified → BELOW) |
| 2 | blind | Stale (Too old) posting with a high score shows green | low | true, but the score is a real match and the status says Too old | reject |
| 3 | blind | Restored posting under the threshold shows red in Today with no explanation | false | the card already shows the "Restored by you" badge (`PostingSummary`) | reject |
| 4 | blind | Next view can be stale after a flush on navigation | low | a second Track gets a 409 warning and a reload; graceful | reject |
| 5 | blind | Focus falls to body when Track and Undo swap, inside a 5 s window | medium | the clicked button is removed from the DOM each time | patch (move focus to Undo, back to Track) |
| 6 | blind | Band is colour-only for sighted colour-blind users | low | band name only in `.visually-hidden`; a `title` is a direct addition | patch |
| 7 | blind + edge | Mobile tab discard fires no `pagehide` | false | the app listens on 127.0.0.1 only; no mobile use. Wording "never lost" overstates | patch (soften README/comment wording) |
| 8 | blind | Cards offer Track for a posting that has an application | false | creating an application moves a non-terminal posting to APPLIED, so a qualifying posting has none | reject |
| 9 | blind | `ScoreBand` repeats the qualify rule of `Decision.of` | low | divergence only if the rule changes; fix is a cross-module refactor | reject |
| 10 | blind + verify | Restore's list and counts reload untested; All jobs reload after an action and flush on filter change untested | medium | no test clicks Restore or acts on an All jobs row (pre-verified gap) | patch (tests) |
| 11 | verify | Bands following a non-default profile only unit-tested | medium | filed disposition defer; wiring is one constructor line | defer |
| 12 | blind | Public record exposes a package-private enum | low | `InboxPosting.scoreBand()` returns package-private `ScoreBand`; making it public is a direct change | patch |
| 13 | blind | `InboxViewTest` fixture pairs a score with a null band | low | fixture-only | reject |
| 14 | blind | `thresholds.full` above 80 makes strong impossible, undocumented | low | true; one README sentence | patch |
| 15 | blind | Location rule misses close spellings ("Onsite", "Remote (India)") | low | spec says exact label equality | reject |
| 16 | blind | README omits the filter-change flush | false | README states a waiting Track is posted when the filters change | reject |
| 17 | blind | 409 test assertion is loose | low | still fails if neither reload happens | reject |
| 18 | blind | Spec in-review with empty notes | false | the orchestrator fills them at review | reject |
| 19 | edge | A reload drops the card during the wait; Undo vanishes while the timer runs | low | needs another tab or actor to change the posting within 5 s | reject |
| 20 | edge | Track/Dismiss briefly return before the reload answers | low | window is one request's latency; a second click gets a 409 warning | reject |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm test && npm run build && npx oxlint` -- expected: success.

**Manual checks:**
- After `docker compose up -d --build app`: Today shows coloured badges; Track then Undo leaves the card; Track and wait moves it to the Tracker and the sidebar Tracker count rises without navigating.
