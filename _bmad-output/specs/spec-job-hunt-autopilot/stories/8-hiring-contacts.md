---
title: 'Hiring contacts'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '23ce3f4ceb137b15bf62b34760301e734459eb5d'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Qualifying postings have no one to write to. CAP-4 needs, for every kept posting, the contact the source published or the posting text contains, recorded automatically. When there is none, the user needs LinkedIn People-search links to find a recruiter, a way to enter what they find, or to mark it "not found".

**Approach:** Add a `contacts` step to every Run after scoring (AD-3, AD-20). It claims each `SCORED` posting and records contacts:
- the published contacts first (e.g. Infopark's HR email and phone);
- then emails and phones a deterministic regex finds in the description.

The posting then moves to `CONTACTS_READY`, even with zero contacts. The posting detail gains a Contacts section: the recorded contacts, the People-search links, a form to add a contact, and "Not found". A daily job deletes contact details 90 days after a posting's last contact activity (the user's DPDP decision).

## Boundaries & Constraints

**Always:**
- **The step:**
  - It takes `SCORED` postings (all of them in a full Run, only its own posting ids in a targeted Run). It claims each with `FOR UPDATE SKIP LOCKED` in one transaction per posting, writes contacts to `contacts`' own tables, then advances `SCORED → CONTACTS_READY` by compare-and-set.
  - A failure increments `attempts` and stores `last_error`; the third failure moves the posting to `NEEDS_ATTENTION` (AD-3). Each attempt writes a `pipeline_run_step` row (`CONTACTS`), plus one run-wide summary row.
- **Published contacts:** read through a `sourcing` read API from `sourcing_posting_contact` and copied as origin `PUBLISHED`, with their source name.
- **Extracted contacts** (origin `EXTRACTED`), from the description only:
  - **Emails:** `local@domain.tld`, lower-cased; trailing punctuation stripped.
  - **Phones:** Indian numbers only, either a mobile (`[6-9]` + 9 digits) or a landline with an STD code. Each may carry a `+91`, `91` or `0` prefix, with spaces, hyphens, dots or brackets inside. They are normalized like published phones, and dates, years, salaries, PIN codes and digits inside URLs are not taken.
  - A value already recorded for the posting, in any origin, is not added again.
- **People-search links**, built at read time and never fetched (AD-9). For each kept posting there are two LinkedIn people-search URLs, each with `keywords` set to the company name plus one of:
  - `(recruiter OR "talent acquisition" OR HR)`;
  - `("engineering manager" OR "hiring manager" OR "tech lead")`.
- **User contacts:**
  - The user can add a contact with name, role, profile link, email and/or phone. At least one of these is required. The email must be valid if given, and the profile link must be `https://` if given.
  - The user can edit or delete any contact, including `PUBLISHED` and `EXTRACTED` ones they judge wrong.
  - The user can mark a posting "not found" and undo that. Adding a contact clears "not found".
  - These writes go to `contacts` endpoints, and allowed only on qualifying postings.
- **Morning view:** `inbox` adds to the posting detail its contacts (origin, fields), its People-search links and the "not found" flag, and to list items a contact count and the flag.
- **Display:** phones are plain text, never `tel:` or WhatsApp links, and emails are plain `mailto:`-free text. External links open in a new tab with `noopener noreferrer`.
- **Retention:**
  - Each posting's contact state keeps `last_activity_at`, set whenever a contact is recorded, added, edited or deleted, or "not found" is set.
  - A daily job (gated by the scheduler setting, like Run retention) deletes every `contacts` contact row, and that posting's published contacts in `sourcing`, when its `last_activity_at` is more than 90 days old. "Not found" is kept, and the posting itself is never deleted.
  - Story 9 will add application activity to "last activity".

**Human decisions:**
- **Retention:** 90 days after the last activity (user, 2026-11-04, DPDP).
- Story 8 has no checkpoints (stories.yaml), so this spec runs without a stop (user instruction, 2026-11-04).

**Never:**
- Any request to LinkedIn or another assisted site.
- Scraping LinkedIn profiles.
- Referral candidates or drafts (story 14).
- Email drafts (story 11).
- Contacts for postings that are not qualifying.
- `tel:` or WhatsApp links.
- Sending contacts anywhere.
- Claude calls in this step.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Infopark | `SCORED`, published `EMAIL hr@simelabs.com`, `PHONE 04844874290` | Two `PUBLISHED` contacts; `CONTACTS_READY` | N/A |
| Text contacts | Description "mail careers@acme.in or call +91 98470 12345" | `EXTRACTED` email `careers@acme.in`, phone `+919847012345` | N/A |
| Duplicate | Description repeats the published `HR@Simelabs.com` | Not added again | N/A |
| Not phones | "2026-11-03", "CTC 1200000", "PIN 682030", "https://x.com/job/9847012345" | No phone extracted | N/A |
| None | No published contacts, nothing in text | Zero contacts; `CONTACTS_READY` (success) | N/A |
| Prelim | `PRELIM_SCORED` posting | Not processed by the step; still shows People links and accepts user contacts | N/A |
| User adds | POST name "Anu", role "TA Lead", profile `https://www.linkedin.com/in/anu` | `USER` contact stored; "not found" cleared | 400 on no fields or bad email/link |
| Not found | User marks not found | Flag set; shown in the list | N/A |
| Not qualifying | Add a contact to a `DROPPED` posting | 409 | `ProblemDetail` |
| Failure | Contacts write throws | Attempt counted, stage `SCORED`; third → `NEEDS_ATTENTION` | N/A |
| Retention | `last_activity_at` 91 days ago | Its contacts and published contacts deleted; "not found" kept | N/A |
| Retention keep | 89 days ago | Kept | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/contacts/package-info.java` -- `contacts` may depend on `sourcing`, `profile`. Put the public API at top level (e.g. `PostingContacts` step service used by pipeline, `ContactQueries` read API used by inbox), internals in sub-packages.
- `backend/src/main/java/com/jobhunt/scoring/score/PostingScoringService.java` + `sourcing/PostingClaims.java` (`claimNew`) -- the pattern to copy: claim with `FOR UPDATE SKIP LOCKED` inside the caller's transaction, one `TransactionTemplate` per posting, `PostingStages.advanceStage` / `recordFailure` joining it. Add `sourcing` API: list `SCORED` posting ids (all / among), `claimScored(id)` returning id, company, description, and published contacts; `deletePublishedContacts(postingId)` for retention.
- `backend/src/main/java/com/jobhunt/sourcing/posting/PostingContact.java`, `PostingContactRepository.java` -- the published contacts table (`sourcing_posting_contact`) to read and, for retention, delete.
- `backend/src/main/java/com/jobhunt/sourcing/source/PublishedContact.java` -- `email()`/`phone()` normalization; reuse it (or the same rules) for extracted values so duplicates compare equal.
- `backend/src/main/java/com/jobhunt/sourcing/checklist/LinkedInSearchUrlBuilder.java`, `QueryString.java` -- URL-building style; People links are `https://www.linkedin.com/search/results/people/?keywords=...` built in `contacts`.
- `backend/src/main/java/com/jobhunt/pipeline/run/ScoringStep.java`, `RunExecutor.java`, `Step.java`, `RunStore.java`, `StepResult` -- add `ContactsStep` after scoring (full and targeted Runs), step rows and status folding (failures → `PARTIAL`). Pipeline may depend on `contacts`.
- `backend/src/main/java/com/jobhunt/pipeline/run/RunRetention.java`, `PipelineScheduler.java`, `SchedulerConfig.java` -- how scheduled retention is gated; add the contacts retention job in `contacts` the same way (`@ConditionalOnBooleanProperty("jobhunt.scheduler.enabled")`).
- `backend/src/main/java/com/jobhunt/inbox/postings/*` -- add contacts, links, not-found and counts to responses; `frontend/src/PostingDetail.tsx`, `PostingSummary.tsx` -- Contacts section and form; regenerate OpenAPI + types.
- `backend/src/main/resources/db/migration/` -- new `V8__contacts.sql`: `contacts_contact` (id, posting_id, origin check PUBLISHED/EXTRACTED/USER, source_name, name, role, profile_url, email, phone, created_at, updated_at; at least one of name/role/profile_url/email/phone), `contacts_posting_state` (posting_id pk, not_found_at, last_activity_at); widen `pipeline_run_step.step` with `CONTACTS`. Never edit V1–V7.

## Tasks & Acceptance

**Execution:**
- [x] `V8__contacts.sql`.
- [x] `sourcing` claim/read/delete API for scored postings and published contacts, with tests.
- [x] `contacts/**`: extractor (pure), step service, user-contact service + controller, retention job, read API.
- [x] `pipeline/run/ContactsStep.java` + wiring.
- [x] `inbox` responses; frontend Contacts section; OpenAPI + types.
- [x] Tests: `ContactExtractorTest` covering every extraction matrix row plus more formats; IT for the step (published, extracted, dedupe, none, failure → `NEEDS_ATTENTION`, targeted Run), user endpoints (add/edit/delete/not-found, 400/409), retention 91 vs 89 days, inbox detail shape; existing suites green.
- [x] `README.md`.

**Acceptance Criteria:**
- Given the daily instance, when a Run processes the qualifying Infopark postings, then their HR email and phone show as contacts on the detail page and the postings are `CONTACTS_READY`.
- Given `./mvnw verify` and the frontend build/lint, then all pass and `ApplicationModules.verify()` is green.

## Design Notes

People links are computed, not stored, so changing their wording never needs a migration and they exist for `PRELIM_SCORED` postings too.

Retention deletes the details, not the bookkeeping: "not found" and `last_activity_at` stay so the step never re-extracts contacts for an old posting (it only processes `SCORED`, and these postings are past that stage).

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: no checkpoints for story 8; approved without a stop per the user's 2026-11-04 instruction. Above the 1,600-token guide; kept whole as for earlier stories.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B2, E3, E-claim2 | Published contacts of postings that never reach the contacts step are kept forever | high | Retention reads only `contacts_posting_state`; `ContactRetentionIT` asserts they are kept; breaks the user's 90-day DPDP rule | patch |
| B1 | After retention the description still shows the emails and phones | medium | `sourcing_posting.description` untouched; same PII in plain text | patch |
| B4, E1, E2 | Retention re-selects purged postings daily; delete doesn't re-check the cutoff (wipes a just-added contact); one failing posting stops the rest | medium | Ids read outside the per-posting tx; no purged mark; no per-posting catch | patch |
| B3 | A contact the user deleted comes back after Restore/Retry re-runs the step | medium | Step dedupes only against existing rows; no suppression record | patch |
| B5, E7 | "Not found" can sit next to recorded contacts | low | Step doesn't clear it; backend accepts not-found with contacts | patch |
| B6 | User phone validation accepts "after 5pm" as `5` | medium | 1–15 digits, no shape check | patch |
| B7, E10 | People links use the raw company name (suffixes, unquoted); blank company gives company-less links | low | Direct: quote, strip legal suffixes, no links when blank | patch |
| B8 | Delete has no confirmation | low | Direct `confirm()` | patch |
| B9 | Javadoc misplaced after `@Modifying`; attempts reset uses `default ->` | low | Direct | patch |
| B10, V1, V2 | Untested: NEW→SCORED attempts reset, contacts step throw path, second purge, restore round trip, undo-not-found activity | gap | Pre-verified for V1, V2 | patch |
| B11, E4 | Manual add/edit can duplicate an existing value | low | No key check on user writes; direct | patch |
| B12 | Bare 10-digit IDs ("Job ID 9123456789") taken as mobiles | low | Direct label check before the number | patch |
| B13 | UI doesn't say retention removed contacts | low | Direct with the purged mark | patch |
| B14a | `PostingForContacts` carries unused fields | low | Harmless | reject |
| B14b | README 400 list incomplete | low | Doc fix | patch |
| B14c | `MAX_CANDIDATES` truncation not logged | low | Unreachable at this volume | reject |
| E5 | User add racing the step's dedupe snapshot | low | Single user; step holds the posting for milliseconds | reject |
| E6 | Stage change between the user write's check and its insert | low | Same: single user, rare | reject |
| E8 | Failure step row may name the wrong stage after | low | Direct re-read | patch |
| E9 | "hr@acme.com.Apply" read as `hr@acme.com.apply` | low | Rare; a fix restricts valid uppercase addresses | reject |
| E11 | Detail hides "not found" on a non-qualifying posting | low | Direct | patch |
| E12 | Profile-link input pattern rejects "HTTPS://" | low | Direct: drop the pattern, rely on the backend | patch |
| E-claim1 | `PRELIM_SCORED` postings never get published or extracted contacts | false | Preliminary postings have no description, and published contacts come only from Infopark, whose postings always have one; People links and user contacts still apply | reject |
| V3 | URL mask swallows an email's domain when `/` follows it | low | Reproduced by the reviewer; direct fix | patch |
