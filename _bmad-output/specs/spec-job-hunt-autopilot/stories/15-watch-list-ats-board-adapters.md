---
title: 'Watch list and ATS board adapters'
type: 'feature'
created: '2026-11-09'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '284a3f40944bf2a71a60308ce253f4606af13faa'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
  - '{project-root}/_bmad-output/planning-artifacts/research/technical-job-sources-automated-collection-2026-11-03/digests/ats-boards-r1-1.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Many target companies publish jobs only on their own Greenhouse, Lever, Ashby or Workable board, and the app never checks them (CAP-12).

**Approach:** A `sourcing` watch list (AD-19) of company boards that the user edits on a new page. Four keyless adapters fetch every active board on each full Run; each board's first fetch is a baseline (AD-4). The list grows by itself from pasted postings whose link is on a known board, and name-based guesses become proposals the user confirms or rejects.

## Boundaries & Constraints

**Always:**
- **Table** `sourcing_watchlist_company`: `company`, `normalized_company` (`CompanyNames.normalize`), `ats_type` (`GREENHOUSE|LEVER|ASHBY|WORKABLE`), `board_token`, unique `(ats_type, board_token)`; plus `status` (`ACTIVE|PROPOSED|REJECTED|REMOVED`), `origin` (`USER|APPLY_URL|NAME_GUESS`), timestamps, and the last fetch's time, job count and error.
- **One writer:** all user writes go through `/api/sourcing/watchlist` (list, add, remove, confirm, reject); auto-adds and proposals come from `sourcing` code only.
- **Endpoints** (no key; `OutboundHttp`, `SourceJson.USER_AGENT`, 1 s between requests):
  - Greenhouse `boards-api.greenhouse.io/v1/boards/{t}/jobs?content=true` (`updated_at`, `UPDATED`)
  - Lever `api.lever.co/v0/postings/{t}?mode=json` (`createdAt` ms, `PUBLISHED`)
  - Ashby `api.ashbyhq.com/posting-api/job-board/{t}` (`publishedAt`, `PUBLISHED`)
  - Workable `www.workable.com/api/accounts/{t}?details=true` (`published_on`, `DATE_ONLY`)
- **Postings:** `source_name` = the ATS in lower case; `external_id` = `{board_token}:{job id}`; company = the watch-list entry's company; descriptions as plain text (`HtmlText`); work mode from the ATS's remote/workplace field, else `UNKNOWN`.
- **Fetching:** `FetchContext` carries the active boards (AD-2). Each board is fetched, stored and baselined on its own (baseline key `{ats}:{token}`), so one failing board loses nothing else. The Run's source row is per ATS (counts summed); it fails only when all its boards fail; an ATS with no boards has no row. Each board's last fetch time, job count and error are saved for the page.
- **Auto-add:** when a pasted posting's URL or apply URL is a board URL (`boards.greenhouse.io/{t}`, `job-boards.greenhouse.io/{t}`, `jobs.lever.co/{t}`, `jobs.ashbyhq.com/{t}`, `apply.workable.com/{t}`), that board is added `ACTIVE` with origin `APPLY_URL`. The intake entry point must be reusable by story 16.
- **Name guesses:** a pasted posting whose company is not on the list and whose links are not board URLs is queued. At the start of the next full Run's collection, up to 10 queued companies are probed with two tokens each (normalized name without spaces, and with hyphens) on all four ATSs; each board that exists with at least one job becomes `PROPOSED`. A company is probed once.
- **Manual add:** a board URL, or company + ATS + token. The board is fetched once; 400 if it does not exist. Re-adding a `REMOVED` or `REJECTED` board makes it `ACTIVE`, and its next fetch is a baseline again.
- **Removed and rejected** boards are never auto-added or proposed again.
- **Excluded companies** (`profile.exclude().company()`, compared normalized) are never added, proposed or probed; a manual add answers 409.
- **Page** `#/watchlist` (nav "Watch list"): active boards (company, ATS, board link, last fetched, jobs, error, Remove), proposals (board link, job count, Confirm/Reject), and the add form.
- OpenAPI snapshot and TS types regenerated; README section.

**Human decisions:**
- **No checkpoints (2026-11-04):** story 15 runs without a stop.
- **Only pastes grow the list:** CAP-12 names pastes and alert emails; collected sources (Himalayas, Jobicy, Infopark) never add companies. Alert emails join in story 16.
- **No seed list:** the list starts empty.

**Never:** an ATS search or directory endpoint; authenticated ATS APIs; EU Lever; LinkedIn/Naukri requests; personal data on the watch list; edits to V1–V15.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Auto-add | Paste with apply URL `https://boards.greenhouse.io/acme/jobs/123` | `acme` Greenhouse `ACTIVE`, origin `APPLY_URL`; next Run fetches it | N/A |
| Baseline | New board's first Run returns 5 jobs | 5 inserted `DROPPED(STALE)`; baseline saved | N/A |
| Next Run | Same board, one new job | Inserted eligible; the other 5 already seen | N/A |
| Board fails | Two Greenhouse boards, one 404 | The other stored; error saved on the failing board; Greenhouse row not failed | N/A |
| Excluded | Paste from Example Tech on a Lever board | Not added | Manual add → 409 |
| Guess | Paste from "Acme Labs" with no board link; Ashby `acmelabs` has jobs | Proposal after the next Run's probe; Confirm → `ACTIVE` | Reject → never proposed again |
| Removed | User removes `acme`; another `acme` paste arrives | Stays `REMOVED` | N/A |
| Manual add | `https://jobs.lever.co/nosuch` | — | 400, nothing stored |
| Merge | A board job matches a pasted posting without a description | Credited and the description attached (existing `PostingStore.credit`) | N/A |
| Each ATS | Recorded fixture per ATS | Fields mapped as above | Bad JSON → that board fails |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/sourcing/source/` -- `JobSource`, `FetchContext` (add boards), `FetchBatch`, `NormalizedPosting`, `SourceJson`, `HtmlText`, `SourceFetchException`; follow `HimalayasJobSource` (package-private constructor with a request gap for tests) and `InfoparkJobSource.Pacer`.
- `backend/src/main/java/com/jobhunt/sourcing/posting/PostingCollectionService.java` -- `collect`/`store` (lines ~70-130): per-source transaction and baseline by key; extend to per-board units for ATS adapters and the probe step.
- `backend/src/main/java/com/jobhunt/sourcing/posting/PostingIntakeService.java` -- `intake`/`store`: hook for auto-add and the probe queue (after the intake transaction).
- `backend/src/main/java/com/jobhunt/sourcing/posting/PastedUrl.java` -- URL parsing helpers; board URL parsing belongs in a new watch-list class, not here.
- `backend/src/main/java/com/jobhunt/sourcing/CollectionReport.java`, `pipeline/run/CollectionStep.java` -- per-ATS `SourceResult`; status rules unchanged.
- `backend/src/main/java/com/jobhunt/sourcing/CompanyNames.java`, `profile/CandidateProfile.java` (`exclude().company()`) -- normalization and exclusion.
- `backend/src/main/java/com/jobhunt/sourcing/checklist/SearchChecklistController.java` -- controller/ProblemDetail pattern.
- `backend/src/test/java/com/jobhunt/platform/http/FakeOutboundHttp.java`, `sourcing/source/Fixtures`, `test/resources/sources/` -- adapter unit tests with recorded fixtures; `sourcing/posting/PostingCollectionIT.java` `FakesConfig` for ITs (override adapters with no request gap).
- `drafting/engine/SourceLabels.java` -- already maps the four source names.
- `frontend/src/App.tsx` (routes, NAV), `Resumes.tsx` (small page template).
- `backend/src/main/resources/db/migration/` -- new `V16__sourcing_watchlist.sql` (watch list + probe queue).

## Tasks & Acceptance

**Execution:**
- [x] `V16__sourcing_watchlist.sql` -- watch-list and probe-queue tables.
- [x] `sourcing` -- board URL parser, watch-list store/service/controller, four adapters, per-board collection with baselines and last-fetch status, probe step, intake hook, exclusion guard.
- [x] `frontend/src/WatchList.tsx`, `App.tsx` -- page and nav.
- [x] Tests -- adapter unit tests on fixtures per ATS (mapping, dates, work mode, bad JSON); board URL parser; ITs through HTTP for every matrix row; module and architecture tests green.
- [x] OpenAPI snapshot + TS types; `README.md`.

**Acceptance Criteria:**
- Given a pasted posting whose apply link is on a company's Greenhouse board, then that company is on the watch list at once; the next full Run fetches its board as a baseline, and every later Run collects its new postings (CAP-12).
- Given `./mvnw verify` and the frontend build/lint, then all pass.

## Implementation Notes

- Planning: no checkpoints for story 15; approved without a stop per the user's 2026-11-04 instruction.
- Scope gate: about 2,260 tokens (over 1,600). Kept whole, as story 14 was, under the same no-stop instruction; the split candidate was name-guess proposals.

## Spec Change Log

## Review Triage Log

Iteration 0 (blind, edge-case, verification-gap):

| # | Source | Finding | Verdict | Evidence | Route |
|---|--------|---------|---------|----------|-------|
| 1 | blind + edge + gap | Link-only manual add uses the token as the company and checks exclusion against it | medium | `WatchListService.add`: `name = company ?: existing ?: token`; postings and drafts say "acme"; `jobs.lever.co/exampletech` passes the exclusion check | patch |
| 2 | blind | Remove acts on one click though it is sticky | low | `WatchList.tsx` `act(entry,'remove')` has no confirm; one-line fix | patch |
| 3 | gap | A board failing while *storing* is untested (only fetch failures) | low | pre-verified; `collectBoards` storing catch never entered by `WatchListIT` | patch |
| 4 | gap + blind | A pasted link on a PROPOSED board (→ ACTIVE/APPLY_URL, baseline forgotten) untested | low | pre-verified; `else if PROPOSED` branch unexercised | patch |
| 5 | gap + blind | Probe limit of 10 (oldest first) and the skip of a company that got a board are unpinned | low | pre-verified; only one company is ever queued in `WatchListIT` | patch |
| 6 | gap | `probeWatchList` catch (probe never fails the Run) untested | low | pre-verified; filed `defer` | defer |
| 7 | gap | `noticeOnWatchList` catch (watch list never fails a paste) untested | low | pre-verified; filed `defer` | defer |
| 8 | blind | Lower-cased tokens may 404 on case-sensitive Ashby boards | maybe-false | the implementer saw `ashby` (URL `Ashby`) answer live; one board only. Settle with a live check of a mixed-case Ashby board; medium if true | defer |
| 9 | blind + edge | A transient probe failure or interrupt still marks the company probed | low | true, but the spec says "probed once"; proposals are a convenience; a retry state adds complexity | reject |
| 10 | blind + edge | Probe adds up to ~80 s and fetches full boards just to count | low | worst case only with 10 queued companies, in a background Run; fix adds endpoint variants | reject |
| 11 | blind + edge | Interrupt drops remaining boards without recording them | low | only on shutdown, when the Run is abandoned anyway | reject |
| 12 | blind | `recordFetch` in the storing transaction can roll back postings | false | a one-row update on the same DB; atomic with the stored data is the intent (gap #3 relies on it) | reject |
| 13 | blind | Dead boards stay active and fail every Run | low | the error shows on the page and in Run health; the user removes it; auto-disable is new behavior | reject |
| 14 | blind | `{t}.workable.com` links not recognized; embed `for=` not URL-decoded | low / false | the host list is the spec's; valid tokens `[a-z0-9._-]` never need decoding | reject |
| 15 | blind | Greenhouse work mode always UNKNOWN | false | spec: "from the ATS's remote/workplace field, else UNKNOWN"; the location text still says "Remote" | reject |
| 16 | blind | Removed/rejected boards and the queue are not visible | low | the spec's page lists active boards and proposals; re-adding by hand works | reject |
| 17 | blind | Diff lacks `openapi.json` and fixtures | false | excluded from the review diff on purpose; snapshot test passes; fixtures checked for personal data | reject |
| 18 | edge | `activeBoards()` failure fails all sources | low | a DB read failure fails every source's store anyway | reject |
| 19 | edge | Partial board failures leave the ATS row's error empty | false | spec: the row "fails only when all its boards fail"; errors are saved per board for the page | reject |
| 20 | edge | Row `baseline` is OR-ed over boards | low | cosmetic in Run health; per-board baselines are correct | reject |
| 21 | edge | A DB error in the probe for one company blocks the queue head | low | needs a DB error; the Run still continues | reject |
| 22 | edge | Concurrent add may answer 201 for a changed row | low | needs two writers racing in a single-user app | reject |
| 23 | edge | Boards of a newly excluded company keep being fetched | low | exclusion is set before use and needs a restart to change; scoring drops excluded postings anyway | reject |
| 24 | edge | `skipped` dedupes identical unmappable JSON | low | a count only | reject |
| 25 | blind | Confirming an excluded proposal (409) untested | low | an excluded company is never proposed; needs a profile change between probe and confirm | reject |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.
