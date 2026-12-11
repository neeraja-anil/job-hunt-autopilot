# Adversarial Review — ARCHITECTURE-SPINE (job-hunt-autopilot)

- **Reviewed:** `../ARCHITECTURE-SPINE.md` (draft, 2026-11-03). No other document was read.
- **Lens:** For each hole, two units one level down (epics or stories built by different developers or agents). Each unit obeys every AD as written, and the two still build incompatibly.
- **Verdict:** The spine is solid on module ownership of *tables* and on the AD-3 compare-and-set. It leaves the *state machine*, *merge semantics*, *read composition* and *cross-module triggers* undefined, and the dependency graph contradicts AD-9 and the shared clock. Expect at least three incompatible pairs in the first sprint unless the critical and high rules below are added.

Severity scale: **critical** means data loss, a stuck pipeline, or double-paid Claude calls on the main path. **high** means the two units will not integrate without rework. **medium** means visible inconsistency or a rework risk. **low** means a polish gap.

---

## Critical

### C1. Who moves a posting from PRELIM_SCORED to SCORED, and where the full job description comes from

- **Units:** *Sourcing: alert-email adapter* vs *Scoring: full score step*. A third unit, *Sourcing: manual paste*, makes it worse.
- **How they diverge while obeying the ADs:**
  - AD-10 says alert-email postings get only a PRELIMINARY score, and a FULL score requires the full job description. No AD says who obtains that description, or when.
  - Scoring dev: selects `PRELIM_SCORED` postings that have a non-null `description_full` and full-scores them. Postings without one stay `PRELIM_SCORED` forever. That is legal under AD-3, because the step simply never fires.
  - Sourcing dev: an "enrich" step fetches the alert's job URL through the platform HTTP client. When the URL is LinkedIn or Naukri, which is most alert mail, AD-9 refuses the request and the posting stays stuck. A second sourcing dev instead treats a manual paste of the same job as a *new* posting (AD-3 merge on the company/title/location key), so it is unclear whether the paste upgrades the old row.
  - A fourth reading: scoring sends **every** posting through `NEW → PRELIM_SCORED → SCORED`, paying for two Claude calls on full-JD sources too. Another dev sends full-JD sources `NEW → SCORED` directly. Both are legal: AD-3 lists the stages but defines no transitions.
- **Proposed rule (new AD, "Stage transition table"):** Publish the legal transitions as the only inputs `advanceStage` accepts, and reject everything else:
  - `NEW → SCORED` when `has_full_description`. `NEW → PRELIM_SCORED` otherwise. Each is one Claude call.
  - `PRELIM_SCORED → NEW` happens only through `sourcing.attachFullDescription(postingId, text, source)`, called by the manual-paste merge (see C2) or by an allowed-domain enrich adapter. The full score then follows the normal `NEW → SCORED` path, and the scoring table keeps both rows, `kind = PRELIM | FULL`.
  - A PRELIM posting above threshold is surfaced in the UI as "needs full JD — paste it". Nothing else moves it.
  - `* → DROPPED` follows C3.

### C2. Merging a duplicate posting is undefined (rows, stage, provenance, downstream keys)

- **Units:** *Sourcing: dedupe/merge* vs *Sourcing: manual paste (CAP-11)*, with *Tracking* and *Scoring* as victims.
- **How they diverge while obeying the ADs:**
  - AD-3 says only "duplicates across sources merge on a normalized (company, title, location) key". Dev A merges into the **oldest** row and discards the newcomer. Dev B keeps the row from the **richest** source (full JD wins) and re-points the other.
  - AD-4 says `first_seen_at` never changes. Dev B's surviving row then has the wrong `first_seen_at` for the 24h rule, or Dev B "fixes" it and breaks AD-4.
  - AD-15 says every Posting stores *one* `source_name` and `source_url`. After a merge, one credit is lost, which breaks the very terms AD-15 exists to honor.
  - Scores, contacts and drafts are keyed by `posting_id` in other modules (AD-5). Under Dev B, the loser's rows become orphans. An Application's `posting_id` (tracking) can point at a row that no longer exists, and sourcing cannot fix that because only tracking writes Application.
  - Pasting a job that is already `DROPPED` or `DRAFTED`: one dev resurrects it to `NEW`, another ignores the paste silently. Both comply.
  - `(source, external_id)` uniqueness is undefined for manual paste, which has no external id. One dev uses a URL hash, another a text hash, another a random UUID that makes every paste unique.
- **Proposed rule (tighten AD-3):**
  - The first-inserted Posting row is canonical and is never deleted or re-keyed. Duplicates never become Posting rows. They become `sourcing_posting_source(posting_id, source_name, source_url, external_id, seen_at)` rows, and AD-15 renders every row as a credit.
  - `first_seen_at` is the canonical row's insert time. `posted_at` takes the minimum across sources.
  - A duplicate that carries a full description, when the canonical row has none, calls `attachFullDescription` (C1). Any other duplicate changes no stage. A paste of a `DROPPED` posting returns "already seen (dropped: reason)" and changes nothing unless the user explicitly chooses Restore (C3).
  - Manual paste uses `external_id = sha256(normalized URL)`, or `sha256(normalized text)` when there is no URL.
  - Because canonical ids never change, downstream `posting_id` keys stay valid.

### C3. Who decides DROPPED, and where the score threshold is applied

- **Units:** *Scoring: prefilter + score* vs *Contacts: find contacts step*, with *Pipeline* and *UI dismiss* as additional writers.
- **How they diverge while obeying the ADs:**
  - AD-12 puts the threshold in the profile. No AD says who applies it.
  - Scoring dev: below threshold means `advanceStage(SCORED_FROM, DROPPED)`, and only above-threshold postings reach `SCORED`.
  - Contacts dev: assumes every `SCORED` posting is a candidate and filters by score. It cannot, because there is **no `contacts → scoring` arrow**. So it either asks the pipeline to pass a list or processes everything, which means contact lookups for junk postings.
  - Pipeline dev: applies the threshold itself (it has `pipeline → scoring`) and only invokes contacts for qualifying ids, leaving below-threshold postings in `SCORED` forever.
  - Other legal writers of `DROPPED`: the prefilter exclusion (scoring), 24h ineligibility (sourcing or pipeline, see H4), the duplicate-merge loser (sourcing, if C2 is not fixed), and a user "dismiss" button (whose API? Posting belongs to sourcing). The `expectedFrom` value for DROPPED is ambiguous because it can come from any stage, and there is no reason field, so the UI cannot explain a drop.
  - PRELIM and FULL may need different thresholds. One dev reuses the same number, another hard-codes a margin.
- **Proposed rule (new AD, "Scoring owns qualification"):**
  - Only `scoring` turns a score into a qualify-or-drop decision, using `profile.thresholds.prelim` and `profile.thresholds.full`. It drops below-threshold postings in the same transaction that writes the score.
  - `SCORED` therefore *means* "qualified", and downstream steps never re-check scores.
  - `DROPPED` carries a `drop_reason` enum (`EXCLUDED`, `BELOW_THRESHOLD`, `STALE`, `USER_DISMISSED`) and is written only by `sourcing.drop(postingId, expectedFrom, reason)`.
  - Users dismiss and restore through `/api/sourcing/postings/{id}/dismiss|restore`. Restore returns the posting to `NEW` and clears it for re-scoring.

---

## High

### H1. The dependency graph contradicts AD-9 and the platform clock

- **Units:** *Contacts: hiring-contact lookup* vs *Tracking: 21-day No-response job*, measured against AD-1's verify test.
- **How they diverge while obeying the ADs:**
  - AD-9 says all outbound HTTP goes through the platform client. Contacts needs HTTP to fetch team or career pages, and possibly `LlmPort` for extraction, but the graph has **no `contacts → platform` arrow**.
  - The contacts dev either adds a private `HttpClient`, which complies with AD-1 but bypasses the AD-9 blocklist, or calls platform and fails `verify()`.
  - The tracking 21-day job needs the shared clock (platform), but there is **no `tracking → platform` arrow**. That dev uses `Instant.now()` directly, so tests cannot freeze time and the job disagrees with the pipeline's clock.
  - `resumes` and `profile` have no platform arrow either, which leaves the clock unavailable for upload timestamps.
- **Proposed rule:** Declare `platform` a Modulith **shared module** that every module may depend on, and state that `java.net.http`, `RestClient.create()` and `Instant.now()`/`Clock.systemUTC()` are banned outside platform. Enforce the ban with an ArchUnit rule next to `verify()`.

### H2. Events vs stage polling: two triggering mechanisms, so drafting runs twice

- **Units:** *Drafting: draft generation* vs *Pipeline: stage orchestration*.
- **How they diverge while obeying the ADs:**
  - AD-1 allows use "through published events". The naming convention even gives `PostingScoredEvent` as its example. Drafting dev adds `@ApplicationModuleListener` on `PostingContactedEvent` and drafts immediately. Pipeline dev runs the drafting step by selecting `CONTACTED` postings.
  - Both paths call Claude before either reaches `advanceStage`. The compare-and-set only prevents the *second stage write*, not the second paid call, which defeats AD-3's own "Prevents".
  - AD-1 also never says whether a listener must follow the arrows. If contacts listens to a scoring event, is that a `contacts → scoring` dependency? Modulith treats it as one, so the developers will disagree.
- **Proposed rule (tighten AD-3):**
  - Pipeline steps are the **only** trigger for stage work. Domain events are for notification only: UI refresh, logging, tracking projections.
  - A step must take a per-posting claim before its external call, for example `SELECT … FOR UPDATE SKIP LOCKED` or a `claimed_by_run` column, so a concurrent manual retry cannot pay twice.
  - Event consumption counts as a dependency and must follow the arrows.

### H3. On-demand processing (manual paste, manual retry) has no legal trigger path

- **Units:** *Sourcing: manual paste (CAP-11)* vs *Pipeline: Run/lock (AD-13)*.
- **How they diverge while obeying the ADs:**
  - The user pastes a job and expects a score now. Sourcing cannot call scoring (no arrow) and cannot call pipeline ("nothing depends on pipeline").
  - Dev A: the paste waits for 07:00 tomorrow. Dev B: the frontend calls `POST /api/pipeline/runs` to start a full Run, which re-polls every source on each paste and blocks on the AD-13 lock while the morning run is active.
  - Dev C: pipeline exposes `POST /api/pipeline/postings/{id}/process` and runs stages for one posting outside any Run record. That breaks "one Run at a time" and the Run ↔ Posting log.
  - AD-3 also mentions a "manual retry" that no module owns.
- **Proposed rule:** `pipeline` owns two entry points, a full Run and a targeted Run (`posting_ids`, skipping sourcing collection). Both are Run rows under the same DB lock. A targeted Run requested during an active Run is queued, not rejected. Manual paste and manual retry are UI calls to `/api/pipeline/runs` with a `posting_ids` body.

### H4. The 24h eligibility rule vs the retry rule: who filters, and when

- **Units:** *Sourcing: ingest/dedupe (AD-4)* vs *Scoring step (AD-3 retry)*.
- **How they diverge while obeying the ADs:**
  - AD-4 defines eligibility but not who applies it, or what happens to ineligible postings.
  - Sourcing dev: does not insert postings older than 24h. Dedupe then misses them, and the same stale job is re-fetched and re-rejected every day. It also never gets a `first_seen_at`, so AD-4's "first seen" is never set.
  - Scoring dev: inserts everything and selects `NEW` filtered by eligibility. Ineligible rows sit in `NEW` forever, and "a failure is retried on the next run" (AD-3) collides with AD-4, because a posting that failed scoring yesterday is now more than 24h old.
  - Whether the window applies to manual paste and watch-list postings is also undefined. A user who pastes a 3-day-old job would be silently ignored by one implementation and processed by the other.
- **Proposed rule (tighten AD-4):**
  - Sourcing always inserts. It evaluates eligibility once, at insert, against the run start passed in by pipeline, and drops ineligible postings immediately with `STALE`.
  - Once a posting passes, it stays eligible. A retry never re-checks it.
  - Manual paste and explicit Restore are exempt.

### H5. Open in Gmail: who picks the resume, and how the click reaches tracking

- **Units:** *Drafting: Gmail compose link* vs *Tracking: Applied on click (AD-7)*.
- **How they diverge while obeying the ADs:**
  - Drafting dev: picks "latest ResumeVersion" at draft time (it has `drafting → resumes`) and bakes the hash into the draft row.
  - Tracking dev: picks "latest ResumeVersion" when the click arrives (it has `tracking → resumes`). If the user uploaded a new resume between the two, the Application records a hash that differs from the one the draft was written against.
  - Neither covers the user choosing a resume, which is the reason CAP-8 versions exist.
  - Click plumbing: Dev A uses a frontend `onClick` that fires `POST /api/tracking/...` and then opens the `href`. Blocked or failed fetches lose the record, and middle-click skips it. Dev B uses a backend `GET /api/tracking/compose/{draftId}` that records the click and replies with a 302 to Gmail. Tracking can build the URL because it has `tracking → drafting`. These are incompatible frontends.
  - Clicking twice creates two `Applied` Applications under one implementation and none under the other.
- **Proposed rule (tighten AD-7):**
  - The resume is chosen in the UI at click time from `/api/resumes`, defaulting to the latest.
  - The single entry point is `POST /api/tracking/applications/from-draft {draftId, resumeHash}`. It is idempotent per `(draftId)`: a second click returns the existing Application. It returns the compose URL, which `drafting` builds and `tracking` relays, and the frontend then opens that URL.
  - Drafting never stores a resume hash.

### H6. Tracking manual add vs the Posting it may or may not correspond to

- **Units:** *Tracking: manual add (CAP-15)* vs *Sourcing: manual paste (CAP-11)* and *Drafting: Open in Gmail*.
- **How they diverge while obeying the ADs:**
  - `Application.posting_id` is nullable (AD-5), so an Application must display company and role from somewhere.
  - Dev A: denormalizes `company` and `title` onto Application. Dev B: joins to Posting through the sourcing API for display, which shows blanks for manual adds.
  - Dev C, wanting a posting link, calls sourcing's paste API from manual add (`tracking → sourcing` exists). That creates a `NEW` Posting, which the pipeline then scores, contacts and drafts, spending money on a job already applied for.
  - A manual add for a job that already has an `Applied` Application from Open in Gmail creates a second Application, because no rule ties at most one active Application to a posting.
  - Matching a manual add to an existing Posting requires the company/title/location normalization that sourcing owns. Tracking reimplements it differently.
- **Proposed rule:**
  - Application always stores its own `company`, `title` and `job_url` snapshot, plus a nullable `posting_id`.
  - `sourcing` exposes `findByDedupeKey(company, title, location)`, and tracking links when a match is found and never creates Postings.
  - At most one non-terminal Application per `posting_id`, enforced by a partial unique index.
  - Creating an Application for a posting calls `sourcing.drop(id, any, APPLIED_MANUALLY)` or a dedicated terminal flag, so the pipeline stops working on it. That needs `APPLIED` added to C3's reason enum.

### H7. Alert-email adapter: who records processed Message-IDs, given adapters can't write

- **Units:** *Sourcing: alert-email adapter (AD-2, AD-8)* vs *Sourcing: persistence/dedupe service*.
- **How they diverge while obeying the ADs:**
  - AD-8 says processed messages are tracked by Message-ID in the database. AD-2 says adapters never write to the database.
  - Adapter dev: `JobSource.fetch()` returns `List<NormalizedPosting>` and drops the Message-ID. Service dev has nothing to record, so every message is re-parsed daily, and re-scored if the merge key drifts. Alternatively, the adapter dev keeps an in-memory set, which complies with the letter of AD-2 and is lost on restart.
  - Partial failure: one email yields 5 postings, 3 persist, then a crash. Whether the message counts as processed is undefined.
  - Manual paste is listed as a `JobSource` adapter, but it is push-based (a user submits text) while the others are pull-based. A pull-shaped port forces a fake `fetch()` that the morning loop calls for nothing, and a push-shaped port breaks the scheduled sources.
- **Proposed rule (tighten AD-2):**
  - The port is `JobSource.fetch(FetchContext) : FetchBatch`. A batch contains postings plus an opaque `cursor`, a list of acknowledged message ids, and an `ack` token.
  - The sourcing service persists the postings and the batch's acks in **one transaction**, so a message is marked processed only when all its postings are stored.
  - Manual paste is not a scheduled `JobSource`. It is a `PostingIntake` port that shares `NormalizedPosting` and the same persist/dedupe service.

### H8. Watch list shape and ownership

- **Units:** *Sourcing: watch list (CAP-12)* vs *Sourcing: Greenhouse/Lever/Ashby/Workable adapters*, with *Contacts* and *Tracking* wanting to add companies.
- **How they diverge while obeying the ADs:**
  - Watch-list dev stores `company_name`. ATS adapter devs need `(ats_type, board_token)`, for example the Greenhouse slug. One adds a separate `ats_board` config in YAML, which the profile might own instead (AD-12 lists no watch list, so does it live in the profile or the database?). Another guesses slugs from names.
  - The ER diagram shows `WATCHLIST_COMPANY yields POSTING`, which implies `posting.watchlist_company_id`. Nobody says whether the adapter sets it (via `NormalizedPosting`) or the service sets it by name match, or whether an Infopark posting from a watched company is linked.
  - "Add to watch list" buttons will appear on postings, contacts and applications. Tracking can call sourcing, but contacts adding through `contacts → sourcing` creates a second writer path with different validation.
  - Adapters may not write, but nothing says whether they may *read* the watch list repository or must receive the list as input.
- **Proposed rule:**
  - The watch list is a sourcing DB table, not profile YAML, with the shape `(id, company_name, normalized_company, ats_type?, board_token?, careers_url?)`.
  - The only write API is `/api/sourcing/watchlist`, called by the frontend only. Other modules never add companies, and the UI calls sourcing directly.
  - Adapters receive their board list in `FetchContext` (H7) and never query.
  - The service links any posting whose `normalized_company` matches a watch-list row, whatever its source.

---

## Medium

### M1. Read composition for posting lists

- **Units:** *UI: morning digest (postings + score + contacts + draft)* vs *Sourcing: postings API (AD-14, AD-15)*.
- **Divergence:** `/api/sourcing/postings` cannot include scores, because sourcing cannot depend on scoring. One dev builds `/api/scoring/postings` that wraps sourcing (legal through `scoring → sourcing`). Another builds the digest in `drafting`, which reaches the most modules. A third has the frontend fan out N+1 calls. The result is three list endpoints with different filters, and AD-15's credit link implemented three times.
- **Proposed rule:** Name one read-model owner for cross-module views. Either add a `digest` (query-only) module allowed to depend on everything except tracking and pipeline, or assign the view to the frontend with batch-by-ids endpoints (`?ids=`) on each module. Pick one.

### M2. Search-link checklist: who generates it, who records "opened"

- **Units:** *Sourcing: search-link checklist* vs *Frontend checklist screen* (and *Pipeline*, if generation runs per Run).
- **Divergence:** One dev regenerates links on every GET from profile keywords, with no persistence, and the frontend keeps ticks in `localStorage`. Another persists a per-day checklist generated by the morning Run and records ticks via `POST /api/sourcing/checklist/{itemId}/opened`. The reset boundary (calendar day IST, per Run, or never) differs, and catch-up runs (AD-13) generate a second checklist for the same day.
- **Proposed rule:** `sourcing` persists one checklist per IST date, created lazily on the first GET of that date from the then-current profile version. Ticks are server-side (`opened_at`), written only through `POST /api/sourcing/checklist/items/{id}/opened`. Runs never touch it.

### M3. Contacts step with zero results, and draft cardinality

- **Units:** *Contacts step* vs *Drafting step*.
- **Divergence:** Contacts dev leaves the posting at `SCORED` when no contact is found (failure semantics, retried daily forever). Another advances to `CONTACTED` with only LinkedIn People links. If the drafting dev assumes a `to` address exists, it either crashes or drafts with an empty `to`. Draft cardinality is also open: one email draft per posting, or per contact, plus one referral draft per candidate? The draft table key differs (`posting_id` vs `(posting_id, contact_id, kind)`).
- **Proposed rule:** "No contact found" is a *successful* contacts outcome and advances the stage. The draft table key is `(posting_id, kind, contact_id NULLABLE)`. An email draft without an address is stored with `to = null`, and the UI asks for the address before Open in Gmail.

### M4. User-edited drafts vs the AD-11 grounding check

- **Units:** *Drafting: grounding check (AD-11)* vs *Drafting: user edit endpoint (AD-5)*.
- **Divergence:** AD-11 says drafting "only stores drafts that pass". A user edit carries no fact ids, so the grounding dev rejects every edit, while the edit dev bypasses the check, which breaks the AD's literal wording. Regenerating after a profile change creates a new draft or overwrites one: this is also undefined.
- **Proposed rule:** AD-11 applies to model-generated text only. Store `generated_body` (immutable, with fact ids) and `edited_body` (nullable, user-owned) separately. The compose link uses `edited_body ?? generated_body`. Regenerate appends a new draft version.

### M5. Run ↔ Posting link is written by a non-owner

- **Units:** *Pipeline: Run records* vs *Sourcing: Posting owner (AD-5)*.
- **Divergence:** The ER diagram shows `RUN ||--o{ POSTING`. Pipeline dev wants `posting.run_id`, but only sourcing writes Posting, so sourcing must either accept a run id on every `advanceStage` or ignore the link. A posting is touched by several Runs (retries), so a single FK is wrong anyway. Another dev builds `pipeline_run_step(run_id, posting_id, from, to, outcome)` instead.
- **Proposed rule:** Pipeline owns `pipeline_run_step`, one row per step attempt. `Posting` has no run FK. Drop the RUN–POSTING edge from the ER diagram, or relabel it to point at the step log.

### M6. Profile version vs stored scores and drafts

- **Units:** *Scoring* vs *Drafting* (AD-12 "versioned" profile).
- **Divergence:** When the profile changes (new keyword, new fact `F7`, a fact removed), one scoring dev re-scores everything and pays again, while another never re-scores. A drafting dev's grounding check validates old drafts against the *current* fact list, so drafts citing a removed fact suddenly look invalid.
- **Proposed rule:** Every score and draft row stores `profile_version`. Grounding is checked against the version used at generation. Re-scoring happens only on an explicit user action, through a targeted Run (H3).

---

## Low

### L1. Two schedulers, one lock

- **Units:** *Pipeline scheduler (AD-13)* vs *Tracking 21-day job (AD-5)*.
- **Divergence:** Pipeline cannot call tracking ("nothing depends on tracking"), so tracking runs its own `@Scheduled`. Whether it takes the AD-13 Run lock, catches up after the laptop was asleep, and uses which clock (see H1) are all undefined.
- **Proposed rule:** The tracking job runs under its own named lock, uses the platform clock, catches up with the same "last success older than 20h" rule, and logs a `JobRun` row.

### L2. Basis for the 21-day "No response" job

- **Units:** *Tracking: 21-day job* vs *Tracking: status edit UI*.
- **Divergence:** One dev measures 21 days from the `Applied` row's timestamp, another from the latest StatusHistory row. A manual note or status touch either resets the timer or doesn't.
- **Proposed rule:** The job fires when the latest StatusHistory row is `Applied` and is at least 21 days old by the platform clock. Any later status row suppresses it.

### L3. Application without a resume

- **Units:** *Tracking: manual add* vs *AD-6/AD-7 resume hash*.
- **Divergence:** AD-7 requires a resume hash for Applied from a click. For manual add, one dev makes the hash required, forcing an upload, and another leaves it nullable.
- **Proposed rule:** `Application.resume_hash` is nullable. It is required only on the from-draft path (H5).

---

## Summary of proposed spine changes

1. Add a **stage transition table** AD (C1, C3) with `drop_reason` and the `attachFullDescription` path.
2. Tighten **AD-3 merge**: canonical row is permanent, a `posting_source` table holds per-source rows, and the paste-merge semantics are defined (C2).
3. Add a **"scoring owns qualification"** rule (C3).
4. Make **platform a shared module** and ban raw HTTP and clock use (H1).
5. **Pipeline steps are the only stage trigger**, with per-posting claims before paid calls (H2), and add **targeted Runs** (H3).
6. Tighten **AD-4**: evaluated once at insert, STALE drop, exemptions (H4).
7. Tighten **AD-7**: resume chosen at click, one idempotent tracking endpoint (H5). Add a manual-add snapshot and the one-active-Application constraint (H6).
8. Reshape the **`JobSource` port** to batch plus acks, and split out `PostingIntake` (H7). Define the **watch list shape and single writer** (H8).
9. Pick a **read-model owner** for cross-module views (M1). Close the medium and low items at story level, citing these rules.
