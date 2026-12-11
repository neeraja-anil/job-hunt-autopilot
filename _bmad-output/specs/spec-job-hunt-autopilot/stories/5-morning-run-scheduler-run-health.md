---
title: 'Morning Run, scheduler and run health'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '35736ca4ac3455793376f8568071dfffb89ebe3d'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Collection runs only when a developer POSTs to a dev-only endpoint. CAP-3 needs the daily instance to run every morning on its own, catch up after the laptop sleeps, and show whether the last Run worked.

**Approach:** Build the `pipeline` module (AD-3, AD-13, AD-22):
- Runs, full or targeted, that share one database lock.
- A 05:30 IST cron and a 15-minute due-check.
- A per-Run, per-source and per-step log, kept for 90 days.

Its only step in this story is collection. The home view gets a last-Run health panel with the zero-results flag and a "Run now" button, read through `inbox` (AD-18). The dev-only collection endpoint is removed.

## Boundaries & Constraints

**Always:**
- **Time:** every timestamp comes from the platform `Clock`, and IST day boundaries use `Ist.ZONE`. No `Instant.now()` (ArchitectureRulesTest enforces this).
- **Lock:** at most one Run executes at a time, guarded by one Postgres lock, so it also holds across app restarts.
  - A full Run that finds the lock held is not started: the due-check will try again.
  - A targeted Run (`posting_ids`) queues behind the active Run, and it skips collection.
- **Triggers:**
  - A full Run starts from the 05:30 `Asia/Kolkata` cron, from the due-check, or from `POST /api/runs`.
  - The due-check runs every 15 minutes, and once about a minute after startup.
  - It starts a full Run only when all of these hold: the IST time is 05:00 or later; no full Run with status `SUCCESS` or `PARTIAL` has started since 05:00 IST today; fewer than 3 full Runs have started since then; and none is running.
  - The cron and the due-check exist only when `jobhunt.scheduler.enabled` is true (`local`). `POST /api/runs` exists in every profile.
- **Status:**
  - The collection step sets the Run's status: `SUCCESS` when every source succeeds, `PARTIAL` when some fail, `FAILED` when all fail or the step throws.
  - A Run left `RUNNING` by a crash or shutdown is marked `FAILED` ("interrupted") at startup.
- **Stored per Run:** kind, trigger, start and finish, status, error, LLM calls and tokens (zero until story 6), and one row per source with fetched, new and eligible counts and its error. `pipeline_run_step` logs every step attempt: step name, optional posting id, stage before and after, outcome, error, times.
- **Retention:** Runs older than 90 days are deleted, with their source and step rows, by a daily job that is also scheduler-gated.
- **Health view:** `inbox` serves `GET /api/run-health`. It shows the last Run: status, IST times, per-source counts and errors, a running indicator. It also flags every source whose fetched count was 0 on each of the last two finished full Runs.
- **API types:** the OpenAPI snapshot and generated TS types are regenerated (AD-14).

**Human decisions:**
- Stories 4–16 run without a spec stop unless stories.yaml sets one (user, 2026-11-04); story 5 has none.
- The 3-full-Runs-per-day cap, `PARTIAL` counting as done for the day, and a "Run now" button in every profile were chosen by the agent under that instruction.

**Never:**
- Scoring, contacts or drafting steps, or claiming postings with `FOR UPDATE SKIP LOCKED`: stories 6 onwards add per-posting steps and their claims.
- Any UI for targeted Runs: stories 12 and 13 start them.
- The 21-day tracking job: story 13.
- Notifications or email of Run results.
- Any posting list on the home view: story 7.
- Keeping `POST /api/sourcing/collections`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Morning cron | 05:30 IST, no Run today | Full Run starts, collection runs, status `SUCCESS`, per-source rows stored | N/A |
| Laptop woke late | 07:10 IST, no Run since 05:00 | Next due-check (≤15 min) starts a full Run | N/A |
| Already done | 09:00 IST due-check, a `PARTIAL` full Run started 05:30 | Nothing starts | N/A |
| Before 05:00 | 04:45 IST due-check, last Run yesterday | Nothing starts | N/A |
| Failed retry | 05:30 Run `FAILED` | 05:45 due-check starts another; after 3 full Runs today none more | N/A |
| One source down | Himalayas fails, others succeed | Run `PARTIAL`; Himalayas row has its error | N/A |
| All sources down | Every source fails | Run `FAILED` | Errors stored per source |
| Lock held | Full Run active; due-check or cron fires | No second Run; `POST /api/runs` returns 409 | `ProblemDetail` |
| Targeted queues | Full Run active; targeted Run requested | Targeted waits, then runs with no collection step | N/A |
| Crash | App stops mid-Run, restarts | That Run shown `FAILED` (interrupted); due-check may start a new one | N/A |
| Zero twice | Infopark fetched 0 on the last two finished full Runs | Health view flags Infopark | N/A |
| Zero once | Fetched 0 last Run, 12 the Run before | Not flagged | N/A |
| Retention | Runs from 91 and 89 days ago | The 91-day Run and its rows deleted; the 89-day one kept | N/A |
| Dev profile | `dev`, 05:30 | No cron, no due-check; `POST /api/runs` works | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/pipeline/package-info.java` -- `@ApplicationModule(allowedDependencies = sourcing, scoring, contacts, drafting)`. Keep it; pipeline orchestrates by calling those modules' public APIs (they must never depend on pipeline). Expose a small public API for `inbox` (e.g. `RunHistory` read model + `Runs` starter) at package top level; internals in a sub-package.
- `backend/src/main/java/com/jobhunt/inbox/package-info.java` -- inbox may depend on pipeline; put the `GET /api/run-health` controller and its response records here.
- `backend/src/main/java/com/jobhunt/sourcing/PostingCollector.java` -- `collect(Instant runStart) → CollectionReport` (per-source fetched, inserted, eligible, alreadySeen, duplicates, skipped, baseline, error). The collection step calls this; "new" = `inserted`.
- `backend/src/main/java/com/jobhunt/sourcing/posting/DevCollectionController.java` -- delete it. Its test in `backend/src/test/java/com/jobhunt/sourcing/posting/PostingCollectionIT.java` (the dev-trigger cases asserting the report and the 404 outside dev) moves to the new Run API's IT.
- `backend/src/main/java/com/jobhunt/platform/ClockConfig.java`, `platform/Ist.java` -- the Clock bean and `Ist.ZONE`. Tests use a settable clock (see how `PostingCollectionIT` fixes time) to drive the due-check.
- `backend/src/main/resources/application.yml`, `application-local.yml`, `application-dev.yml` -- `jobhunt.scheduler.enabled` already false by default, true in `local`, false in `dev`. Gate the scheduler beans with `@ConditionalOnBooleanProperty("jobhunt.scheduler.enabled")` (or equivalent) and `@EnableScheduling` on that config only, so tests don't fire schedules.
- `backend/src/main/java/com/jobhunt/platform/web/LocalOnlyRequestFilter.java` -- already rejects non-GET with a foreign Origin; `POST /api/runs` relies on it.
- `backend/src/main/resources/db/migration/` -- new `V4__pipeline_runs.sql`: `pipeline_run`, `pipeline_run_source`, `pipeline_run_step` (FKs from source/step to run with `on delete cascade`, check constraints on enums as text). Never edit V1–V3.
- Lock: a Postgres session-level advisory lock held on one dedicated connection for the Run's whole duration (`pg_try_advisory_lock` for full, `pg_advisory_lock` for targeted), released in `finally`; don't hold a transaction open for the Run. The Run itself executes on a single-thread executor so HTTP and schedulers return immediately.
- `backend/src/test/java/com/jobhunt/OpenApiSnapshotTest.java` -- regenerate with `./mvnw test -Dtest=OpenApiSnapshotTest -Dopenapi.write=true`, then `cd frontend && npm run gen:api` (also run by `prebuild`).
- `frontend/src/App.tsx`, `frontend/src/SearchChecklist.tsx` -- home view; add a `RunHealth.tsx` panel above the checklist in the same style (typed `api` client from `frontend/src/api/client.ts`, loading/error states). "Run now" POSTs then re-polls until the Run finishes.
- `README.md` -- replace the dev-trigger note with `POST /api/runs` and describe the schedule.

## Tasks & Acceptance

**Execution:**
- [x] `backend/src/main/resources/db/migration/V4__pipeline_runs.sql` -- Run, source and step tables -- AD-22 storage.
- [x] `backend/src/main/java/com/jobhunt/pipeline/**` -- Run entities/repositories, the lock, the Run executor with the collection step and step log, the startup interrupted-Run sweep, the due-check rule as a pure function of (now, today's full Runs), scheduler config (cron, due-check, retention), `POST /api/runs` (202 with the Run id, 409 when one is active), public read API for inbox.
- [x] `backend/src/main/java/com/jobhunt/inbox/**` -- `GET /api/run-health` with last Run, running flag and zero-results flags.
- [x] Delete `DevCollectionController` and move its IT coverage.
- [x] `frontend/src/api/openapi.json`, `schema.d.ts`, `frontend/src/RunHealth.tsx`, `App.tsx` -- regenerated types and the panel.
- [x] Tests: unit tests for the due-check rule and zero-results rule covering every matrix row they decide; ITs (Testcontainers) for a full Run end to end with `FakeOutboundHttp`-backed sources, the lock (concurrent full Runs, targeted queueing), the interrupted sweep, retention, `POST /api/runs` 202/409, `GET /api/run-health`, and the scheduler beans absent when disabled.
- [x] `README.md` -- schedule and `POST /api/runs`.

**Acceptance Criteria:**
- Given the `local` profile, when the app starts after 05:00 IST with no Run today, then within about a minute a full Run starts and the home view shows it running, then its result.
- Given `./mvnw verify` and `npm run build && npx oxlint` in `frontend`, then both succeed and `ApplicationModules.verify()` is green.

## Design Notes

The due-check rule is a pure function so it is tested exhaustively without a scheduler: `shouldStart(nowIst, fullRunsToday) → boolean`, where `fullRunsToday` are full Runs started at or after 05:00 IST of `nowIst`'s date. The cron is just an early due-check; using the same rule means a 05:30 cron never doubles a Run the due-check started at 05:15.

A session advisory lock rather than a lock row: it survives a 60-minute Run without a long transaction, and Postgres frees it automatically if the app dies, so a crash never leaves the pipeline locked.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success, no lint errors.

## Implementation Notes

- Planning: stories.yaml sets no spec checkpoint for story 5, and the user asked (2026-11-04) to build stories 4–16 stopping only at 6, 7, 11 and 16, so this spec is approved without a stop. Above the 1,600-token guide; kept whole as for stories 3 and 4.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B3, E1, E2, V-o | A Run left `RUNNING` after its lock is released (`finish` write fails, an `Error` escapes, sweep skipped) blocks the due-check all day and disables Run now | medium | `DueCheck` treats any `RUNNING` today as blocking; `execute` catches only `RuntimeException`; nothing clears the row until restart | patch |
| E3 | A hung collection holds the lock forever | false | `JdkOutboundHttp` has connect and request timeouts, and every adapter caps its pages | reject |
| B4, E7 | Cron and due-check both fire at 05:30; the trigger recorded is random, and the same-minute dedupe also swallows the retry when the first check threw | low | `0 */15` includes 05:30; `lastCheckMinute` is set before the call | patch |
| B1 | A source that errored is flagged "zero results" with "check whether the site changed" advice | low | The spec counts fetched 0 whatever the cause; the advice text is what misleads; wording fix only | patch |
| B2, E10 | A full Run whose collection threw (no source rows) counts in the last two, clearing every flag | medium | `retainAll(emptySet)`; with 3 retries a day, failures push real evidence out | patch |
| B5, E11 | `GET /api/run-health` reads in three transactions; can return `lastRun RUNNING` with `running=false` and stop polling | low | Separate repository calls; one read-only transaction fixes it | patch |
| B6 | Last Run will be a targeted Run once stories 12–13 exist, hiding the morning per-source table | medium | `lastRun()` takes either kind; the panel's purpose is the morning collection | patch |
| B7, E12, E13, E-claim | Panel never notices a Run the scheduler starts while open; one failed poll replaces the panel and stops polling; overlapping fetches can apply out of order | medium | Polls only while `running`; error state hides Run now; no sequence guard; violates AC 1 | patch |
| B8 | "The first runs at 05:30 IST" is false under `dev` | low | Scheduler off in dev; wording fix | patch |
| B9a, E9 | `insertSources` failure leaves no step-log row | low | Exception escapes `CollectionStep.run` before the attempt is written | patch |
| B9b, E8 | Zero configured sources gives `SUCCESS` | false | Three `JobSource` beans always exist; unreachable | reject |
| B10, E4 | Targeted Run id returned before any row; a lost queued Run leaves no trace | low | No caller in this story; stories 12–13 own the targeted UI and can record queued Runs | reject |
| E5 | `cancelWaiting` races `acquire` at shutdown | low | Shutdown-only; daemon thread; pooled connection closes with the pool | reject |
| E6 | Lock connection dies mid-Run, freeing the lock while the Run executes | low | Needs Postgres to drop one session while the app stays up; rare, and a fix adds lock polling | reject |
| E14 | `local`-profile IT can fire the wall-clock quarter-hour cron or startup due-check before the clock is set | medium | Test flakiness across :00/:15 boundaries; set the clock before refresh | patch |
| E15 | Baseline/skipped/duplicate counts no longer visible after the dev endpoint went | low | Spec stores fetched, new, eligible and error per source; extra counts not asked for | reject |
| B11a | `Thread.sleep(500)` as proof a targeted Run is queued | low | Weak but not flaky in the passing direction | reject |
| B11b | `RUNNING` row cleanup not in `finally`, so a failing assertion becomes a 30s timeout | low | Direct correction | patch |
| B11c | Shutdown, `handOver` rejection and `finish`-failure paths untested | low | The B3 patch covers the `finish`-failure consequence | reject |
| B12 | Review diff omits the OpenAPI snapshot | false | Generated artifact excluded on purpose; contract is checked by `OpenApiSnapshotTest` | reject |
| V1 | Scheduler entry points never called: trigger mapping, `startFullIfDue`, IST zone unverified | gap | Pre-verified: swapping `startFullIfDue` for `startFull` or dropping the zone passes all tests | patch |
| V2 | Zero-results query ordering unobservable with only two finished full Runs | gap | Pre-verified: `asc` passes | patch |
