---
reviews: ../ARCHITECTURE-SPINE.md
reviewer: independent rubric review
date: 2026-11-03
inputs:
  - ../ARCHITECTURE-SPINE.md
  - ../.memlog.md
  - ../../../../specs/spec-job-hunt-autopilot/SPEC.md (superseded where the spec .memlog.md is newer)
  - ../../../../specs/spec-job-hunt-autopilot/.memlog.md (lines 127-134 treated as current)
  - application-record.md, candidate-profile.md, message-templates.md, stack.md
  - ../../../research/technical-job-sources-automated-collection-2026-11-03/research.md
---

# Rubric review: job-hunt-autopilot architecture spine

## Verdict

**Not ready for epics yet. It needs one more pass.** The paradigm, module split, single-writer ownership, no-send-by-construction and assisted-site denylist are sound, and most ADs can be enforced. Five problems remain. The run is timed to *start* at 07:00 IST, but the spec says it must be *finished* by then. The stage machine has no place for the human steps (entering a contact, pasting a JD, picking referrers). The tracker's search and filters need data owned by modules that `tracking` is not allowed to depend on. The dedupe and NormalizedPosting contract contradicts itself (single `source_url` vs merged multi-source postings). Several quiet spec requirements never landed: Infopark HR contact extraction, the semantics of the 7 LPA pay floor and the exclusions, Senior titles being allowed, the referral note limit, search-link checklist ticks, and watch-list growth.

## Checklist assessment

| Check | Result | Notes |
| --- | --- | --- |
| Fixes the real divergence points for epics/stories, misses none | **Partial** | Missing: human-in-the-loop stage handling (F2), the cross-module tracker read model (F3), posting contract and merge (F4), PRELIM→FULL transition (F6), filter semantics (F7), orchestration style (F13), on-demand processing (F12) |
| Every AD Rule is enforceable and prevents its stated divergence | **Partial** | AD-11 does not stop invented facts (F5). AD-4 does not stop "updated" dates from passing as fresh (F9). AD-10 claims to prevent "unbounded cost" but has no cap (F10). AD-7/AD-8 claim "no send permission" while the app password can send (F15). AD-9 has no enforcement for clients that bypass the shared client (F16). AD-13 schedules the wrong time (F1) |
| Nothing under Deferred lets two units diverge | **Pass** | The deferred items are isolated behind ports or are non-structural. One note: the backup deferral should also cover the resume volume, because losing it breaks CAP-8 (F27) |
| Covers every live capability | **Partial** | All 13 live CAPs are mapped. CAP-4 (Infopark and posting-text extraction, "not found"), CAP-7 (filters), CAP-11 (same-day processing) and CAP-12 (growth) are mapped but under-specified |
| Every dimension the altitude owns is decided, deferred, or an open question | **Partial** | There is no Open Questions section. Missing: environments (dev/test vs the daily instance, LLM faking in tests), operations (run health visibility), the laptop-sleep vs CAP-3 risk, local web security (CSRF/DNS rebinding), and the Postgres credential |

## Findings

Severities: critical = the spec's success criterion fails if built as written; high = stories will diverge or a load-bearing requirement is missing; medium = a real gap with a contained blast radius; low = hygiene.

### F1 — CRITICAL — Run is scheduled to start at the time it must be finished, and the laptop deployment cannot meet CAP-3 as written
- **What:** CAP-3 success says the run must **finish by 07:00 IST** (08:00 at the latest) for 5 days in a row with no manual action. AD-13 says "The scheduler runs at 07:00 IST". Built as written, every run finishes after 07:00, and in the worst case after 08:00. Separately, the startup catch-up only fires when the app container *starts*. Waking a laptop from sleep does not restart the container, so a laptop that was asleep at run time never catches up until the next reboot. If the container's TZ is UTC and the cron has no zone, the run shifts by 5.5 hours.
- **Where:** AD-13. Structural Seed. Capability map row CAP-3.
- **Fix:** Schedule the start early enough to finish by 07:00 (e.g. 05:30 IST), with an explicit `zone = "Asia/Kolkata"` on the cron. Replace "catch up on startup" with a periodic check, e.g. every 15 min: start a run if no successful Run since 05:00 IST today. Add an Open Question, or an accepted risk, saying CAP-3 holds only when the laptop is awake and Docker is running between 05:30 and 08:00. A wake timer or the deferred VM are the alternatives. Add a run-duration budget, e.g. "a run must complete in under 60 min at the expected volume", so the start time can be justified.

### F2 — HIGH — The stage machine has no place for human-in-the-loop steps (contact entry, JD paste, referral picks)
- **What:** AD-3's stages are `NEW → PRELIM_SCORED → SCORED → CONTACTED → DRAFTED / DROPPED`. CAP-4 says most postings get only People links, after which the **user** enters a contact or marks "not found". Drafting needs a recipient. The spine doesn't say whether `CONTACTED` means "a contact exists" or "links generated", or whether drafting runs without a recipient. It also doesn't say whether the draft is regenerated, or the `to:` filled at click time, when the user enters an email later. Referral drafts (CAP-6) are made per *user-picked* person after the run, so they are not a pipeline stage at all. One story author will block postings at CONTACTED until the user acts. Another will draft immediately with an empty `to:`.
- **Where:** AD-3. AD-5. Capability map rows CAP-4, CAP-5, CAP-6.
- **Fix:** Add a rule along these lines. "The email draft body is generated once at FULL score + links-ready. The recipient is never baked into the draft; the Gmail compose URL reads the current contact at click time. A posting with no email shows 'Add contact' and the compose button is disabled until the user enters an email or marks 'not found'. Referral drafts are generated on demand when the user adds a referral candidate (synchronous `LlmPort` call from `drafting`), not by the pipeline." Define exactly what each stage means.

### F3 — HIGH — Tracker search and filters need data from modules `tracking` cannot depend on, and manual applications have no posting to read from
- **What:** CAP-7 needs filters by status, company, work mode, referral state, "has contact email" and "got reply", plus text search. Work mode and company live on Posting (`sourcing`). Contact email and referral candidates live in `contacts`. `tracking` does not depend on `contacts` (dependency diagram), and AD-1 forbids anything off-diagram. CAP-15 manual applications have `posting_id = null`, so their company, role, work mode and contact have nowhere to live. application-record.md lists these as Application fields. Referral "whether sent", plus statuses `Referral requested` / `Referred`, could be written by both `contacts` and `tracking`, which is the two-writer problem AD-5 exists to prevent.
- **Where:** AD-1 dependency diagram. AD-5. Capability map rows CAP-7, CAP-15. ER diagram.
- **Fix:** Decide one of two designs. (a) Application *snapshots* company, role, work mode, location and contact fields at creation (click or manual add), owned by `tracking` and editable there, with `tracking → contacts` added to the diagram for referral state. (b) A read-only query model, e.g. a DB view `tracking_application_search` that joins the module tables, with an explicit AD-1 exception. State who writes referral "sent" and the referral statuses: one owner.

### F4 — HIGH — The posting contract and merge semantics contradict themselves
- **What:** AD-15 says "Every Posting stores `source_name` and `source_url`" (singular). AD-3 says "duplicates across sources merge" into one posting, and application-record.md says "Posting URL(s) and source(s)". A unique `(source, external_id)` on the Posting row cannot hold a second source's id after a merge. Manual paste and alert postings have no natural `external_id`. The merge key `(company, title, location)` has no time window, so a repost months later, or two openings with the same title, merges into an old DROPPED or applied posting. AD-2 never lists the NormalizedPosting fields, so each adapter author will pick their own (apply URL, description nullable, salary text, published contacts, work-mode enum).
- **Where:** AD-2. AD-3. AD-15. ER diagram.
- **Fix:** Add a `sourcing_posting_source` child table (posting_id, source_name, source_url, external_id, posted_at) with unique `(source_name, external_id)`, and render a credit link per row. Define `external_id` for paste (hash of URL, else of normalized text) and alerts (job URL id). Add a merge window, e.g. "merge only with postings first seen in the last 30 days and not DROPPED". Enumerate NormalizedPosting in AD-2: source, external_id, url, apply_url, company, title, work_mode {REMOTE, HYBRID, ONSITE, UNKNOWN}, location, location_restrictions, posted_at (nullable) plus date semantics, description (nullable, which means preliminary only), salary_text, published_contacts[].

### F5 — HIGH — AD-11's fact-id check does not prevent invented facts
- **What:** The rule rejects drafts that cite unknown ids or no ids. Claude can cite `F3` and still write "5 years", "AWS" or "2M transactions" in the prose. The stated divergence (made-up claims) passes the check. The templates in message-templates.md also contain fixed claims ("3+ years", "Example Tech", "high daily volumes"). These need fact ids too, or a declaration that template text is trusted.
- **Where:** AD-11.
- **Fix:** Constrain the generation shape. Claude returns only `match_points[{fact_id, requirement_text, bridge_sentence}]` (at most 2) plus first name and location line. The code renders the template and inserts the fact's canonical text. Add a mechanical check that every number and every skill token from the profile's skills vocabulary that appears in a generated sentence also appears in the cited fact. Reject drafts that fail. Treat the template text itself as the trusted base.

### F6 — HIGH — No rule for how a PRELIM_SCORED alert posting becomes FULL
- **What:** The current spec (memlog line 134) says alert postings get a preliminary score, and a full score and drafts need the full JD, from a paste or a watch-list fetch. The spine says *that* (AD-10) but not *how*. Does a paste create a new posting that has to dedupe-merge? Alert titles and pasted titles often differ ("Java Developer" vs "Java Developer – Backend (Bangalore)"), so the merge misses and two postings appear. Does a prelim score below the threshold drop the posting? Does the full-score step select `NEW` postings that have a description, or also `PRELIM_SCORED` ones that just gained one? Does a PRELIM posting get People links? The scoring, sourcing and UI stories will each guess.
- **Where:** AD-3. AD-10. Capability map rows CAP-11, CAP-14.
- **Fix:** Add an explicit `sourcing.attachDescription(postingId, text|url)` API used by the UI ("paste JD for this posting"). It moves `PRELIM_SCORED → NEW_WITH_JD` (or reuses `NEW`), and full scoring selects it. State that a prelim score never DROPs on its own, or set a separate lower prelim threshold. State that PRELIM postings show People and referral links but no draft. When a watch-list fetch merges into a PRELIM posting, it triggers the same transition.

### F7 — HIGH — Filter semantics for pay floor, exclusions, Senior titles, experience band and location are not decided
- **What:** AD-10/AD-12 say only that "exclusions, locations, pay floor" live in the YAML and that "exclusion rules run before any scoring call". The spec's quiet rules need a decision on what is deterministic and what is Claude-judged:
  - 7 LPA floor: drop only postings that *state* pay below 7 LPA. Keep postings with no stated pay. The parse is not decided: ranges such as "5–8 LPA", monthly figures, USD for remote roles.
  - Company exclusion: Example Tech, with name variants.
  - Title exclusions (intern, trainee, lead, architect, principal, staff, manager, QA/SDET/test automation): can run on title alone.
  - "Senior" titles are **allowed**. They are dropped only when the JD asks for more than about 6 years. That needs the JD, so it cannot happen in the title prefilter or on a prelim score.
  - Python-only, JavaScript-only ("Java" matching "JavaScript") and "Selenium with Java" are semantic and need the JD.
  - Experience band <2 or >6 years needs the JD.
  - Location: remote in any country is accepted, but a remote job restricted to US residents (Himalayas `locationRestrictions`) is not. Hybrid/onsite only in Kochi, Bangalore or Kerala.

  Without this split, one author puts "senior" in the exclude list, or drops a "5–8 LPA" posting, and another sends JS-only roles to Claude.
- **Where:** AD-10. AD-12. Module `profile`/`scoring`.
- **Fix:** Fix the YAML schema in the spine: `exclude.company[]`, `exclude.title_terms[]` (deterministic, word-boundary, case-insensitive; never contains "senior"), `exclude.semantic[]` (passed to Claude as hard disqualifiers in the FULL score), `experience_years {min: 2, max: 6}` (checked by Claude on FULL), `pay_floor_lpa: 7` with the rule "drop only when the stated *maximum* is below 7 LPA; unparseable or absent means keep" (or whichever reading the user confirms; add it as an Open Question), `locations {remote: any (exclude region-restricted outside India), onsite_hybrid: [Kochi, Bangalore, Kerala]}`. Add a golden-set test for the CAP-2 success line ("fixed set of example postings").

### F8 — MEDIUM — Infopark (and posting-text) contact extraction has no path through the architecture
- **What:** CAP-4 says contacts in the posting text, or on the source's page (Infopark HR email and phone), are recorded with no user action. The research calls Infopark the only automated contact source. AD-2 says adapters return NormalizedPosting and never write the DB. Contacts are owned by `contacts`. Nothing says the adapter passes detail-page contacts through, or whether extraction from text is regex or a Claude "extraction" call. AD-10 lists an "extraction" use, but `contacts` has no dependency on `platform`. *(Severity: high for the requirement, scored medium only because the fix is small.)*
- **Where:** AD-2. Module table (`contacts`). Dependency diagram. CAP-4 row.
- **Fix:** Add `published_contacts[]` to NormalizedPosting (see F4). The `contacts` step creates contacts from published_contacts, then from regex extraction of emails and Indian or international phone numbers in the description. That is deterministic, with no Claude call; otherwise add `contacts → platform`. Record an explicit "not found" state (CAP-4 success). State that phones are stored but never rendered as `tel:`/WhatsApp actions (spec outreach constraint).

### F9 — MEDIUM — AD-4 does not stop old jobs passing as fresh (updated-date sources, first sync of a new board)
- **What:** `min(posted_at, first_seen_at)` only helps when `posted_at` is a real publish time. Greenhouse `updated_at`, Himalayas `pubDate` (last updated) and Ashby `publishedAt` (reset on re-publish) produce recent dates for old jobs. When a watch-list company is first added, or a source first enabled, every open job has `first_seen_at = now`. Any with a recent "updated" date, or with no date, passes as fresh. The research says to treat Himalayas jobs as new by id. Workable is date-only, with no rule for which timezone.
- **Where:** AD-4. AD-2.
- **Fix:** Add two rules. (1) Each adapter declares its date semantic (`PUBLISHED`, `UPDATED`, `DATE_ONLY`). For UPDATED sources, `posted_at` is ignored for eligibility, and only `first_seen_at` counts after the baseline. (2) The first sync of a new source or watch-list company is a baseline: existing ids are recorded as seen and marked ineligible, and only ids seen on later runs can qualify. Read DATE_ONLY dates as the end of that day in IST. Also state what happens to an ineligible posting (not inserted vs inserted as DROPPED). State whether eligibility is checked only at intake, or also re-checked before drafting a posting that was retried for several days.

### F10 — MEDIUM — AD-10 claims to prevent unbounded cost but sets no limit, and failed steps retry forever
- **What:** The default model for all uses is `claude-opus-5-5`, with no per-run cap. AD-3 says a failure leaves the stage unchanged and retries the next run. A posting whose scoring always fails (malformed JD), or whose draft AD-11 always rejects, pays for Claude calls every day indefinitely.
- **Where:** AD-3. AD-10. Stack.
- **Fix:** Add `attempts` and `last_error` per posting stage, plus a `FAILED` (or `NEEDS_ATTENTION`) stage after N attempts (e.g. 3), visible in the UI. Add a per-run cap on LLM calls or tokens in config, and stop the LLM steps when it is hit (the run is marked partial). Ask the user to choose a cheaper model for scoring if they want one. That is already noted as the user's call, but it belongs in config defaults.

### F11 — MEDIUM — Status enum points at a stale, unconfirmed list
- **What:** Consistency Conventions say "Status values come from the spec's application-record.md". That list is marked "proposed, not yet confirmed" and still contains `Bookmarked` (CAP-10 is retired). It also contains `Found` and `Drafted`, which can never be Application statuses, because an Application is created only on the compose click (`Applied`) or on manual add. The channel field (direct email / portal / both) has no creation path for portal-only applications other than manual add. The 21-day `No response` job does not say which statuses qualify (only `Applied`? also `Referral requested`/`Referred`?), what date it measures from, or that it never overrides a status the user set.
- **Where:** Consistency Conventions (Enums). AD-5. AD-7.
- **Fix:** Pin the enum in the spine: `Applied, Referral requested, Referred, Replied, Interviewing, Offer, Rejected, Withdrawn, No response`. Drop Bookmarked. Keep Found/Drafted as Posting stages, not statuses. Rule for the job: "Daily, any Application in Applied / Referral requested / Referred with `applied_at` ≤ now − 21 days and no reply gets `No response`, written by the system with actor=SYSTEM in StatusHistory. The user can move it on." Add a "Mark applied via portal" action. Mark the enum as an Open Question until the user confirms it.

### F12 — MEDIUM — No decision on processing a single posting the same day (CAP-11 paste, referral drafts)
- **What:** AD-3 only says "retried on the next run or a manual retry". A posting pasted at 15:00 would wait until the next morning for its score and draft, which defeats applying within 24h. The spine doesn't say whether the UI can trigger the pipeline steps for one posting synchronously, or how that interacts with the run lock.
- **Where:** AD-3. AD-13. CAP-11 row.
- **Fix:** Add a rule: "Each stage step exposes `process(postingId)`. The paste and attach-JD endpoints run the steps for that posting immediately, outside the Run lock. The compare-and-set in `advanceStage` makes this safe alongside a running Run."

### F13 — MEDIUM — Orchestration style is ambiguous (events vs pipeline calls)
- **What:** AD-1 allows "published events". Conventions name events `PostingScoredEvent`. The paradigm, though, is a stage-per-record pipeline orchestrated by `pipeline`. One author will make scoring react to `PostingCollectedEvent`, another will have `pipeline` call `scoring.processPending()`. Both designs run, but they can double-process or skip postings.
- **Where:** Design Paradigm. AD-1. AD-3. Conventions.
- **Fix:** State that stage advancement is driven only by `pipeline` (and the `process(postingId)` of F12) calling each module's step in a fixed order. Events are for notifications and UI only, never to advance a stage.

### F14 — MEDIUM — Watch-list growth (from paste *and* alert companies) has no rule
- **What:** CAP-12 and memlog line 134: a company from a paste or an alert email that has a Greenhouse, Lever, Ashby or Workable board joins the watch list. The spine lists the watch list under `sourcing` and nothing more. Finding a company's board means either guessing slugs (false positives: a different company with the same slug) or reading the apply URL host. Auto-add vs propose-and-confirm is not decided. Excluded companies (Example Tech) must never be added. The first fetch after adding interacts with F9.
- **Where:** AD-2. CAP-12 row. ER (WATCHLIST_COMPANY).
- **Fix:** Rule: "Board detection uses the posting's apply or URL host first (boards.greenhouse.io/<slug>, jobs.lever.co/<slug>, jobs.ashbyhq.com/<slug>, apply.workable.com/<slug>). Slug guessing from the company name only proposes an entry, which the user confirms. Excluded companies are never added. A new entry's first fetch is a baseline (F9)." Removing an entry keeps its postings.

### F15 — MEDIUM — "No send permission" is not true with a Gmail app password, and least-privilege mail access was deferred
- **What:** AD-7 says "The app has no SMTP client and no send permission". AD-8 says it uses an IMAP app password. A Gmail app password grants full account access, including SMTP send and IMAP delete. The only guarantee is the code. Nothing enforces "no SMTP client", for example a test that bans `jakarta.mail.Transport`. IMAP read-only is also not specified at protocol level: opening the folder `READ_WRITE` and fetching bodies sets `\Seen`, which is a flag write. That breaks AD-8's "never flags". The spec also limits mailbox reads to known alert senders, but the spine relies only on a label the user maintains. The app password and the API key sit in a plaintext `.env` on the laptop. The Postgres password is not mentioned.
- **Where:** AD-7. AD-8. Conventions (Config & secrets). Deferred (Gmail OAuth).
- **Fix:** Add enforcement: an ArchUnit or Modulith test that fails if any class outside `platform` uses `jakarta.mail`, and fails if any class anywhere uses `Transport`/SMTP. Require `Folder.open(READ_ONLY)` / `EXAMINE`. Add a sender-domain allowlist in the alert adapter. Reword the AD-7 rule to "the app holds no code path that sends". Move Gmail OAuth with the `gmail.readonly` scope from "only if Google drops app passwords" to an explicit trade-off, or an Open Question, since it is the real least-privilege option. State that `.env` is chmod 600, that `.env.example` holds no values, and where the Postgres password lives.

### F16 — MEDIUM — The AD-9 denylist cannot be enforced as written and misses hosts
- **What:** The rule depends on "all outbound HTTP goes through the shared platform client". Nothing stops `Jsoup.connect()`, `java.net.http.HttpClient` or a new `RestClient` elsewhere. The denylist misses `lnkd.in` (LinkedIn's shortener, common in alert emails and postings), `licdn.com`, regional Indeed hosts such as `in.indeed.com` (the `indeed.*` wildcard must be implemented as a suffix rule), and subdomains such as `www.`. Redirects from an allowed host to a denied one are not covered.
- **Where:** AD-9.
- **Fix:** Add an ArchUnit test banning `org.jsoup.Jsoup.connect`, `java.net.http.HttpClient`, `RestClient.builder`/`WebClient.builder` outside `platform`. Match by registrable-domain suffix. Add `lnkd.in` and `licdn.com`. Check the denylist on every redirect hop (or disable automatic redirects and check each one by hand). Add a unit test with the full host list.

### F17 — MEDIUM — Search-link checklist (with "opened" ticks) is named but not designed
- **What:** CAP-1 success includes a working set of LinkedIn and Naukri links filtered to the last 24h, the search terms, the work modes and the locations. Memlog line 134 adds a checklist with opened ticks. The spine lists "search-link checklist" under `sourcing` only. There is no entity in the ER, and no rule for when links are regenerated (per Run? daily?), whether ticks reset daily, or how URLs are built (e.g. LinkedIn `f_TPR=r86400`, `f_WT` work-mode codes, location; Naukri `jobAge=1`). Search terms (11 groups) × locations × 2 sites is about 90 links. Grouping or ordering is a product decision.
- **Where:** Module table. ER diagram. AD-12. CAP-1 row.
- **Fix:** Add `SEARCH_LINK (run_id, site, term, location, work_mode, url, opened_at)` to the ER. The rule: generated once per Run from `profile` only (AD-12), with ticks belonging to that Run's set. Put the URL builders in one class per site, with unit tests for the 24h, work-mode and location parameters. Put the link-count and grouping question to `bmad-ux` or Open Questions.

### F18 — MEDIUM — The referral-note limit and the other message-template rules did not land
- **What:** message-templates.md requires the connection note to stay **under 200 characters after placeholders are filled**. The drafts must have at most 2 match points, always mention "can join immediately", and never mention salary in a first message. The spine has no rule for these, and does not say where the templates live (YAML, resource file, DB). The companions list omits message-templates.md, candidate-profile.md and application-record.md, so story authors may never read them.
- **Where:** AD-11. Frontmatter `companions`. Module `drafting`.
- **Fix:** Add to AD-11, or a new AD: "Templates are versioned resources owned by `drafting`, copied from message-templates.md. `drafting` validates: connection note ≤ 199 chars (after filling; on overflow, shorten placeholders, e.g. a shorter role title, and never truncate mid-word), ≤ 2 match points, contains the availability phrase, no salary or CTC terms." Add the three spec companions to the frontmatter.

### F19 — MEDIUM — Score threshold is "user-adjustable in settings" in the spec but sits in a versioned YAML in the spine
- **What:** Spec assumption: keep scores ≥ 60, and "you can change the threshold in settings". AD-12 puts the threshold in `candidate-profile.yaml`, read only by `profile`, with no write path. A settings-screen story and a profile story will conflict. It is also undecided whether changing the threshold re-evaluates postings already DROPPED. The spec says to tune it after a week, so the user will want to see what fell just below.
- **Where:** AD-12. CAP-2 row.
- **Fix:** Either declare "settings = edit the YAML and restart" (simplest, consistent with AD-12), or move the threshold to a `profile_settings` table owned by `profile`, editable through `/api/profile/settings`. Store the score on DROPPED postings and add a "show below-threshold (last 7 days)" view, so tuning is possible without re-scoring.

### F20 — MEDIUM — No environment decision (dev/test vs the daily instance), and tests vs Claude/Gmail are not fixed
- **What:** The altitude owns environments. The spine describes only the single laptop Compose instance. It doesn't say whether development uses the same Postgres as the real daily data (risk: a migration or test wipes the application history), whether the scheduler and IMAP are off in dev, or whether tests use Testcontainers and a fake `LlmPort`/`MailboxPort`. Deferring the test strategy is fine, but the test seams are architectural.
- **Where:** AD-13. Deferred (test strategy). Conventions.
- **Fix:** Add a Conventions row. Spring profiles `local` (daily instance: Compose volume, scheduler on) and `dev` (separate DB or schema, scheduler and mailbox off). Tests use Testcontainers Postgres and in-memory fakes for `LlmPort`, `MailboxPort` and the HTTP client, with no real network calls. The Claude golden-set eval (CAP-2) is a separate, manually run profile.

### F21 — MEDIUM — Operations: run health is invisible to the user
- **What:** Run records exist, but nothing says how the user learns, at 07:00, that the run failed, partly failed, or that a source returned zero postings. Infopark is HTML-parsed, so a layout change silently yields zero results. Logging goes to SLF4J only.
- **Where:** AD-13. Conventions (Logging). Module `pipeline`.
- **Fix:** The Run record stores status (SUCCESS / PARTIAL / FAILED), per-source fetched/new/eligible counts, LLM calls/tokens, and errors. The UI home shows the last Run's status and flags any source with 0 results on two runs in a row. Add Run retention (e.g. 90 days).

### F22 — LOW — Alert-email postings should credit the originating site, not "alert email"
- **What:** CAP-14 success says each posting is "credited to the alert's source" (LinkedIn, Indeed, Naukri). AD-2 lists "alert emails" as a source, and AD-15 stores one `source_name`. Postings may end up credited as "Gmail alert". Himalayas terms also require Apply to use its `applicationLink`. The spec's "store the apply link" is not in the spine.
- **Where:** AD-2. AD-15.
- **Fix:** For alert postings, `source_name` = the originating site and `source_url` = that site's job URL (a link the user opens, which AD-9 allows). Add `apply_url` to NormalizedPosting, set to `applicationLink` for Himalayas.

### F23 — LOW — Gmail compose click is not idempotent and has length limits
- **What:** AD-7 creates an `Applied` Application on every click. A second click, or a click after closing compose without sending, creates a duplicate or false record, with no undo. Long bodies in a compose URL can be truncated by the browser or Gmail. The spec accepts "click = sent" (memlog line 133), so that part stands.
- **Where:** AD-7.
- **Fix:** Make the click idempotent per (posting_id, draft_id): a second click updates the timestamp and does not create a new Application. Add an "undo applied" action that appends to StatusHistory. Keep URL-encoded bodies under about 1,800 chars, or fall back to copy-to-clipboard. Offer the chosen resume file for download next to the button, since the user attaches it by hand. Note that CAP-8's "byte-identical" holds for the recorded version, not for what the user actually attached.

### F24 — LOW — Deleting an Application conflicts with "StatusHistory rows are never deleted"
- **What:** CAP-15 allows removing applications. AD-5 says StatusHistory rows are never updated or deleted. A foreign key with cascade would delete them, and one without cascade would block the removal.
- **Where:** AD-5.
- **Fix:** Removal is a soft delete (`removed_at`) that hides the record from views. Or state explicitly that a user removal hard-deletes the Application and its history, and that this is the only exception.

### F25 — LOW — Localhost with no login is open to CSRF and DNS rebinding
- **What:** Binding to 127.0.0.1 keeps the network out, but any web page the user visits can send cross-origin POSTs to `http://127.0.0.1:<port>/api/...`. DNS rebinding can read the API, which holds recruiter contacts (personal data).
- **Where:** AD-13.
- **Fix:** Allowlist Host header values (`localhost`, `127.0.0.1`). Reject non-GET requests whose `Origin` is not the app's origin. No CORS.

### F26 — LOW — Spine hygiene
- **What:** AD-12 and AD-14 lack the `[ADOPTED]` tag that the others carry. There is no Open Questions section, although the spec still has open items (DPDP retention, which is in Deferred; the status list, which the user hasn't confirmed; the pay parse rule; laptop availability). Memlog line 15 still lists the old stage set without PRELIM_SCORED; the spine is correct. Memlog line 9 still carries the retired tailored-resume constraint. The research report expires 2027-05-03 and Wellfound's terms are already stale. That doesn't matter while those sites stay assisted.
- **Where:** AD-12. AD-14. Document structure. Architecture memlog.
- **Fix:** Tag the two ADs. Add an Open Questions section listing the items in F1, F7, F11 and F15. Add a memlog line that supersedes the stale lines.

### F27 — LOW — Backup deferral should cover the resume volume
- **What:** Deferring Postgres backups is acceptable for a single-user tool. But CAP-8's "byte-identical" depends on the resume volume, which the Deferred item doesn't mention. Losing the laptop disk loses both the history and the files.
- **Where:** Deferred.
- **Fix:** Reword it to "Postgres + resume volume backup (pg_dump + copy of the volume)". Optionally say when to revisit, e.g. "after the first 10 applications".

## Input reconciliation (current spec → spine)

Current spec = SPEC.md as superseded by spec memlog lines 127–134 (CAP-10 and CAP-13 retired, CAP-15 added, the app never sends, preliminary scores for alerts, checklist with ticks, watch list fed by alert companies), plus the companions.

| Requirement (source) | In spine? | Finding |
| --- | --- | --- |
| Run finished by 07:00 IST, 08:00 at the latest, 5 days running with no action (CAP-3) | **Wrong**: starts at 07:00 | F1 |
| 24h rule = earlier of publish and first-seen (Constraints) | Yes (AD-4), but weak for updated-date sources | F9 |
| Pay floor 7 LPA: drop only stated-below; no stated pay kept (Constraints, candidate-profile) | Named only as "pay floor" | F7 |
| Company exclusion: Example Tech (candidate-profile, memlog 108) | Only generic "exclusions" | F7, F14 |
| Senior titles searched and allowed; dropped only if experience > user's (candidate-profile) | **Missing** | F7 |
| QA/SDET/test automation excluded; JS-only, .NET, PHP, Python-only, Android, Salesforce, SAP excluded; intern/lead/architect etc. excluded; <2 or >6 yrs excluded (candidate-profile) | Only generic "exclusions"; deterministic vs semantic split not decided | F7 |
| Locations: remote any country; hybrid/onsite in Kochi/Bangalore/Kerala (Constraints) | Named only as "locations" | F7 |
| Score 0–100, keep ≥ 60, adjustable in settings (Assumptions) | Threshold in YAML, no settings path | F19 |
| Status values incl. `No response` after 21 days, user can move it on (application-record) | Partial; points at a stale list with Bookmarked | F11 |
| Search links for LinkedIn and Naukri filtered by 24h/terms/work modes/locations; checklist with opened ticks (CAP-1, memlog 134) | Module table mention only | F17 |
| Watch list grows from paste *and* alert companies with GH/Lever/Ashby/Workable boards (CAP-12, memlog 134) | **Missing** (only in architecture memlog) | F14 |
| Infopark HR email/phone and posting-text contacts recorded with no user action (CAP-4) | **Missing** | F8 |
| Explicit "not found" contact state (CAP-4) | **Missing** | F8 |
| Phones stored, never used for outreach (Constraints) | **Missing** (low risk) | F8 |
| Referral note < 200 chars after filling; ≤ 2 match points; always say "can join immediately"; no salary (message-templates) | **Missing** | F18 |
| Drafts use only resume/profile facts (Assumptions, message-templates) | Yes (AD-11), but the rule does not enforce it | F5 |
| Source credit + link-back on every posting (Constraints) | Yes (AD-15); breaks for merged and alert postings | F4, F22 |
| Alert postings credited to the alert's source site (CAP-14) | Ambiguous | F22 |
| Apply link stored; Himalayas Apply must use `applicationLink` (Non-goals, research) | **Missing** | F22 |
| One record per posting; reposts merge (Assumptions, application-record "URL(s) and source(s)") | Contradicts AD-15 | F4 |
| App never sends; Gmail compose link; click records sent time + resume version (memlog 133) | Yes (AD-7) | F15, F23 (hardening) |
| Emails attach a user-chosen resume version; CAP-8 records it (memlog 128) | Yes (AD-6, AD-7) | — |
| Alert postings get a preliminary score; full score + drafts need the full JD from a paste or watch-list fetch (memlog 134) | Partial (AD-10 says what, not how) | F6 |
| CAP-15 manual add/remove, incl. applications made outside the system (memlog 130) | Partial; manual records lack fields, removal vs history | F3, F24 |
| CAP-7 filters: status, company, work mode, referral state, has contact email, got reply; history | Mapped but not buildable under AD-1 | F3 |
| Mailbox read-only and limited to known alert senders (Assumptions) | Partial (label only; READ_ONLY open not specified) | F15 |
| No automated access to LinkedIn/Naukri/other assisted sites (Constraints) | Yes (AD-9); enforcement gaps | F16 |
| Automated sources list; Adzuna only if India confirmed (Constraints) | Yes (AD-2, Deferred) | — |
| Single user, no form filling, no browser extension (Non-goals) | Yes (AD-13, Deferred) | — |
| DPDP retention (Open Question) | Deferred | — |
| CAP-10 bookmarks, CAP-13 tailored resumes retired | Correctly excluded from `binds`; Bookmarked still leaks via the status list | F11 |

## What is good and should stay

- Single-writer ownership of Posting, with a compare-and-set `advanceStage` (AD-3/AD-5). It is clear and testable.
- Never sending, by construction, through Gmail compose (AD-7). It turns the approval constraint into a structural guarantee.
- The assisted-host denylist in one shared HTTP client (AD-9). It is the right shape and needs only enforcement (F16).
- Content-addressed immutable resumes (AD-6).
- `ApplicationModules.verify()` as the boundary gate (AD-1).
- OpenAPI-generated frontend types (AD-14).
- A deliberately small Deferred list with no divergence risk.
