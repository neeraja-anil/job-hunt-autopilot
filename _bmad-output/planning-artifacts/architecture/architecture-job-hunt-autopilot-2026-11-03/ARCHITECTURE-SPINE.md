---
name: 'job-hunt-autopilot'
type: architecture-spine
purpose: build-substrate
altitude: feature
paradigm: 'modular monolith (Spring Modulith) with ports-and-adapters at external edges; stage-per-record pipeline'
scope: 'Whole Job Hunt Autopilot system: morning pipeline, web app, data, local deployment'
status: final
created: '2026-11-03'
updated: '2026-11-03'
binds: [CAP-1, CAP-2, CAP-3, CAP-4, CAP-5, CAP-6, CAP-7, CAP-8, CAP-9, CAP-11, CAP-12, CAP-14, CAP-15]
sources: []
companions:
  - ../../../specs/spec-job-hunt-autopilot/SPEC.md
  - ../../../specs/spec-job-hunt-autopilot/candidate-profile.md
  - ../../../specs/spec-job-hunt-autopilot/message-templates.md
  - ../../../specs/spec-job-hunt-autopilot/application-record.md
  - ../../research/technical-job-sources-automated-collection-2026-11-03/research.md
---

# Architecture Spine — job-hunt-autopilot

## Design Paradigm

**Modular monolith.** One Spring Boot application, split into Spring Modulith modules. External systems (job sources, mailbox, Claude) sit behind ports with adapters. The morning run is a **stage-per-record pipeline**: each posting stores the step it has reached, and only `pipeline` moves postings between steps.

| Module (`com.jobhunt.<module>`) | Owns |
| --- | --- |
| `platform` *(shared)* | `LlmPort` (Claude), `MailboxPort` (IMAP), the only outbound HTTP client, `Clock` |
| `profile` | `candidate-profile.yaml`: facts, keywords, exclusions, locations, pay floor, thresholds |
| `sourcing` | Posting and its sources, `JobSource` / `PostingIntake` ports and adapters, dedupe, eligibility, watch list, search-link checklist |
| `scoring` | Rule prefilter, Claude scores, qualify-or-drop decision |
| `contacts` | Hiring contacts, referral candidates and their sent state, LinkedIn People links |
| `drafting` | Email and referral drafts, grounding checks, Gmail compose URLs |
| `resumes` | Immutable ResumeVersion store |
| `tracking` | Application, StatusHistory, manual add/remove, 21-day job |
| `pipeline` | Scheduler, due-check, Runs (full and targeted), step log |
| `inbox` | Query-only views composed across modules (morning view, run health) |

```mermaid
graph TD
  pipeline --> sourcing
  pipeline --> scoring
  pipeline --> contacts
  pipeline --> drafting
  scoring --> sourcing
  scoring --> profile
  contacts --> sourcing
  contacts --> profile
  drafting --> sourcing
  drafting --> contacts
  drafting --> profile
  sourcing --> profile
  tracking --> sourcing
  tracking --> drafting
  tracking --> contacts
  tracking --> resumes
  inbox --> sourcing
  inbox --> scoring
  inbox --> contacts
  inbox --> drafting
  inbox --> tracking
  inbox --> pipeline
```

Arrows mean "may depend on". Every module may also use `platform`, which isn't drawn. Nothing depends on `inbox`.

## Invariants & Rules

### AD-1 — Module boundaries are enforced [ADOPTED]

- **Binds:** all
- **Prevents:** modules reaching into each other's internals, and back doors around the platform ports.
- **Rule:**
  - A module may use another only through that module's top-level API package, only along the drawn arrows. `platform` is a Modulith shared module.
  - Listening to another module's event counts as a dependency and must follow the arrows.
  - `ApplicationModules.verify()` and ArchUnit rules run in the build. Outside `platform`, these are banned: `java.net.http`, `RestClient` and `WebClient` builders, `Jsoup.connect`, `Instant.now()`, `Clock.systemUTC()` and `jakarta.mail`. SMTP `Transport` is banned everywhere.

### AD-2 — Every job source is an adapter behind one of two ports [ADOPTED]

- **Binds:** CAP-1, CAP-11, CAP-12, CAP-14
- **Prevents:** each source inventing its own field set or date meaning, and lost alert-email progress.
- **Rule:**
  - **Scheduled sources** implement `JobSource.fetch(FetchContext) → FetchBatch`. The context carries the run start and, for ATS adapters, the watch-list boards. The batch carries postings plus the message ids or cursor that were consumed.
  - **Pushed postings** (manual paste) arrive through `PostingIntake`.
  - Both produce `NormalizedPosting`: `source_name`, `external_id`, `url`, `apply_url`, `company`, `title`, `work_mode {REMOTE, HYBRID, ONSITE, UNKNOWN}`, `location`, `location_restrictions[]`, `posted_at?`, `date_semantic {PUBLISHED, UPDATED, DATE_ONLY}`, `description?` (null means preliminary only), `salary_text?`, `published_contacts[]`.
  - Adapters never touch the database. The `sourcing` service persists a batch's postings **and** its consumed message ids in one transaction.
  - Alert postings are credited to the originating site (LinkedIn, Naukri…), with that site's job URL. Himalayas `apply_url` is its `applicationLink`.

### AD-3 — The posting stage machine, driven only by the pipeline [ADOPTED]

- **Binds:** CAP-1, CAP-2, CAP-3, CAP-4, CAP-5
- **Prevents:** stuck postings, two triggers paying for Claude twice, and steps disagreeing on what a stage means.
- **Rule:** `sourcing.advanceStage(postingId, expectedFrom, to)` is a compare-and-set, and it accepts only these transitions:

  | From | To | When |
  | --- | --- | --- |
  | `NEW` | `SCORED` / `PRELIM_SCORED` | Scored and qualifies. `SCORED` if the posting has a full description, `PRELIM_SCORED` if not |
  | `PRELIM_SCORED` | `NEW` | Only via `sourcing.attachFullDescription` (a paste, or a watch-list merge) |
  | `SCORED` | `CONTACTS_READY` | Contacts recorded and links built. Zero contacts still counts as success |
  | `CONTACTS_READY` | `DRAFTED` | Email draft passed AD-11 |
  | any non-terminal | `DROPPED(reason)` / `APPLIED` / `NEEDS_ATTENTION` | Per AD-16 / AD-5 / after 3 failed attempts |
  | `DROPPED`, `NEEDS_ATTENTION` | `NEW` | User Restore or Retry |

  - Only `pipeline` Runs (AD-13) trigger stage work. Events are for notification only.
  - A step claims each posting (`FOR UPDATE SKIP LOCKED`) before any paid call. It writes its output to its own table, then advances the stage. Each posting is handled in its own transaction.
  - A failure increments `attempts` and stores `last_error`, leaving the stage unchanged.

### AD-4 — 24h eligibility is decided once, at insert [ADOPTED]

- **Binds:** CAP-1
- **Prevents:** old jobs passing as fresh, and retried postings expiring partway through.
- **Rule:**
  - `sourcing` sets `first_seen_at` on insert and never changes it. Eligibility is judged at insert, against the Run start, using `min(posted_at, first_seen_at)`:
    - For `UPDATED` sources, only `first_seen_at` counts.
    - `DATE_ONLY` dates are read as the end of that day in IST.
  - An ineligible posting is still inserted, as `DROPPED(STALE)`, so dedupe still works.
  - The first sync of a new source or watch-list company is a baseline: every posting it returns is `STALE`.
  - Once a posting is eligible it stays eligible. Paste and Restore are exempt.

### AD-5 — Posting and Application have one owner each [ADOPTED]

- **Binds:** CAP-5, CAP-7, CAP-9, CAP-15
- **Prevents:** pipeline re-runs changing tracking, two writers of one status, and blank rows for manual applications.
- **Rule:**
  - **Ownership:**
    - Only `sourcing` writes Posting and posting sources.
    - Scores, contacts and drafts live in tables owned by `scoring`, `contacts` and `drafting`, keyed by `posting_id`.
    - Only `tracking` writes Application and StatusHistory.
  - **Application data:**
    - An Application snapshots `company`, `title`, `job_url`, `work_mode` and `location`. Its `posting_id` and `resume_hash` are both nullable.
    - Manual add links to an existing posting via `sourcing.findByDedupeKey` and never creates postings.
  - **One per posting:** at most one non-terminal Application per posting, enforced by a partial unique index. Creating one calls `sourcing.markApplied(postingId)`.
  - **Status changes:**
    - Statuses: `Applied`, `Referral requested`, `Referred`, `Replied`, `Interviewing`, `Offer`, `Rejected`, `Withdrawn`, `No response`.
    - Every change appends a StatusHistory row (actor `USER` or `SYSTEM`), and those rows are never edited.
    - The only automatic change is `No response`. It is set when the latest status is `Applied`, `Referral requested` or `Referred` and is at least 21 days old.
  - **Removal** is a soft delete (`removed_at`).

### AD-6 — Resume versions never change [ADOPTED]

- **Binds:** CAP-8
- **Prevents:** a past application ending up pointing at an edited resume.
- **Rule:** An uploaded PDF is stored once, in a local volume, under its SHA-256 hash. `ResumeVersion` and `Application.resume_hash` reference that hash. There is no update or delete operation for a stored file.

### AD-7 — The app has no code path that sends email [ADOPTED]

- **Binds:** CAP-5, CAP-8
- **Prevents:** unapproved sending, duplicate Applied records, and drafts tied to a stale recipient or resume.
- **Rule:**
  - Sending happens only through a Gmail compose URL that the user opens, attaches the resume to, and sends. Enforced by AD-1's ban on `Transport`.
  - The single entry point is `POST /api/tracking/applications/from-draft {draftId, resumeHash}`:
    - It is idempotent per draft: a second click returns the existing Application.
    - It returns the compose URL, which `drafting` builds from the **current** contact, so the recipient is never baked into the draft.
    - The resume is picked in the UI at click time, defaulting to the latest, and offered for download next to the button.
  - Compose is disabled until the posting has a contact email.
  - Bodies longer than 1,800 characters fall back to copy-to-clipboard.
  - "Undo applied" appends a status row.

### AD-8 — The mailbox is read-only and limited to job alerts [ADOPTED]

- **Binds:** CAP-14
- **Prevents:** wide or destructive access to the user's mailbox.
- **Rule:**
  - `MailboxPort` opens only the Gmail label `JobAlerts`, in IMAP `READ_ONLY` mode, and accepts mail only from an allowlist of sender domains.
  - It authenticates with an app password taken from the environment. This needs a personal Google account with 2-Step Verification, and doesn't work for work or school accounts, Advanced Protection, or security-key-only 2-Step Verification.
  - Processed messages are tracked by `Message-ID` (AD-2).

### AD-9 — No automated requests to assisted-only sites [ADOPTED]

- **Binds:** CAP-1, CAP-4, CAP-6
- **Prevents:** account bans and breaking site terms.
- **Rule:**
  - The `platform` HTTP client (the only one allowed, per AD-1) refuses these domains and their subdomains: linkedin.com, lnkd.in, licdn.com, naukri.com, any indeed.* domain, wellfound.com, cutshort.io, instahyre.com, foundit.in, hirist.tech, technopark.in.
  - Matching is by registrable-domain suffix, and the check runs on every redirect hop.
  - Links to these sites are only generated as text for the user to open.

### AD-10 — Claude is reached through one port, after the rules have run [ADOPTED]

- **Binds:** CAP-2, CAP-5, CAP-6, CAP-11
- **Prevents:** scattered model calls, unbounded cost, and drafts based on thin data.
- **Rule:**
  - All Claude calls go through `LlmPort`, with model and effort set per use in config:
    - scoring: `claude-haiku-5-5`
    - drafting: `claude-opus-5-5`
    - extraction: `claude-opus-5-5`
  - Responses use structured outputs.
  - The deterministic profile exclusions run before any scoring call. A preliminary score uses only title, company and location. Drafts are only made for `SCORED` postings.
  - A per-Run cap on LLM calls stops the LLM steps when it's reached, and marks the Run `PARTIAL`.

### AD-11 — Drafts are templates filled with grounded facts [ADOPTED]

- **Binds:** CAP-5, CAP-6
- **Prevents:** made-up claims, and broken message-template rules.
- **Rule:**
  - **What Claude returns:** `drafting` renders the trusted templates (copied from message-templates.md, owned by `drafting`). Claude returns only a structured result: up to two `{fact_id, requirement_text, bridge_sentence}` match points, plus `first_name` and the location line. The code then inserts each fact's canonical text.
  - **What gets rejected:** a draft is rejected if it cites an unknown `fact_id`, or if a bridge sentence contains a number or a profile skill word that isn't in the fact it cites.
  - **Message rules:**
    - The referral note must be 199 characters or fewer after filling. To fit, shorten the placeholders, and never cut a word in half.
    - Every draft includes the availability phrase.
    - No draft mentions salary or CTC.
  - **Storage:** the draft stores an immutable `generated_body`, a nullable user-owned `edited_body`, and the `profile_version` it was made with. Compose uses `edited_body` if present, otherwise `generated_body`.

### AD-12 — The candidate profile is one source of truth

- **Binds:** CAP-1, CAP-2, CAP-11
- **Prevents:** the prefilter, scoring and search links reading different rules.
- **Rule:**
  - `candidate-profile.yaml` is versioned and loaded only by `profile`. To change a setting, edit the file and restart.
  - Schema:
    - `facts[{id, text}]`
    - `search_terms[]`
    - `exclude.company[]` (Example Tech)
    - `exclude.title_terms[]`: matched on whole words, case-insensitive. It never contains "senior".
    - `exclude.semantic[]`: QA/SDET, JavaScript-only, Python-only and similar. These go to Claude as hard disqualifiers in the full score.
    - `experience_years {min: 2, max: 6}`: judged by Claude in the full score.
    - `pay_floor_lpa: 7`: drop only when the stated *maximum* pay is below it ("5–8 LPA" is kept, "4–6 LPA" is dropped). Absent or unparseable pay means keep.
    - `locations {remote: any (reject restrictions that exclude India), onsite_hybrid: [Kochi, Bangalore, Kerala]}`
    - `thresholds {prelim: 40, full: 60}`

### AD-13 — One deployable, local only [ADOPTED]

- **Binds:** CAP-3, all
- **Prevents:** a split deployment, an exposed or forgeable local API, and a run that finishes late.
- **Rule:**
  - **Deployment:** the Vite build is served as Spring Boot static resources. Docker Compose runs `app` plus `postgres`, bound to `127.0.0.1`, with no login.
  - **Request checks:** the Host header must be `localhost` or `127.0.0.1`. Requests other than GET with a foreign `Origin` are rejected. No CORS.
  - **Scheduling:**
    - Cron starts at 05:30 in `Asia/Kolkata`.
    - Every 15 minutes, a due-check starts a Run if there has been no successful Run since 05:00 IST that day.
    - A Run must finish in under 60 minutes at the expected volume.
  - **Runs:** there are two kinds, full and targeted (`posting_ids`, which skips collection). They share one database lock, and a targeted Run queues behind an active one. Paste, attach-description, Retry and Restore all start targeted Runs.
  - **Profiles:**
    - `local` is the daily instance.
    - `dev` uses a separate database, with the scheduler and mailbox off.

### AD-14 — The frontend's API types are generated

- **Binds:** CAP-7, CAP-9, CAP-11, CAP-12, CAP-15
- **Prevents:** Java DTOs and TypeScript types drifting apart.
- **Rule:** The backend publishes an OpenAPI document with springdoc. Frontend API types are generated from it and never hand-written. REST paths follow `/api/<module>/…`.

### AD-15 — Every source of a posting is credited [ADOPTED]

- **Binds:** CAP-1
- **Prevents:** breaking source terms, and losing credits when duplicates merge.
- **Rule:** Each source of a posting is a `sourcing_posting_source` row (`source_name`, `source_url`, `external_id`, `posted_at`). Every UI view that lists postings renders one credit link per row.

### AD-16 — Scoring alone decides what qualifies

- **Binds:** CAP-2
- **Prevents:** several modules applying thresholds, or dropping postings for different reasons.
- **Rule:**
  - Only `scoring` turns a score into a decision, in the same transaction that writes the score, using `thresholds.prelim` or `thresholds.full`.
  - `SCORED` means qualified, and later steps never re-check the score.
  - `DROPPED` is written only through `sourcing.drop(postingId, expectedFrom, reason)`. The reasons are `EXCLUDED`, `BELOW_THRESHOLD`, `STALE` and `USER_DISMISSED`.
  - Dropped postings keep their score, which feeds a "below threshold, last 7 days" view.

### AD-17 — The first record of a job is permanent

- **Binds:** CAP-1, CAP-11, CAP-12
- **Prevents:** orphaned scores, drafts and applications, wrong first-seen times, and lost credits.
- **Rule:**
  - The first Posting row inserted is canonical, and it is never deleted or re-keyed.
  - A duplicate is added as a `sourcing_posting_source` row. Duplicates are matched on normalized `(company, title, location)` against postings first seen in the last 30 days, and `(source_name, external_id)` is unique.
  - A duplicate that carries a full description, when the canonical row has none, calls `attachFullDescription`. Any other duplicate leaves the stage unchanged.
  - Pasting a job whose canonical row is `DROPPED` reports "seen earlier (reason)" and offers Restore.
  - A pasted job's `external_id` is the SHA-256 of its normalized URL, or of its normalized text when there's no URL.

### AD-18 — Cross-module screens are read through `inbox`

- **Binds:** CAP-1, CAP-2, CAP-3, CAP-7
- **Prevents:** three different list endpoints, each with its own filters and credit rendering.
- **Rule:** Screens that combine data from several modules (the morning view, run health, the posting detail) are read through `inbox`. It is query-only, writes nothing, and nothing depends on it. All writes go to the owning module's API.

### AD-19 — The watch list has one writer and a fixed shape

- **Binds:** CAP-12
- **Prevents:** guessed board slugs, several modules adding companies, and adapters querying the database.
- **Rule:**
  - The watch list is a `sourcing` table: `company`, `normalized_company`, `ats_type`, `board_token`.
  - A company joins automatically only when a posting's apply URL or URL host is a known ATS board (Greenhouse, Lever, Ashby or Workable). A board guessed from the company name is only proposed, for the user to confirm. Excluded companies are never added.
  - All writes go through `/api/sourcing/watchlist`. Adapters receive their boards in `FetchContext`.
  - A new entry's first fetch is a baseline (AD-4).

### AD-20 — Contacts and referrals

- **Binds:** CAP-4, CAP-6
- **Prevents:** stuck contact steps, two writers of referral state, and phone outreach.
- **Rule:**
  - The `contacts` step records contacts from `published_contacts` first (for example Infopark HR details), then from a deterministic regex over the description.
  - Finding no contact is a successful outcome. It shows as "not found", and the user can enter a contact later.
  - Phone numbers are stored but never rendered as `tel:` or WhatsApp links.
  - Referral candidates and their sent state are owned by `contacts`. Referral drafts are generated on demand when the user picks a candidate; they are not a pipeline stage.

### AD-21 — The search-link checklist is generated once a day

- **Binds:** CAP-1
- **Prevents:** links regenerated on every view, and "opened" ticks that vanish or reset unpredictably.
- **Rule:**
  - `sourcing` keeps one checklist per IST date, created on the first view of that date from the profile as it then stands.
  - "Opened" ticks are saved on the server through the `sourcing` API.
  - Links are built by one URL builder per site (24h, work-mode and location parameters), and each builder has unit tests.

### AD-22 — Run health is visible

- **Binds:** CAP-3
- **Prevents:** silent failures, such as a source returning nothing after its page layout changes.
- **Rule:**
  - A Run stores:
    - status (`SUCCESS`, `PARTIAL` or `FAILED`)
    - postings fetched, new and eligible, per source
    - LLM calls and tokens
    - errors
  - `pipeline_run_step` logs every step attempt.
  - The home view shows the last Run, and flags any source with zero results on two Runs in a row.
  - Runs are kept for 90 days.
  - `tracking`'s 21-day job uses its own lock and the platform clock, and catches up the same way.

## Consistency Conventions

| Concern | Convention |
| --- | --- |
| Naming | Packages `com.jobhunt.<module>`. Tables prefixed by owning module (`sourcing_posting`, `tracking_application`). Events named `<Entity><PastVerb>Event` and used for notification only |
| Ids | `UUID` primary keys. Cross-module references use the id only, with no JPA relationships across modules |
| Time | `timestamptz` in the database and `Instant` in Java, from the platform `Clock`. Stored in UTC, displayed in IST |
| Enums | Stored as text: Posting stages (AD-3), drop reasons (AD-16), Application statuses (AD-5) |
| Errors | HTTP errors use RFC 9457 `ProblemDetail`. A failed step increments `attempts` and stores `last_error` (AD-3) |
| Logging | SLF4J. One line per step attempt: run id, posting id, stage before and after, outcome |
| Config & secrets | `application.yml` for settings. Secrets (`ANTHROPIC_API_KEY`, IMAP app password, Postgres password) only in `.env`, with permissions `chmod 600`. `.env.example` holds names only |
| Migrations | Flyway, one folder, files named `V<n>__<module>_<desc>.sql`. A module only migrates its own tables |
| Tests | Testcontainers Postgres. In-memory fakes for `LlmPort`, `MailboxPort` and the HTTP client, so tests make no real network calls. The CAP-2 golden-set eval against real Claude runs manually |

## Stack

| Name | Version |
| --- | --- |
| Java (LTS) | 25 |
| Spring Boot | 4.1.2 |
| Spring Modulith | 2.1.2 (let start.spring.io's Boot 4.1 BOM choose it) |
| PostgreSQL | 18.6 |
| Anthropic Java SDK (`com.anthropic:anthropic-java`) | 3.2.0 |
| Claude model: scoring | `claude-haiku-5-5` |
| Claude model: drafting | `claude-opus-5-5` (with server-side refusal fallback) |
| Claude model: extraction | `claude-opus-5-5` (default, not yet chosen by the user) |
| React | 19.x (confirm with `npm view react version`) |
| TypeScript | ~7.0 (current create-vite `react-ts` template) |
| Vite (`react-ts` template) | ^8.3 |
| springdoc-openapi | 3.2.0 (Boot 4 line; not in the Boot BOM, so pin it explicitly) |
| Flyway, Jakarta Mail (IMAP) | Spring Boot 4.1.2 BOM managed |
| jsoup, ArchUnit, Testcontainers | Not in the Boot BOM. Pin the latest release at scaffold (unverified) |
| Docker Compose | v2 |

Starters: Spring Initializr for the backend (select Java 25 explicitly, since the default is 17), and `npm create vite@latest -- --template react-ts` for the frontend (it ships oxlint, not ESLint). Check that the OpenAPI type generator works with TypeScript 7 at scaffold.

## Structural Seed

```mermaid
graph LR
  user((You)) -->|browser, localhost| app
  subgraph laptop[Laptop: Docker Compose]
    app[Spring Boot app + React build]
    db[(PostgreSQL 18)]
    vol[(resume files volume)]
  end
  app --> db
  app --> vol
  app -->|HTTPS, API key| claude[Claude API: Haiku scoring, Opus drafting]
  app -->|IMAP READ_ONLY, JobAlerts label| gmail[Gmail]
  app -->|public JSON/HTML| sources[Infopark, Greenhouse, Lever, Ashby, Workable, Himalayas, Jobicy]
  user -->|opens links by hand| assisted[LinkedIn, Naukri, other assisted sites]
  user -->|Open in Gmail, attach, Send| gmail
```

```mermaid
stateDiagram-v2
  [*] --> NEW
  NEW --> SCORED: full description, qualifies
  NEW --> PRELIM_SCORED: no description, qualifies
  PRELIM_SCORED --> NEW: attachFullDescription
  SCORED --> CONTACTS_READY
  CONTACTS_READY --> DRAFTED
  NEW --> DROPPED
  PRELIM_SCORED --> DROPPED
  SCORED --> DROPPED
  DROPPED --> NEW: Restore
  NEEDS_ATTENTION --> NEW: Retry
  DRAFTED --> APPLIED
  CONTACTS_READY --> APPLIED
  SCORED --> APPLIED
  PRELIM_SCORED --> APPLIED
```

Any non-terminal stage can also move to `NEEDS_ATTENTION` after 3 failed attempts.

```mermaid
erDiagram
  POSTING ||--|{ POSTING_SOURCE : "credited to"
  POSTING ||--o{ SCORE : "has"
  POSTING ||--o{ CONTACT : "has"
  POSTING ||--o{ REFERRAL_CANDIDATE : "has"
  POSTING ||--o{ DRAFT : "has"
  POSTING |o--o| APPLICATION : "at most one open"
  APPLICATION ||--|{ STATUS_HISTORY : "records"
  RESUME_VERSION |o--o{ APPLICATION : "sent with"
  WATCHLIST_COMPANY ||--o{ POSTING : "matches"
  RUN ||--o{ RUN_STEP : "logs"
  CHECKLIST_DAY ||--|{ SEARCH_LINK : "contains"
```

```text
job-hunt-autopilot/
  backend/                      # Spring Boot (Maven)
    src/main/java/com/jobhunt/
      platform/ profile/ sourcing/ scoring/ contacts/ drafting/ resumes/ tracking/ pipeline/ inbox/
    src/main/resources/db/migration/
  frontend/                     # Vite react-ts; build copied into backend static resources
  config/candidate-profile.yaml  # git-ignored; copied from candidate-profile.example.yaml
  config/templates/              # message templates (drafting); *.txt git-ignored, *.example.txt shipped
  docker-compose.yml
  .env.example
```

## Capability → Architecture Map

| Capability | Lives in | Governed by |
| --- | --- | --- |
| CAP-1 collect, normalize, dedupe, eligibility, search links | `sourcing` | AD-2, AD-3, AD-4, AD-9, AD-15, AD-17, AD-21 |
| CAP-2 prefilter + score + qualify | `scoring` | AD-10, AD-12, AD-16 |
| CAP-3 morning run, due-check, health | `pipeline`, `inbox` | AD-3, AD-13, AD-22 |
| CAP-4 hiring contacts | `contacts` | AD-9, AD-20 |
| CAP-5 email draft + Gmail compose | `drafting`, `tracking` | AD-7, AD-10, AD-11 |
| CAP-6 referral links + on-demand drafts | `contacts`, `drafting` | AD-9, AD-11, AD-20 |
| CAP-7 tracker, search, history | `tracking`, `inbox` | AD-5, AD-14, AD-18 |
| CAP-8 immutable resumes | `resumes` | AD-6, AD-7 |
| CAP-9 replies, status | `tracking` | AD-5 |
| CAP-11 paste a posting / attach description | `sourcing` (`PostingIntake`), targeted Run | AD-2, AD-3, AD-13, AD-17 |
| CAP-12 watch list | `sourcing` | AD-19, AD-4 |
| CAP-14 job-alert emails | `sourcing` alert adapter via `MailboxPort` | AD-2, AD-8 |
| CAP-15 manual add/remove | `tracking` | AD-5 |

## Open Questions

- **Laptop availability:** CAP-3 holds only if the laptop is awake, with Docker running, between 05:30 and 08:00. Otherwise the due-check runs as soon as it wakes. A cloud server (see Deferred) removes the risk.

## Deferred

- **Gmail OAuth (`gmail.readonly`).** This is the real least-privilege option. Deferred because of Google's 7-day re-login for apps in testing mode. `MailboxPort` keeps it a one-class swap.
- **Cloud server deployment.** Would add login, HTTPS and a guaranteed 05:30 run (revisit AD-13).
- **Adzuna adapter.** Waits on a 5-minute India check after signing up for a key.
- **Technopark, HN "Who is hiring", RemoteOK adapters.** Low value or unverified terms.
- **Contact-data retention policy (DPDP).** Revisit before storing contacts beyond about 6 months.
- **Backups:** `pg_dump` plus a copy of the resume volume. Revisit after the first 10 applications.
- **UI layout and screens.** Belongs to `bmad-ux`, if wanted.
- **Story-level test detail.** Beyond the conventions above.
- **Browser extension for capturing postings.** A spec non-goal for v1.
