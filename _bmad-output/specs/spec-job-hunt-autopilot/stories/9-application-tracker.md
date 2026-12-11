---
title: 'Application tracker with manual add/remove'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '9c28775855cd2fda609f77d551891d3d23744a25'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/application-record.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The user applies to jobs, but nothing records it. CAP-7 and CAP-15 need every application, whether found by the app or made elsewhere, in one tracker. It must show its status and full history, be searchable and filterable, and support removing an application by hand.

**Approach:** Build the `tracking` module (AD-5, application-record.md):
- `Application`, which snapshots the job details, and an append-only `StatusHistory`.
- Manual add, linked to a matching posting when there is one.
- "Mark as applied" from a posting's detail page.
- Status changes, and soft delete.
- A tracker screen with text search and filters.

Linking an application to a posting moves the posting to `APPLIED` through `sourcing`.

## Boundaries & Constraints

**Always:**
- **Ownership:** only `tracking` writes `tracking_application` and `tracking_status_history`. Only `sourcing` writes postings: an application linked to a posting calls a `sourcing` API that moves it from its current non-terminal stage to `APPLIED` by compare-and-set (AD-3). A posting that is already terminal is not changed, and the application is still created.
- **Application fields** (application-record.md):
  - company, role title, job link, work mode (REMOTE/HYBRID/ONSITE/UNKNOWN), location;
  - nullable `posting_id`, `applied_at`, channel (EMAIL/PORTAL/BOTH), nullable `resume_hash` (story 10 fills it);
  - hiring contact name, role, email, phone, or "not found";
  - current status, `created_at`, `removed_at`.
- **Statuses:** Applied, Referral requested, Referred, Replied, Interviewing, Offer, Rejected, Withdrawn, No response. Rejected, Withdrawn and No response are terminal. The user may set any status other than the current one, including moving on from No response.
- **History:** every status change appends a `tracking_status_history` row (status, actor `USER` or `SYSTEM`, time from the platform Clock). Rows are never updated or deleted; the database enforces that with a trigger. Creation writes the first row.
- **One open application per posting:** at most one non-terminal, non-removed application per posting, enforced by a partial unique index. A second one answers 409.
- **Manual add (CAP-15):**
  - Company, role and status are required; link, work mode, location, applied date (defaults to today IST), channel (defaults to PORTAL) and contact fields are optional.
  - When `posting_id` isn't given, it links to a posting found through `sourcing.findByDedupeKey` (normalized company, title, location, first seen in the last 30 days). The posting is never created.
- **Mark as applied:** the posting detail offers "Mark as applied" on qualifying postings. It creates an application prefilled from the posting (company, title, job link = the posting's apply URL, work mode, location) and from its first contact (`contacts` read API), with channel PORTAL. The posting detail then shows "Applied <date> · <status>" with a link to the application.
- **Remove:** soft delete sets `removed_at`. A removed application is hidden from every view and its unique slot is freed. The linked posting stays `APPLIED`.
- **Tracker screen (`#/tracker`):**
  - A list, newest applied first, with text search over company, role, location and contact name, case-insensitive.
  - Filters: status (multi), company, work mode, and "has contact email".
  - Each row opens the detail page: all fields, the status history (newest first, with actor), a status changer, edit of the non-status fields, and Remove with confirmation.
- **Retention (DPDP, 90 days):**
  - Creating an application or changing its status counts as activity on its posting's contacts (a `contacts` API refreshes `last_activity_at`).
  - A daily tracking job, gated by the scheduler setting, clears an application's contact name, role, email and phone when its latest history row is more than 90 days old, and records `contact_removed_at`. The detail then shows "Contact details removed after 90 days". All other fields are kept.
- **API and display:** writes go to `tracking` endpoints. Errors are RFC 9457, with 400 for validation, 404 for unknown or removed applications, and 409 for a second open application. Phones are never `tel:` links. The OpenAPI snapshot and TS types are regenerated.

**Human decisions:**
- **Retention:** 90 days (user, 2026-11-04).
- Story 9 has no checkpoints (stories.yaml), so this spec runs without a stop (user instruction, 2026-11-04).

**Never:**
- Resume upload or choice (story 10).
- Drafts or Open in Gmail (story 11).
- Replies, the "got reply" view, and the 21-day No-response job (story 13).
- Referral fields and the referral-state filter (story 14).
- Editing or deleting history rows.
- Hard-deleting applications.
- Creating postings.
- Any outbound request.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Manual, no match | Company "Acme", role "Java Dev", status Applied | Application, `posting_id` null, one history row (Applied, USER) | N/A |
| Manual, matches | Same company/title/location as a `SCORED` posting seen 3 days ago | Linked; posting → `APPLIED` | N/A |
| Mark as applied | From `CONTACTS_READY` posting with contact `hr@x.com` | Application prefilled with posting fields and `hr@x.com`; posting `APPLIED` | N/A |
| Second open | Another application for the same posting while the first is Interviewing | 409 | `ProblemDetail` |
| After terminal | First application Rejected; new one for same posting | Allowed | N/A |
| Status change | Applied → Interviewing | Current status Interviewing; history has both rows | N/A |
| Same status | Interviewing → Interviewing | 400 | `ProblemDetail` |
| History immutable | SQL `update tracking_status_history …` | Rejected by trigger | DB error |
| Remove | Remove an application | Hidden from list and detail (404); slot freed | N/A |
| Search | "acme" | Matches company "ACME Corp" | N/A |
| Filter | status Interviewing + has contact email | Only those | N/A |
| Missing fields | No company | 400 | `ProblemDetail` |
| Retention | Latest history 91 days ago | Contact fields cleared, `contact_removed_at` set | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/tracking/package-info.java` -- allowed deps `sourcing`, `drafting`, `contacts`, `resumes`. Public API at top level (e.g. `Applications` for drafting's later "from-draft" path and inbox reads), internals in sub-packages.
- `backend/src/main/java/com/jobhunt/sourcing/` -- add `findByDedupeKey(company, title, location)` (reuse `Normalization` and the 30-day window the collection service uses: `PostingCollectionService.canonicalFor`) and `markApplied(postingId)` (CAS from the current non-terminal stage to `APPLIED`; AD-3 allows any non-terminal → APPLIED). Expose apply URL, work mode, location through the existing `PostingQueries.find`.
- `backend/src/main/java/com/jobhunt/contacts/ContactQueries.java` -- read the posting's contacts for prefill; add a small public `touch(postingId)` that refreshes `last_activity_at` (create the state row if missing).
- `backend/src/main/java/com/jobhunt/contacts/retention/*`, `pipeline/run/RunRetention.java` -- scheduler-gated daily job pattern to copy for tracking retention.
- `backend/src/main/java/com/jobhunt/inbox/postings/*` -- the posting detail gains `application` ({id, appliedAt, status}) when one exists (inbox reads a tracking public query); `frontend/src/PostingDetail.tsx` adds "Mark as applied" and the applied line.
- `frontend/src/App.tsx` (hash routes and nav), `PostingList.tsx`, `Contacts.tsx`, `format.ts`, `index.css` -- patterns for a new `Tracker.tsx` (list + filters + add form) and `ApplicationDetail.tsx` (`#/tracker/<id>`).
- `backend/src/main/resources/db/migration/` -- new `V10__tracking_applications.sql`: `tracking_application` (checks on status, channel, work mode; `removed_at`, `contact_removed_at`), partial unique index `on (posting_id) where posting_id is not null and removed_at is null and status not in ('REJECTED','WITHDRAWN','NO_RESPONSE')`, `tracking_status_history` with an `on delete cascade`-free FK and a trigger raising on `UPDATE` or `DELETE`. Enums stored as text in UPPER_SNAKE (`REFERRAL_REQUESTED`, …); the UI shows the readable labels. Never edit V1–V9.

## Tasks & Acceptance

**Execution:**
- [x] `V10__tracking_applications.sql`.
- [x] `sourcing` `findByDedupeKey` + `markApplied`; `contacts` `touch`; tests.
- [x] `tracking/**`: entities/repos, application service (create/manual/mark-applied, status change, edit, remove), query service (search/filters), controller, retention job.
- [x] `inbox` posting detail `application`; frontend tracker list, detail, add form, posting-detail button and line; nav link; OpenAPI + types.
- [x] Tests: IT for every matrix row through HTTP; unit tests for search/filter building and status rules; the trigger; retention 91/89 days; existing suites green.
- [x] `README.md`.

**Acceptance Criteria:**
- Given the daily app, when the user clicks "Mark as applied" on a qualifying posting, then it appears in the tracker with the posting's details and contact, the posting leaves Today, and its history shows Applied.
- Given `./mvnw verify` and the frontend build/lint, then all pass and `ApplicationModules.verify()` is green.

## Design Notes

The application snapshots the job instead of reading it through the posting so manual applications (no posting) and linked ones look the same, and later posting changes (redaction, credits) never alter what the user applied to (AD-5).

The history trigger makes "never edited" a database fact, not a convention: a future bug or a hand-run SQL fix can't rewrite what happened.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: no checkpoints for story 9; approved without a stop per the user's 2026-11-04 instruction. Above the 1,600-token guide; kept whole as for earlier stories.
- `applied_at` is a `date` (the IST calendar day the user applied, which the manual form asks for), not a `timestamptz`; history rows carry the exact time.
- The `contacts` write is a new public `ContactActivity.touch` rather than a method on `ContactQueries`, so the read API `inbox` uses stays read-only.
- The store uses `JdbcClient` (as `contacts` does) rather than JPA entities. History rows get an identity `seq` so two changes at the same instant still read newest first.
- `tracking_application.posting_id` references `sourcing_posting` (as `contacts_contact` does), so test truncates of `sourcing_posting` now include the tracking tables.
- Mark as applied is `POST /api/tracking/postings/{postingId}/applications`; it answers 409 unless the posting is qualifying. A manual add links an auto-matched posting only when it is qualifying with a free slot, otherwise it is added unlinked; 409 stays for an explicit `postingId`. Prefilled values are kept to the tracker's limits (an over-long link, or an invalid email or phone, is dropped rather than cut).
- The posting detail's `application` is the open one, else the latest; it is absent (not `null`) when there is none, following `RunHealth.lastRun`, so the generated type is optional.
- Retention counts from the later of the latest history row and `contact_updated_at` (set when the contact fields are created or changed), so a contact re-entered by an edit is kept 90 days. Removing an application clears its contact fields at once.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B1, E2, V-o | A contact typed in by an edit is wiped by the next purge when the last status change is over 90 days old | medium | Retention keys only on the latest history row; edits write none | patch |
| B2 | Manual add silently auto-links and is refused when that posting's slot is taken | medium | 409 for a link the user never chose; re-posted jobs can't be recorded | patch |
| B3 | "Mark as applied again" branch on the posting page is unreachable | low | First application makes the posting `APPLIED`, never qualifying again | patch |
| B4, E3 | Server accepts Mark as applied on any stage | medium | Only the UI checks qualifying | patch |
| B5 | Terminal status set repeated in four places | low | Drift risk; a test tying them to the enum is direct | patch |
| B6, E5 | Prefilled values can exceed edit limits, making later edits fail | low | Copied without `ApplicationInput` limits | patch |
| B7 | Removing an application keeps its contact details | medium | DPDP: hidden PII kept up to 90 days; clear them on remove | patch |
| B8, V1, V2 | Untested: open-vs-terminal choice on the posting page, work-mode filter over HTTP, edit after purge, markApplied on non-qualifying, retention failure path | gap | V1, V2 pre-verified | patch (with fixes) |
| B9 | Absent `workMode` in an edit resets to UNKNOWN while other absent fields keep | low | Inconsistent partial update; direct | patch |
| B10, E6 | `TRUNCATE` bypasses the append-only trigger | low | Tests rely on truncate; soften the README claim | patch (docs) |
| B11, B13 | Channel Javadoc wrong; form comment overstates "Not found" | low | Doc fixes | patch |
| B12 | Tracker list has no cap | low | Direct cap of 500 with a note | patch |
| B14 | Review diff omits the OpenAPI snapshot | false | Generated artifact; `OpenApiSnapshotTest` passed | reject |
| E1 | `status=` empty value gives 500 | low | Direct null filter | patch |
| E4 | Application linked to a `DROPPED` posting, then Restore re-scores it into Today | low | Needs Restore to see tracking (pipeline can't); rare once Mark as applied requires qualifying | reject |
| V3 | Frontend tracker behaviour untested | gap | Pre-verified; no frontend harness (deferred in story 7) | defer |
