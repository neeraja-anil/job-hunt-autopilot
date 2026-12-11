---
title: 'Job-alert emails'
type: 'feature'
created: '2026-11-09'
status: 'done'
baseline_commit: 'aff8122f82d51010b5f5310a9c520c3f38f59c6e'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** LinkedIn, Indeed and Naukri jobs reach the user only as alert emails, which the app cannot read, so they never enter the pipeline (CAP-14).

**Approach:** A read-only IMAP adapter (AD-8) behind `MailboxPort` reads the Gmail label `JobAlerts`. On each full Run, a new `alerts` source parses each unread-by-the-app alert into preliminary postings credited to the originating site (AD-2). It never follows a link in the email (AD-9). The postings and the consumed Message-IDs are stored in one transaction, and each alert's company is given to the watch list (story 15).

## Boundaries & Constraints

**Always:**
- **Mailbox (`platform`):** IMAP over TLS to `imap.gmail.com:993`, user `IMAP_USERNAME`, app password `IMAP_APP_PASSWORD` (both from `.env`). Opens only the folder `JobAlerts`, `READ_ONLY`; searches messages received in the last 3 days; keeps only senders whose domain is on the allowlist (`linkedin.com`, `indeed.com`, `naukri.com`, subdomains included); returns those whose Message-ID is not already consumed. Never writes flags, moves, deletes or sends.
- **Enabled** only when `jobhunt.mailbox.enabled` (the `local` profile). Disabled: no connection and no Run row. Enabled with no credentials: the `alerts` row fails with "Gmail is not set up: set IMAP_USERNAME and IMAP_APP_PASSWORD".
- **Source `alerts`:** `FetchContext` carries the consumed Message-IDs; `FetchBatch` gains the Message-IDs it consumed. Per-site parsers read only the email's HTML or text (Jsoup parse, no fetch):
  - LinkedIn: job id from `/jobs/view/{id}` (any tracking path or query) → url `https://www.linkedin.com/jobs/view/{id}`, `source_name` `linkedin`.
  - Indeed: `jk` → url `https://in.indeed.com/viewjob?jk={jk}`, `source_name` `indeed`.
  - Naukri: the trailing job id of a `naukri.com/job-listings-…` link → that link without its query, `source_name` `naukri`.
  - Each posting: title, company, location as the email shows them; `external_id` the job id; `description` null (preliminary); `posted_at` the email's received time (`PUBLISHED`); work mode `UNKNOWN` unless the location says remote/hybrid.
- **Storing:** the batch's postings and its `sourcing_alert_message` rows (Message-ID, site, received time, postings found) are written in one transaction; a storing failure consumes nothing. The first sync is a baseline (AD-4). A message that parses to no job is still consumed (0 postings, counted as skipped).
- **Watch list:** after storing, each new posting's company and links go to `WatchListService.notice` (a failure is only logged).
- **UI:** credits show "LinkedIn alert", "Indeed alert", "Naukri alert". README: setting up the Gmail filter and label, 2-Step Verification, the app password and `.env`.
- New dependencies: Angus Mail (IMAP only; the SMTP ban stays), GreenMail for tests.

**Human decisions:**
- **Mailbox (earlier, AD-8):** IMAP with an app password, label `JobAlerts`, read-only, from the user's personal Gmail.
- **Samples (2026-11-09):** the user saves 1–2 recent alerts per site as `.eml` in `~/job-alert-samples/`. Parsers are built against them; only sanitized copies (the user's name, address and tracking tokens replaced) are committed as fixtures. The originals stay outside the repository.
- **Samples received (2026-11-22):** 4 LinkedIn and 2 Naukri alerts; no Indeed alert. The user chose to build the Indeed parser from its known link format (`jk`) against a synthetic fixture, to be tuned when a real Indeed alert arrives. Fixture filenames never contain the user's name.
- **Spec approved:** 2026-11-22.

**Never:** following, fetching or prefetching any link in an email; any mailbox write; SMTP; storing email bodies, the user's address or the app password in the database or logs; reading any other folder; the work account.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| LinkedIn alert | Alert with 3 jobs, links `…/comm/jobs/view/4012345678/?trackingId=…` | 3 preliminary postings, `linkedin`, url `/jobs/view/4012345678`, prelim-scored | N/A |
| Indeed alert | Alert whose links carry `jk=` | Postings `indeed`, url `viewjob?jk=…` | N/A |
| Naukri alert | Alert with `job-listings-…-091124012345?src=…` | Postings `naukri`, id `091124012345` | N/A |
| Seen before | Same Message-ID next Run | Not read again | N/A |
| Other sender | Mail in `JobAlerts` from another domain | Ignored, not consumed | N/A |
| Duplicate job | Same job in two alerts, or already pasted | One posting, credited again | N/A |
| Unparseable | Alert with no recognizable job link | Consumed, 0 postings, skipped 1 | N/A |
| Store fails | Postgres rejects a posting | Nothing stored, nothing consumed; re-read next Run | Row failed |
| Bad login | Wrong app password | `alerts` row failed; other sources collected | Message names `.env` |
| Read-only | After a Run | Mailbox flags unchanged (GreenMail) | N/A |
| No links followed | Any alert | No outbound HTTP request during collection | N/A |
| Watch list | Alert company "Acme Labs" | Queued for the name-guess probe | N/A |
| Full score | Description pasted later | Full score (existing attach flow) | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/platform/mail/MailboxPort.java`, `MailboxMessage.java` -- the port from story 1 (`fetchAlerts(processedIds)`); add the IMAP adapter beside it (only `platform` may use jakarta.mail: `ArchitectureRulesTest.MAIL_ONLY_IN_PLATFORM`, `NO_SMTP_TRANSPORT_ANYWHERE`).
- `backend/src/test/java/com/jobhunt/platform/mail/FakeMailboxPort.java` -- in-memory fake for ITs.
- `backend/src/main/resources/application.yml`, `-local.yml`, `-dev.yml` -- `jobhunt.mailbox.enabled` (local true, dev false); add host, port, folder, lookback, allowlist, credentials from env. `.env.example` has `IMAP_APP_PASSWORD`; add `IMAP_USERNAME`. `docker-compose.yml` passes env to the app.
- `backend/pom.xml` -- `jakarta.mail-api` is test-scoped today; add Angus Mail (main) and GreenMail (test).
- `backend/src/main/java/com/jobhunt/sourcing/source/` -- `JobSource`, `FetchContext`, `FetchBatch`, `NormalizedPosting`; `HtmlText`.
- `backend/src/main/java/com/jobhunt/sourcing/posting/PostingCollectionService.java` -- per-source transaction and baseline; store consumed Message-IDs in the same transaction.
- `backend/src/main/java/com/jobhunt/sourcing/posting/PastedUrl.java` -- `LINKEDIN_VIEW`, `INDEED_JK`, `canonicalJob`: reuse for canonical URLs and ids.
- `backend/src/main/java/com/jobhunt/sourcing/watchlist/WatchListService.java` -- `notice(company, links)`.
- `backend/src/main/java/com/jobhunt/platform/http/AssistedSiteDenylist.java` -- unchanged; alerts make no HTTP request.
- `drafting/engine/SourceLabels.java`, `frontend/src/format.ts` (`SOURCE_NAMES`) -- labels for the three alert sources.
- `backend/src/main/resources/db/migration/` -- new `V17__sourcing_alert_messages.sql`.

## Tasks & Acceptance

**Execution:**
- [x] `pom.xml`, config, `.env.example`, `docker-compose.yml` -- dependencies and settings.
- [x] `platform/mail/ImapMailbox` -- the read-only adapter.
- [x] `V17__sourcing_alert_messages.sql`; `FetchContext`/`FetchBatch` consumed ids; `PostingCollectionService` storing them.
- [x] `sourcing/source/alerts/` -- `AlertJobSource` and the three site parsers.
- [x] Watch-list hand-off; labels in `SourceLabels` and `format.ts`; README.
- [x] Tests -- parser tests on fixtures per site; GreenMail test of the adapter (label only, read-only, allowlist, lookback, Message-ID skip, bad login); ITs for every matrix row; architecture and module tests green.

**Acceptance Criteria:**
- Given a LinkedIn alert in `JobAlerts` received before the morning Run, when the Run collects, then its jobs are in that Run's results, credited to LinkedIn and preliminary-scored, and they get a full score once a description is pasted (CAP-14).
- Given `./mvnw verify` and the frontend build/lint, then all pass.

## Implementation Notes

- Scope gate: about 2,200 tokens (over 1,600); the user chose to keep it whole (2026-11-09).

## Spec Change Log

## Review Triage Log

| ID | Finding | Verdict | Evidence | Route |
|----|---------|---------|----------|-------|
| B1/E2/E3 | One message's body failure (IOException, MessagingException, non-Multipart content) fails the whole fetch | medium | `ImapMailbox.read` throws `MailboxException` from inside the per-message loop; `Bodies.collect` casts without a check. One malformed alert fails `alerts` for 3 days | patch |
| B2/E12 | IMAP `SINCE` is a date in the JVM zone, evaluated in the server's | low | `ReceivedDateTerm` sends a day-granular date; a zone gap can drop mail near the cut. Fix is a direct correction (search a day earlier; exact cut stays) | patch |
| B3/E8 | Config allowlist and `AlertSite` can drift | low | Identical today; drift needs a hand edit of yml; fix adds a startup check or new coupling | reject |
| E10 | `AlertSite.ofSender` accepts a string without `@` | false | `ImapMailbox` passes only senders `MailboxProperties.allowedSender` accepted, which rejects addresses without `@` | reject |
| B4/E11/G1 | Pasted Naukri link not canonicalized, so paste and alert become two postings | medium | `PastedUrl.canonicalJob` uses only `JobLinks.linkedIn`/`indeed`; real Naukri links carry `xp`, `xid`, `uid`; breaks the frozen matrix row "Duplicate job … already pasted" | patch |
| B5/E15/G-O2 | Old pastes keep their pre-change identity | false | Daily DB has 0 `paste` sources (queried 2026-11-22); there is no stored identity to diverge | reject |
| B6 | `pastedTwin` adds a query per collected posting | low | A few hundred indexed lookups per Run; the early-exit fix adds a branch | reject |
| B7 | Blank credentials give a failed `alerts` row every Run | false | Required by the frozen intent ("Enabled with no credentials: the alerts row fails with …") | reject |
| B8/E13 | `sourcing_alert_message` never purged; all ids loaded each Run | low | About 5 rows a day, Message-IDs only (no personal data); a purge job adds a new scheduled path | reject |
| B9 | Watch-list notices uncapped, including baseline postings | low | Frozen intent says each new posting's company goes to `notice`; the probe has its own queue | reject |
| B10/E4/G4 | LinkedIn text part not tried when every HTML card is skipped | medium | `parse` returns the HTML result when `skipped > 0` and no jobs; a markup change loses the alert (consumed with 0 jobs). No test of the fallback | patch |
| B11 | Truncated Naukri location (`…, T...`) stored | low | Frozen intent: location "as the email shows them"; scorer still matches the city | reject |
| B12 | `From` can be spoofed | low | Needs a forged mail passing Gmail's spam filter into the label; DKIM check adds new parsing | reject |
| B13 | README filter senders wrong | false | Senders in the 6 real samples are `jobalerts-noreply@linkedin.com`, `naukrialerts@naukri.com`, `donotreply@naukri.com`, exactly as listed | reject |
| B14 | Several behaviours untested | low | Covered where it matters by G1–G4 patches; the rest (no Message-ID, unknown charset) are single log-and-skip lines | reject |
| B15 | Adapter errors drop their cause | low | Message text is kept via `safe`; attaching the cause risks logging the address | reject |
| B16 | `safe()` redaction is case-sensitive | low | `String.replace` misses an echoed address in another case; one-line direct correction | patch |
| E1 | One bad message fails the whole stored batch | low | Frozen matrix row "Store fails: nothing stored, nothing consumed; re-read next Run" chose batch atomicity; no reachable trigger shown | reject |
| E5 | LinkedIn text intro lines could shift the first job | maybe-false | Both real `.txt` fixtures parse correctly; would need a different real format to show it; low if true | reject |
| E6 | A `·` badge line could be read as company | maybe-false | Real fixtures always put `company · location` first; low if true | reject |
| E7 | Indeed company containing ` - ` | low | Synthetic parser, retune pending a real sample (frozen decision) | reject |
| E9 | Empty YAML allowlist entry NPEs at startup | low | Needs a hand-edited empty entry; fails fast and visibly | reject |
| E14 | README advises forwarding; a manual forward changes `From` | medium | A manually forwarded alert's sender is the user, so it is ignored. Gmail auto-forwarding keeps the original sender; README must say so | patch |
| E16 | Matched (non-new) alert jobs not sent to the watch list | false | Frozen intent: "each new posting's company"; duplicates are not new postings | reject |
| G2 | `/comm` LinkedIn link untested through `PastedUrl` | gap | Pre-verified: no `PastedUrlTest` row with a prefixed path | patch |
| G3 | Watch-list failure path untested | gap | Pre-verified: no test makes `notice` throw during collection | patch |
| G5 | `safe()` redaction untested | gap | Pre-verified; reviewer filed `defer` (needs a package-private seam) | defer |
| G-O1 | README claims a test proves no SMTP provider on the classpath | low | `ArchitectureRulesTest` checks app code only; a direct test (SMTP transport class not loadable) is a small addition | patch |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

**Manual checks:**
- With `.env` set and the `local` profile, "Run now" shows an `alerts` row; the alert emails in Gmail stay unread.
