---
title: 'Posting store with Himalayas and Jobicy'
type: 'feature'
created: '2026-11-03'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '50373e7605467920af7069d724b4701da98d72e4'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Nothing collects postings yet. Every later step (scoring, contacts, drafts, the morning view) needs one store of postings in one format, with duplicates merged, sources credited, and the 24h rule decided once.

**Approach:** Build the `sourcing` posting core (AD-2, AD-3, AD-4, AD-15, AD-17): `NormalizedPosting`, the `JobSource` port, a collection service that dedupes, credits, judges eligibility at insert and handles a new source's baseline, and the stage compare-and-set API. Its first two adapters are Himalayas and Jobicy, both public JSON APIs.

## Boundaries & Constraints

**Always:**
- Adapters only fetch and map, through platform `OutboundHttp`. They never touch the database, the profile or the Clock directly: inputs arrive in `FetchContext`.
- `first_seen_at` is set at insert from the platform Clock and never changes. Eligible iff `min(posted_at, first_seen_at) >= runStart - 24h`. For `UPDATED` sources only `first_seen_at` counts; `DATE_ONLY` is read as the end of that IST day. Ineligible postings are inserted as `DROPPED(STALE)`.
- A source's first successful collection is its baseline: every new posting from it is `DROPPED(STALE)`.
- One posting-source row per source of a job (`source_name`, `source_url`, `external_id`, `posted_at`); `(source_name, external_id)` is unique. A cross-source duplicate (normalized company, title, location, canonical first seen in the last 30 days) adds a source row to the canonical posting and never creates a second posting.
- Each source's batch is persisted in its own transaction. One source failing (HTTP error, bad JSON) leaves the other sources' results intact and is reported with the error.
- Stage changes only through `advanceStage(id, expectedFrom, to)` and `drop(id, expectedFrom, reason)`, as compare-and-set, accepting only the AD-3 transitions.
- Tests use saved fixture JSON and `FakeOutboundHttp`; no test calls himalayas.app or jobicy.com.

**Human decisions:**
- **Trigger:** a `dev`-profile-only `POST /api/sourcing/collections` runs one collection and returns the `CollectionReport`. The bean does not exist in `local`, so the daily database's baseline waits for story 5's first Run, which removes or replaces this endpoint.
- **Size:** keep the full spec (about 3,100 tokens), with both adapters in this story.

**Never:** The pipeline, scheduler, Runs or run health (story 5). Scoring or profile-based filtering of postings (story 6). Any posting UI (story 7). Paste and `PostingIntake` (story 12). Watch-list or ATS adapters (story 15). Alert-email message ids (story 16). Deleting or re-keying a posting.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Baseline | First collection of Jobicy, 30 jobs | 30 postings, all `DROPPED(STALE)`; baseline recorded | N/A |
| Fresh posting | After baseline, Jobicy job published 3h before runStart | Inserted as `NEW`, one source row | N/A |
| Stale posting | After baseline, Jobicy job published 30h before runStart | Inserted as `DROPPED(STALE)` | N/A |
| UPDATED date | After baseline, unseen Himalayas job with `pubDate` 5 days old | `NEW` (only first_seen counts) | N/A |
| Same source again | Job already stored with the same `(source, external_id)` | Nothing inserted, counted as already seen | N/A |
| Cross-source duplicate | Same company/title/location from Himalayas and Jobicy | One posting with two source rows; stage unchanged | N/A |
| Source down | Himalayas returns 503 | Jobicy still collected; Himalayas reported failed, no baseline recorded | Error in the per-source result |
| Bad job record | One job missing title or id | That job skipped and counted; rest collected | N/A |
| Stale CAS | `advanceStage(id, NEW, SCORED)` when the stage is already `SCORED` | Returns false, nothing changes | N/A |
| Dev trigger | `POST /api/sourcing/collections` under `dev` | 200 with the per-source report; under any other profile the endpoint does not exist (no handler mapped) | N/A |
| Illegal transition | `advanceStage(id, PRELIM_SCORED, NEW)` | Rejected | `IllegalStageTransitionException` |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/platform/http/OutboundHttp.java` -- the only HTTP client: `get(URI, headers)` returns `OutboundResponse` (`statusCode`, `bodyAsString()`). It already refuses assisted sites. Reuse it as is.
- `backend/src/test/java/com/jobhunt/platform/http/FakeOutboundHttp.java` -- in-memory client keyed by exact URI. Reuse it in adapter tests and the IT; add a status/headers overload only if needed.
- `backend/src/main/java/com/jobhunt/platform/Ist.java` -- `ZONE`; use it for `DATE_ONLY` end of day.
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java` -- `searchTerms()` feeds `FetchContext`. Read only.
- `backend/src/main/java/com/jobhunt/sourcing/package-info.java` -- module may depend on `profile` only. The public API goes in the top-level `com.jobhunt.sourcing` package; everything else in sub-packages, which Modulith keeps internal.
- `backend/src/main/java/com/jobhunt/sourcing/checklist/SearchChecklistService.java` -- pattern to copy: `TransactionTemplate`, `DataIntegrityViolationException` on a unique key, and the Clock. Don't change it.
- `backend/src/main/resources/db/migration/V1__sourcing_search_checklist.sql` -- applied in `local`; never edit it. New tables go in `V2__sourcing_postings.sql`.
- `backend/src/test/java/com/jobhunt/sourcing/checklist/SearchChecklistIT.java` -- IT pattern: Testcontainers, a mutable test Clock, and JDBC asserts.
- `backend/src/test/java/com/jobhunt/ArchitectureRulesTest.java` -- `Jsoup.parse(String)` is allowed; `Jsoup.connect` and `parse(URL)` are banned.
- Live captures to trim into fixtures, from 2026-11-03: `<scratchpad>/samples/` holds `him.json` and `him2.json` (`q=java&country=IN&sort=recent`, pages 1 and 2), `him-worldwide.json` (`worldwide=true`), and `jobicy.json` (`tag=java&count=5`; build the `industry=engineering` fixtures by editing it). Don't fetch the live APIs from tests.
- Live API shapes, captured 2026-11-03: Himalayas `locationRestrictions` is an array of **strings** (`["India"]`), although the docs say objects. `sort=recent` orders by creation, not by `pubDate`. Jobicy `industry=engineering` is "Software Engineering"; its geo list has no India slug.

## Tasks & Acceptance

**Execution:**
- [x] `backend/src/main/resources/db/migration/V2__sourcing_postings.sql` -- tables:
  - `sourcing_posting`: the canonical posting fields, normalized company/title/location, `first_seen_at`, `stage`, `drop_reason`, `attempts`, `last_error`, and an index on the normalized key plus `first_seen_at`;
  - `sourcing_posting_source`: the credit row, with `unique(source_name, external_id)`;
  - `sourcing_source_baseline`: `source_key` primary key, `completed_at`.

  -- AD-4, AD-15, AD-17
- [x] `backend/src/main/java/com/jobhunt/sourcing/` (top-level API) -- the public API:
  - `Stage`, `DropReason`, `WorkMode`, `DateSemantic`;
  - `PostingStages`, with `advanceStage`, `drop` and `attachFullDescription`;
  - `IllegalStageTransitionException`;
  - `CollectionReport`, with per-source `fetched`, `inserted`, `eligible`, `alreadySeen`, `duplicates`, `skipped`, `baseline` and `error`;
  - `PostingCollector.collect(Instant runStart)`, for story 5 to call.

  -- what later modules may call
- [x] `backend/src/main/java/com/jobhunt/sourcing/posting/**` -- entities and repositories; the transition table; `Normalization` (lower case, punctuation dropped, whitespace collapsed, company suffixes such as Inc, Ltd, Pvt Ltd and LLC stripped); `Eligibility`; and the collector service, one transaction per source batch. -- the AD-3, AD-4 and AD-17 core
- [x] `backend/src/main/java/com/jobhunt/sourcing/source/**` --
  - `JobSource` (`name()`, `fetch(FetchContext)`), `FetchContext(runStart, searchTerms)`, `FetchBatch(postings, skipped)`, `NormalizedPosting`, `SourceFetchException`;
  - `HtmlText`, which turns HTML into plain text with paragraph breaks, using `Jsoup.parse(String)`;
  - `HimalayasJobSource` and `JobicyJobSource`, both registered as Spring beans.

  -- AD-2
- [x] `backend/src/main/java/com/jobhunt/sourcing/posting/DevCollectionController.java` -- `@Profile("dev")` `POST /api/sourcing/collections`, returning the `CollectionReport` as JSON. `OpenApiSnapshotTest` runs without `dev`, so the endpoint stays out of the committed snapshot. -- human decision
- [x] `backend/src/main/resources/application.yml`, `.env.example`, `docker-compose.yml` -- an optional `HIMALAYAS_API_KEY`; when it's blank, requests go without a key.
- [x] `backend/src/test/resources/sources/{himalayas,jobicy}/*.json` -- fixtures trimmed from the live captures, plus edited copies covering dates, missing fields and a final page.
- [x] Tests:
  - adapter unit tests: field mapping, date semantic, paging stop, dedupe across queries, skipping bad records, the HTTP error mapping;
  - `EligibilityTest`: the 24h edge, `UPDATED`, `DATE_ONLY` in IST;
  - `NormalizationTest`;
  - `StageTransitionsTest`: every allowed transition and a sample of rejected ones;
  - `PostingCollectionIT`: every row of the I/O matrix against Postgres.

**Acceptance Criteria:**
- Given two collections a day apart against fixtures, when the second runs, then only postings new to the store are inserted, and every stored posting has source, URL, company, title, work mode, location and a `first_seen_at`.
- Given the full suite, when it runs, then `ModularityTests` and `ArchitectureRulesTest` pass, with the adapters using only `OutboundHttp`, and no request is made to a real host.

## Design Notes

**Himalayas** (`date_semantic UPDATED`):
- **Queries:** `GET /jobs/api/search?q=<term>&country=IN&sort=recent&page=N`, plus the same with `worldwide=true`, once for each profile search term.
- **Paging:** stop at the first page whose every `pubDate` is older than `runStart - 48h`. `sort=recent` orders by creation, and `pubDate` is never earlier than creation. Stop also on an empty page, or after 5 pages.
- **Mapping:**
  - `guid` → `external_id` and `url`; `applicationLink` → `apply_url` (AD-2);
  - `locationRestrictions` → `location_restrictions`, accepting either strings or `{name}` objects;
  - `pubDate` (Unix seconds) → `posted_at`.
- **Dedupe:** the adapter dedupes `guid`s across queries.
- **Key:** an optional key goes in `Authorization: Bearer`.

**Jobicy** (`PUBLISHED`):
- **Requests:** `GET /api/jobs?count=100&industry=engineering`, following `nextCursor` to the end, with a cap of 10 pages. The whole 7-day Software Engineering feed is taken, because `tag` matches titles only, and `tag=java` returned 2 jobs. Story 6's prefilter drops the off-target ones.
- **Mapping:**
  - `url` → both `url` and `apply_url`, as the terms require;
  - `jobGeo` → `location_restrictions`, except `Anywhere`.

**Both sources:** `work_mode REMOTE`, `location "Remote"`. `salary_text` is built from min, max, currency and period when present. The description is HTML turned into text.

**User-Agent:** `job-hunt-autopilot (personal job search)`. Never the user's email (it's not needed).

**Stages:** `advanceStage` rejects `→ DROPPED`, which must go through `drop`, and `PRELIM_SCORED → NEW`, which happens only via `attachFullDescription`. Each is one `UPDATE … WHERE id = ? AND stage = ?`; an update count of 0 means false.

**Concurrency:** the `(source_name, external_id)` unique key stops same-source double inserts. A race between two cross-source duplicates is left to story 5's Run lock.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS, with all new tests passing.

## Implementation Notes

- **Himalayas worldwide query:** `q=<term>&worldwide=true&sort=recent&page=N`, with `worldwide=true` in place of `country=IN` (the capture's jobs are all unrestricted). The page that triggers the 48h stop is still mapped; only later pages are skipped. Paging also stops when `offset + jobs >= totalCount` (not on a page shorter than `limit`: the live page 1 held 19 of 20 out of 573). Requests are spaced 1s apart (package-private constructor parameter; zero in tests, and the IT overrides the bean); hitting 5 pages without a stop logs a warning, as does Jobicy's 10-page cap.
- **Errors:** any non-2xx, network failure or non-JSON body on any request fails that source's whole fetch (`SourceFetchException`); nothing partial is stored. Skipped records are counted once even when two queries return them.
- **Jobicy:** salary fields are `salaryMin`, `salaryMax`, `salaryCurrency`, `salaryPeriod` (from jobicy.com/jobs-rss-feed, read 2026-11-03; the captures carry none). A job without an ISO-8601-with-offset `pubDate` is skipped, since a PUBLISHED source with no date would otherwise pass on `first_seen_at` alone. `jobGeo` is split on commas.
- **Text** read from source JSON loses C0 control characters other than tab, LF and CR (Postgres rejects U+0000).
- **Dedupe** key: NFKD with combining marks dropped; the normalized location is the location plus its sorted, normalized restrictions (`remote | india`), so differently restricted remote roles stay apart. It matches regardless of source, as AD-17 words it; sources are collected in name order, so Himalayas creates the canonical row when both list a job.
- **Stages:** terminal = `APPLIED`, `DROPPED`, `NEEDS_ATTENTION` (so `DRAFTED -> DROPPED` and `NEW -> APPLIED` are allowed, per the AD-3 "any non-terminal" row). Leaving `DROPPED` clears `drop_reason`; moving to `NEW` (Restore, Retry) also resets `attempts` and `last_error`. `attachFullDescription` only fills a null description.
- **Deferred:** `published_contacts[]` is not on `NormalizedPosting` or in the schema yet; story 4 (the first source that publishes contacts) adds both.

## Spec Change Log

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | verify | 30-day dedupe window never tested | medium | Pre-verified gap: every IT canonical/duplicate pair is at most 1h apart, so removing the window passes | patch: IT cases at 31 days (new posting) and 29 days (credited) |
| 2 | verify | No test of a failure while storing (rollback, no baseline) | medium | Pre-verified gap: both failure ITs fail in `fetch`, before the transaction | patch: IT case that fails mid-batch |
| 3 | verify | `HIMALAYAS_API_KEY` property wiring untested | low | Pre-verified; a misspelt key silently becomes `""`; only cost is the keyless rate limit | defer (as filed) |
| 4 | verify | U+0000 in a text field fails the whole source every run | low | `SourceJson.text` only trims; Postgres `text` rejects NUL; the batch is all-or-nothing, and a baseline that keeps failing is never recorded. Fix is a direct correction | patch |
| 5 | edge | Baseline recorded on an empty first fetch | low | Real at `PostingCollectionService.java:132`; search terms can't be empty (profile validator), and Himalayas paging stops at 48h, so any flood is bounded to recently updated jobs. Fix adds a guard | rejected (low, unlikely, adds guard) |
| 6 | edge | New search term after the Himalayas baseline makes its jobs NEW | low | Real, but bounded by the 48h paging stop, and the same inaccuracy UPDATED semantics already accepts. Fix: per-term baselines | rejected (low, adds design) |
| 7 | edge | Dedupe ignores location restrictions (location is always "Remote") | medium | Both adapters set location "Remote", so a US-only and an India-only remote role with the same company and title (even two Himalayas guids) merge, and the second one's restrictions are lost | patch: include sorted restrictions in the normalized location key |
| 8 | edge | Same source re-seen with a description the stored row lacks | low | Both sources always send descriptions; would need a new branch | rejected (low, unlikely, adds branch) |
| 9 | edge | Concurrent collections hit unique violations | low | The spec's Design Notes leave the race to story 5's Run lock; dev-only today, and a failed source is reported and retryable | rejected (spec accepts; story 5) |
| 10 | edge | Empty `<li>` merges bullets ("- - Item") | low | Confirmed: `tail(li)` hits `requestBreak` while `afterBullet` is true and returns. One-line correction | patch |
| 11 | edge | Inverted salary range when min > max | low | Needs swapped source data; adds a guard | rejected (low, unlikely, adds guard) |
| 12 | edge | Jobicy `pubDate` without an offset is skipped | low | The live API sends an offset (`2026-11-02T04:26:30+00:00`); speculative | rejected (low, unlikely) |
| 13 | edge | Himalayas `pubDate` out of range or in milliseconds | low | The live API sends Unix seconds; speculative change of API | rejected (low, unlikely, adds guard) |
| 14 | edge | Himalayas guid/applicationLink not http(s) | low | Trusted first-party API fields, all https in the captures; React 19 neutralises `javascript:` hrefs | rejected (low, unlikely, adds guard) |
| 15 | edge | Jobicy `url` not http(s) | low | Same as #14 | rejected (low, unlikely, adds guard) |
| 16 | blind | Dedupe key is company + title; duplicate's geo data lost | medium | Same root cause as #7 | patch (with #7) |
| 17 | blind | Baseline on empty fetch; per-source not per-query baselines | low | Same as #5 and #6 | rejected (as #5, #6) |
| 18 | blind | Himalayas: no pacing, one 429 drops the whole source; an extra empty page per query | medium | 15 terms × 2 scopes × about 3 pages is about 90 back-to-back requests, against a documented 60/min keyed limit and an unknown keyless one; the code fetches an empty page even when a page has fewer than `limit` jobs | patch: at least 1s between Himalayas requests, and stop when a page has fewer than `limit` jobs |
| 19 | blind | Paging caps hit silently; Jobicy repeated cursor | low | Cap: real, no log line; adding a warn log is a direct correction. Repeated cursor: only in a test fixture | patch (warn log); cursor part rejected |
| 20 | blind | Retry/Restore → NEW keeps `attempts`/`last_error`; Posting javadoc overclaims | low | `compareAndSetStage` clears only `drop_reason`; a retried posting would hit NEEDS_ATTENTION after one failure once story 5 writes attempts. Fix is part of the same query | patch |
| 21 | blind | PUBLISHED with no date passes on first_seen in `Eligibility` | false | Matches AD-4 and the frozen rule literally (`min(posted_at, first_seen_at)`); Jobicy, the only PUBLISHED source, skips dateless records | rejected (false) |
| 22 | blind | "Failed while storing" path untested | medium | Same as #2 | patch (with #2) |
| 23 | blind | Dedupe boundary and stage-unchanged checks untested | medium | Window: same as #1. Stage unchanged is checked only against a NEW canonical | patch (with #1): also assert a duplicate of a DROPPED(STALE) canonical stays DROPPED |
| 24 | blind | Accents kept in normalization (Nestlé vs Nestle) | low | NFKC composes and `\p{M}` is kept; NFKD plus mark removal is a direct correction | patch |
| 25 | blind | Raw persistence errors in the report | low | Only on a storage failure, shown by the dev endpoint; story 5 owns run-health display | rejected (low, unlikely) |
| 26 | blind | HtmlText `<ol>`/`<pre>`; SalaryText "per per-task" | low | ol/pre: cosmetic, adds branches, rejected. SalaryText: Himalayas documents `fortnightly`, which isn't mapped, so it prints "per fortnightly"; dropping unknown periods and mapping fortnightly is a direct correction | patch (SalaryText); rest rejected |
| 27 | blind | Jobicy offset-less fallback assumed to be UTC | low | No source documents that format; deleting the fallback is a direct deletion, and such records are then skipped | patch (delete fallback) |
