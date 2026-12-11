---
title: 'Morning view'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '44253896d12cd2692525df6c1dda54a41e7fbe3c'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Postings are collected and scored, but the user can't see any of them. The success signal starts with "the user opens the app to that day's qualifying postings". The user also needs to throw out a posting, or bring back one the scorer dropped.

**Approach:** Add read-only morning-view screens served by `inbox` (AD-18):
- today's qualifying postings;
- a posting detail page with credits, score and insights;
- "last 7 days", "below threshold (last 7 days)" and "dismissed (last 7 days)" lists.

Dismiss and Restore write through `sourcing`'s stage API (AD-16, AD-3). A Restore starts a targeted Run (AD-13), in which `scoring` makes the restored posting qualify.

## Boundaries & Constraints

**Always:**
- **Who reads and writes:** `inbox` only reads, composing public read APIs of `sourcing`, `scoring` and `pipeline`; it writes nothing (AD-18). Dismiss and Restore are posted to an endpoint owned by `pipeline` (Restore must start a Run, and `sourcing` can't depend on `pipeline`). It calls `sourcing`'s stage API.
- **Qualifying:** stage `SCORED`, `PRELIM_SCORED`, `CONTACTS_READY` or `DRAFTED`.
- **Views**, all sorted by score (highest first), then newest first-seen:
  - **Today** (the home view): qualifying postings first seen in the last 24 hours.
  - **Last 7 days:** qualifying, first seen in the last 7 days.
  - **Below threshold:** `DROPPED(BELOW_THRESHOLD)`, first seen in the last 7 days, showing the score that dropped them.
  - **Dismissed:** `DROPPED(USER_DISMISSED)`, first seen in the last 7 days.
- **What each posting shows**, in lists and detail:
  - title, company, location, work mode, stated pay, and the posted date and first-seen time in IST;
  - the score with its kind, where "preliminary" is labelled as such;
  - the one-line summary;
  - one credit link per `sourcing_posting_source` row, labelled with the source name (AD-15).
- **Detail page:** everything above, plus the insights, experience fit, the full description as plain text, the Apply link (`apply_url`, opens in a new tab), the stage and the drop reason.
- **Dismiss:** from a qualifying stage → `DROPPED(USER_DISMISSED)` by compare-and-set against the stage the user saw. If the stage has moved on, it answers 409 `ProblemDetail` and the UI refreshes.
- **Restore:**
  - From any `DROPPED`, it moves the posting to `NEW`, marks it restored, and starts a targeted Run for that posting.
  - In that Run, `scoring` makes a restored posting qualify, with no prefilter and no threshold. It reuses the stored score without a Claude call when one exists (full → `SCORED`, preliminary → `PRELIM_SCORED`). Otherwise it scores the posting first.
  - Restore is exempt from the 24h rule (AD-4).
  - The posting then appears in Today, because its first-seen time is unchanged, only when it was first seen in the last 24h. Otherwise it appears in Last 7 days.
- **Links:** every external link is `target="_blank" rel="noopener noreferrer"`. No `tel:` links.
- **API types:** the OpenAPI snapshot and generated TS types are regenerated (AD-14).

**Human decisions:**
- stories.yaml sets a done checkpoint for story 7: after review, the build stops for the user to check the screens before merging.
- The view definitions above, Restore's "qualify anyway" rule, and hash routing were chosen by the agent (user instruction 2026-11-04: no spec stop unless stories.yaml sets one).

**Never:**
- Contacts, LinkedIn People links or drafts: stories 8 and 11.
- The application tracker or "mark applied": story 9.
- Paste or attach-description: story 12.
- Retry for `NEEDS_ATTENTION`.
- Editing postings.
- Pagination beyond the limits below.
- Any write from `inbox`.
- Rendering the description as HTML.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Today | `SCORED` 82 (first seen 3h ago), `PRELIM_SCORED` 55 (5h ago), `SCORED` 70 (30h ago) | Today lists 82, 55; Last 7 days lists all three | N/A |
| Two credits | One posting with infopark and himalayas source rows | Two credit links, each to its `source_url` | N/A |
| Below threshold | `DROPPED(BELOW_THRESHOLD)` score 31, 2 days ago | Listed with 31; not in Today | N/A |
| Old drop | `DROPPED(BELOW_THRESHOLD)` 9 days ago | Not listed | N/A |
| Dismiss | User dismisses a `SCORED` posting | `DROPPED(USER_DISMISSED)`; gone from Today; in Dismissed | N/A |
| Dismiss race | Stage changed since the page loaded | 409, list refreshes | `ProblemDetail` |
| Restore below threshold | Restore a full-scored 31 | `NEW` + restored → targeted Run → `SCORED` with score 31, no Claude call | N/A |
| Restore dismissed prelim | Restore a dismissed `PRELIM_SCORED` 55 | → `PRELIM_SCORED` | N/A |
| Restore unscored | Restore a `DROPPED(STALE)` posting with no score | Scored by Claude, then `SCORED`/`PRELIM_SCORED` whatever the score | Claude failure: normal attempts rule |
| Restore not dropped | Restore a `SCORED` posting | 409 | `ProblemDetail` |
| Unknown id | Detail of a missing id | 404 | `ProblemDetail` |
| Empty | No qualifying postings | Today shows an empty state naming the last Run's time | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/inbox/package-info.java` -- inbox may depend on sourcing, scoring, contacts, drafting, tracking, pipeline; nothing depends on it. Add `inbox/postings/` (controller, service, response records) next to `inbox/runhealth/` (copy its style: one read-only `@Transactional(readOnly = true)` service method per endpoint, IST `OffsetDateTime`s).
- `backend/src/main/java/com/jobhunt/sourcing/` -- add a public query API (e.g. `PostingQueries`): list postings by stages/drop reason and a first-seen lower bound (limit 200), get one by id, and their source rows (`source_name`, `source_url`) in one batch for many ids. Add `PostingStages.restore(id)`: `DROPPED → NEW` compare-and-set that sets a new `restored_at` and resets attempts/last_error (reuse `compareAndSetNew`); AD-3 already allows `DROPPED → NEW`. Expose `restoredAt` (or a boolean) on `PostingForScoring`.
- `backend/src/main/java/com/jobhunt/sourcing/posting/Posting.java`, `PostingRepository.java`, `PostingStageService.java`, `PostingSource.java` -- entity/repo/CAS to extend.
- `backend/src/main/java/com/jobhunt/scoring/` -- add a public read API (e.g. `ScoreQueries.scoresFor(ids)` → score, kind, summary, insights, experience fit). In `scoring/score/PostingScoringService.java`: for a restored posting skip the prefilter; if a score row exists, decide by its kind with no Claude call and no threshold; otherwise score with Claude and then qualify by kind regardless of score. Record on the score row that the decision was a user restore (new nullable column or flag).
- `backend/src/main/java/com/jobhunt/pipeline/Runs.java` (`startTargeted(postingIds, trigger)`), `RunTrigger.java` -- add `RESTORE`; the `pipeline_run.trigger` check constraint needs it too.
- `backend/src/main/java/com/jobhunt/pipeline/run/RunController.java` -- model for a new `pipeline` controller: `POST /api/postings/{id}/dismiss` (body: the stage the user saw) → `sourcing.drop(id, seen, USER_DISMISSED)`, 204 or 409; `POST /api/postings/{id}/restore` → `sourcing.restore(id)` then `runs.startTargeted([id], RESTORE)`, 202 with the Run id, or 409 if not dropped, 404 if missing.
- `backend/src/main/resources/db/migration/` -- new `V6__morning_view.sql`: `sourcing_posting.restored_at timestamptz null`; the score-row restore flag; widen `pipeline_run.trigger` check with `RESTORE`. Never edit V1–V5.
- `backend/src/main/java/com/jobhunt/platform/web/LocalOnlyRequestFilter.java` -- already guards POSTs (foreign Origin rejected).
- `frontend/src/App.tsx`, `RunHealth.tsx`, `SearchChecklist.tsx`, `index.css`, `api/client.ts` -- current single page. Add hash routing without a new dependency (`#/` Today with run health and checklist, `#/week`, `#/below`, `#/dismissed`, `#/posting/<id>`), a `PostingList.tsx` and `PostingDetail.tsx`, a small nav. Reuse the typed `api` client, loading/error states, `--warn` and existing styles. Show IST times with `Intl.DateTimeFormat('en-IN', { timeZone: 'Asia/Kolkata' })`. Description as text with preserved line breaks (`white-space: pre-wrap`), never `dangerouslySetInnerHTML`.
- `backend/src/test/java/com/jobhunt/OpenApiSnapshotTest.java` -- regenerate the snapshot, then `npm run gen:api`.

## Tasks & Acceptance

**Execution:**
- [x] `V6__morning_view.sql`.
- [x] `sourcing` query API + `restore` + `restoredAt` on `PostingForScoring`, with tests.
- [x] `scoring` read API + restored-posting decision, with tests.
- [x] `pipeline` dismiss/restore controller + `RESTORE` trigger.
- [x] `inbox/postings/**` list (`GET /api/inbox/postings?view=today|week|below|dismissed`) and detail (`GET /api/inbox/postings/{id}`).
- [x] Frontend routes, list, detail, dismiss/restore buttons, nav; regenerated types.
- [x] Tests: an IT (Testcontainers) covering every matrix row through the HTTP API, with the targeted Run awaited; unit tests for view windows and sorting; the existing suites still green.
- [x] `README.md` -- the views and what Restore does.

**Acceptance Criteria:**
- Given the `local` daily instance after a Run that scored postings, when the user opens `http://localhost:8080/`, then Today lists them with credits and scores, a posting opens its detail with insights, Dismiss removes it from Today, and Restore from Below threshold brings it back qualified.
- Given `./mvnw verify` and `npm run build && npx oxlint`, then all pass and `ApplicationModules.verify()` is green.

## Design Notes

Restore goes through a targeted Run instead of writing `SCORED` directly because only `scoring` turns a score into a stage (AD-16) and only Runs do stage work (AD-3); the Run reuses the stored score, so a Restore costs no Claude call when the posting was already scored.

Hash routing keeps the Spring static-resource serving unchanged (no server-side fallback route for deep links) and adds no dependency.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: stories.yaml sets no spec checkpoint for story 7 (done checkpoint only), so this spec is approved without a stop per the user's 2026-11-04 instruction. Above the 1,600-token guide; kept whole as for stories 3–6.

- Done checkpoint (2026-11-04): the user checked the screens in the dev preview, with keyword scores and Indeed links in place, and approved.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B2, E2, V-o | `restored_at` is never cleared, so a restored posting skips the prefilter and threshold on every later rescoring | medium | Nothing resets it; the spec says "in that Run" | patch |
| B1, E1, V-o | The 200 cap is applied by newest first-seen before the score sort | low | SQL `limit 200 order by first_seen desc`, then sorted in memory; direct fix | patch |
| B4, B5, E5 | A restored posting waiting in `NEW` is in no list; the detail page polls every 3 s forever and says "being scored" for any `NEW` posting | medium | No view lists `NEW`; the poll has no stop or visibility check | patch |
| B3, E3 | Restore commits `NEW`, then `startTargeted` throws (shutdown), so the client gets a 500 | low | Posting stays restored; the next full Run scores it; answer 202 instead | patch |
| E4 | A queued targeted Run that never starts leaves a phantom Run id | low | The UI watches the posting's stage, not the Run id; the posting is picked up by the next full Run | reject |
| B6 | Restored, disqualifier and prefilter rule never shown | low | `PostingScore` has them; the inbox response drops them; direct additions | patch |
| B7, E6 | One shared busy flag re-enables a button mid-request | low | `setBusy(null)` in `finally`; a Set of ids is direct | patch |
| B8 | Dismiss/Restore buttons lack distinguishing accessible names | low | Direct `aria-label` | patch |
| B9 | Dismiss notice can be false; no undo; window keyed on first seen | low | Text fix direct; undo and window rework add surface | patch (text only) |
| B10 | Stored score reused only when its kind matches | false | A stored preliminary score on a posting that now has a description would make it `PRELIM_SCORED` with a description, which AD-3 forbids; the spec's "when one exists" means a usable score | reject |
| B11 | Missing tests: >200 ordering, restored rescore, Run not starting, `CONTACTS_READY`, boundaries, `EXCLUDED`/`STALE` detail, concurrent CAS | low | Covered for the patched items below; the rest are guard-only | patch (with fixes) |
| B12 | Review diff omits the OpenAPI snapshot | false | Excluded generated artifact; `OpenApiSnapshotTest` passed | reject |
| E7 | 409 message can read "now SCORED, not SCORED" | low | Two reads race; direct wording fix | patch |
| E8 | `Intl.DateTimeFormat.format` throws on an invalid date | low | Direct guard | patch |
| V-o3 | `scoreKind` non-null with a null score for prefilter-excluded postings | low | Direct: null kind when score is null | patch |
| V1 | `Stage.qualifying()` including `CONTACTS_READY` untested | gap | Pre-verified | patch |
| V2 | Frontend 409 refresh has no automated test | gap | Pre-verified; no frontend test harness, and story 7 has a human done checkpoint | defer |
