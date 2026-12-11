---
title: 'Replies and automatic No response'
type: 'feature'
created: '2026-11-05'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '02f6a5ef0f765f549a105aca50b0c1fa607c61b4'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/application-record.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The tracker records applications but not replies. Applications nobody answers sit at Applied forever. CAP-9 needs three things:
- the user can mark a reply, with its date and who replied;
- a "got reply" view;
- applications with no progress for 21 days move to No response on their own.

**Approach:** In `tracking` (AD-5, AD-22):
- **Reply fields:** a "Mark replied" action that records `reply_received_at` and `replied_by` and moves the status to Replied, plus a "Got reply" filter and view.
- **A daily No-response job:** it uses its own Postgres lock and the platform Clock, and catches up after the laptop sleeps. It appends a `SYSTEM` history row moving each 21-day-stale Applied, Referral requested or Referred application to No response.

## Boundaries & Constraints

**Always:**
- **Mark replied:**
  - **Input:** date (an IST date, not in the future; defaults to today) and who (free text, 1–200 characters, required).
  - **Stored fields:** it sets `reply_received_at` (date) and `replied_by`, and counts as activity on the posting's contacts (`ContactActivity.touch`).
  - **Status:**
    - From Applied, Referral requested, Referred or No response, it appends a `Replied` row (actor `USER`).
    - From Replied, Interviewing or Offer, it only records the reply; the status is unchanged.
    - From Rejected or Withdrawn, it records the reply and the status is unchanged.
  - Marking again overwrites the reply fields; it never appends a second Replied row while the status is already Replied.
  - "Clear reply" removes both fields and appends no history.
- **Got reply:**
  - The tracker gets a "Got reply" filter (`reply=true`): applications with `reply_received_at` set.
  - The nav gets a "Got reply" link (`#/tracker?reply=1`), sorted by reply date, newest first.
  - The application detail shows "Replied <date> by <who>" with Edit and Clear.
- **No-response job:**
  - **Due:** applications not removed whose latest history row is `APPLIED`, `REFERRAL_REQUESTED` or `REFERRED` and is at least 21 days old by the platform Clock.
  - **Write:** for each, in its own transaction, it locks the application row (`FOR UPDATE SKIP LOCKED`) and re-checks the rule. It then appends a `NO_RESPONSE` row (actor `SYSTEM`, note "No progress for 21 days") and sets the current status.
  - **Lock:** the job holds its own session advisory lock, distinct from the pipeline lock, and does nothing when that lock is held.
  - **Schedule:** it runs about 2 minutes after startup, then hourly, so a laptop that slept catches up within an hour of waking.
  - **Gating:** it runs only when `jobhunt.scheduler.enabled` is true.
  - **Logging:** each run logs one line (how many moved); a failure on one application is logged and skipped.
- **The user can still move it on:** No response is terminal for the one-open-per-posting rule, but the user can change it to any status, as today.
- **Retention:** the contact-retention clock (story 9) counts only `USER` history rows and contact edits. A `SYSTEM` No-response row doesn't extend how long contact details are kept.
- **API and display:** reply fields appear in the list (a "Replied" badge with the date) and in the detail. The OpenAPI snapshot and TS types are regenerated.

**Human decisions:**
- Story 13 has no checkpoints (stories.yaml), so this spec runs without a stop (user instruction, 2026-11-04).

**Never:**
- Reading the mailbox to detect replies (story 16 reads alerts only).
- Notifications.
- Moving Replied, Interviewing or Offer automatically.
- Editing or deleting history rows.
- A SYSTEM change from anything other than this job.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Reply to Applied | Applied, mark replied 2026-11-05 by "Anu (TA)" | Status Replied; history Applied → Replied (USER); reply fields set; listed in Got reply | N/A |
| Reply while Interviewing | Interviewing | Reply fields set; status unchanged; no history row | N/A |
| Reply after No response | No response | Status Replied (USER row) | N/A |
| Mark again | Already Replied | Fields overwritten; no new history row | N/A |
| Future date | Tomorrow | 400 | `ProblemDetail` |
| Missing who | Empty | 400 | `ProblemDetail` |
| Clear | Clear reply | Fields null; status unchanged; no history row | N/A |
| 21 days | Applied, latest row 21 days + 1 minute old | No response (SYSTEM row "No progress for 21 days") | N/A |
| 20 days | Applied, 20 days old | Unchanged | N/A |
| Referred | Referred, 22 days | No response | N/A |
| Replied | Replied, 40 days | Unchanged | N/A |
| Removed | Removed, Applied, 30 days | Unchanged | N/A |
| Catch-up | App stopped for 3 days | First run after start moves every due application | N/A |
| Lock held | Another job instance holds the lock | Nothing happens; logged | N/A |
| Retention | Contact entered 80 days ago; SYSTEM No response 5 days ago | Contact cleared at 90 days from the USER activity | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/tracking/user/ApplicationService.java`, `ApplicationsController.java`, `store/ApplicationStore.java`, `store/StatusChange.java`, `store/ApplicationSearch.java` -- add the reply endpoints (`PUT /api/tracking/applications/{id}/reply`, `DELETE …/reply`), the `reply` filter and reply-date ordering, and SYSTEM status changes.
- `backend/src/main/java/com/jobhunt/tracking/StatusActor.java`, `ApplicationStatus.java` -- `SYSTEM` exists; reuse the terminal set.
- `backend/src/main/java/com/jobhunt/tracking/retention/*` -- the scheduler-gated job pattern; copy for the No-response job; change `LAST_CHANGE` in `ApplicationStore` to count only `actor = 'USER'` history rows.
- `backend/src/main/java/com/jobhunt/pipeline/run/PipelineLock.java` -- the advisory-lock pattern (dedicated connection, try-lock); `tracking` can't depend on `pipeline`, so add a small `tracking`-owned lock with its own key (e.g. "jobhunt" + 2).
- `backend/src/main/java/com/jobhunt/contacts/ContactActivity.java` -- touch on reply.
- `backend/src/main/resources/db/migration/` -- new `V14__tracking_replies.sql`: `tracking_application.reply_received_at date null`, `replied_by text null` (both or neither); index for the due query on history if needed. Never edit V1–V13.
- `backend/src/test/java/com/jobhunt/pipeline/run/PipelineRunIT.java` -- scheduled task count under `local` increases by one.
- `frontend/src/Tracker.tsx`, `ApplicationDetail.tsx`, `App.tsx`, `applicationFields.ts` -- Got reply filter and nav link, reply form, badge.

## Tasks & Acceptance

**Execution:**
- [x] `V14__tracking_replies.sql`.
- [x] Reply service + endpoints + filter; retention clock change.
- [x] No-response job with its lock and scheduler.
- [x] Frontend: Mark replied form, badge, Got reply view; OpenAPI + types.
- [x] Tests: IT for every matrix row (settable Clock); the lock-held case; existing suites green.
- [x] `README.md`.

**Acceptance Criteria:**
- Given an application Applied 22 days ago on the daily app, when it starts, then within about two minutes the application shows No response with a SYSTEM history row.
- Given `./mvnw verify` and the frontend build/lint, then all pass.

## Design Notes

Hourly instead of once a day keeps the job simple and still catches up after sleep: each run is idempotent (the rule is re-checked under the row lock), so running more often never moves anything twice.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: no checkpoints for story 13; approved without a stop per the user's 2026-11-04 instruction.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B1 | `replied_by` holds a person's name and is never cleared by remove or the 90-day retention | medium | Only `contact_*` fields cleared; breaks the user's DPDP rule | patch |
| E4 | A reply recorded while Interviewing/Offer doesn't count as activity for the application's contact retention | medium | No USER history row and no contact change; contacts may be purged the day after a reply | patch |
| B2 | Choosing Replied in the status changer leaves the application out of Got reply | medium | Two paths to Replied disagree | patch |
| B3, E2 | No lower bound on the reply date | low | Before `appliedAt` accepted | patch |
| B4, E5 | A blank or partial date silently becomes today | low | Form sends null | patch |
| E6 | Picker's max date stale after IST midnight | low | Direct | patch |
| E3 | `replied_by` length counted in UTF-16 units | low | DB counts code points | patch |
| B5 | Detail page loses the Got reply view | low | Direct | patch |
| B6 | Nav Got reply keeps other filters; "Clear filters" leaves the view | low | Direct | patch |
| B7 | Draft-freeing logic duplicated in the job | low | Drift risk; share a helper | patch |
| B14 | 21-day clock starts at entry, not `appliedAt`, for back-dated manual adds | low | Frozen rule uses the latest history row; document it | patch (docs) |
| B17 | README tracker API line lacks `reply=` | low | Doc fix | patch |
| B12 | Tests hard-code both advisory-lock keys | low | Reference the constants and assert they differ | patch |
| B13 | Scheduled-task test matches on `toString()` | low | Works today; Spring upgrade risk only | reject |
| B15 | V14 indexes don't fit the sorts | low | Tables hold hundreds of rows | reject |
| B16 | Diff omits the OpenAPI snapshot | false | Generated; `OpenApiSnapshotTest` passed | reject |
| E1 | A replied application moved back to Applied can auto-move to No response | low | The user's explicit move restarts waiting; consistent with the rule | reject |
| E7, E8 | Intent says "daily" job and "moves to Replied" | low | Boundaries (hourly; status rules) govern; frozen text | reject |
| B8, V4 | One failing move inside a run untested | gap | Pre-verified | patch |
| B9 | IST date boundary untested | low | Direct test | patch |
| B10, V1 | Draft re-lock on No response → Replied untested | gap | Pre-verified | patch |
| B11 | Downtime test duplicates the 21-day case | low | Rewrite to a case that became due during downtime | patch |
| V2 | Got reply order passes by chance | gap | Pre-verified | patch |
| V3 | Re-check after locking untested | gap | Pre-verified | patch |
| V5 | Reply activity touch untested when status is kept | gap | Pre-verified | patch |
