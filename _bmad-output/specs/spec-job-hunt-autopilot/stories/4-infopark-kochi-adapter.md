---
title: 'Infopark Kochi adapter'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'e939313a09ee00feaba14cd6cddcc94d03a03d20'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Infopark Kochi is the best source for this user: local jobs, dated daily, and the only source that publishes the company's HR email and phone. The posting store has no Infopark adapter, and `NormalizedPosting` has nowhere to carry contacts.

**Approach:** Add `published_contacts[]` to `NormalizedPosting` and store each posting's published contacts (AD-2, AD-20). Add an `infopark` `JobSource` that reads the HTML job list with jsoup and fetches the detail page of each recent job for its description, HR email and phone.

## Boundaries & Constraints

**Always:**
- **Fetching:** all requests go through platform `OutboundHttp` with the generic `SourceJson.USER_AGENT`. Requests are spaced at least 1s apart. Only `https://infopark.in/companies-job?page=N` and the detail URLs found in its rows are requested.
- **Date:** a row's "Date of Posting" (`dd-MM-yyyy`) is `DATE_ONLY`: `postedAt` is the start of that IST day.
- **Which rows:** only rows whose date's IST end of day is at or after `runStart - 48h` are fetched and emitted.
- **Paging stop:** paging stops at the first page whose every row is older than that window, or on an empty page, or when there is no link to the next page, or after 5 pages (with a warning).
- **Mapping:**
  - `external_id` is the job id, the last segment of `/company-jobs/details/{companyId}/{jobId}`.
  - `url` and `apply_url` are that details URL.
  - The company and title come from the list row.
  - `location` is `Infopark, Kochi`, and `work_mode` is `UNKNOWN`.
- **Description:** plain text of the detail page's job box (`.deatil-box`), without its title heading or the trailing "share your resume" contact box. It ends with a `Last date to apply: <as shown>` line.
- **Published contacts:**
  - Taken only from the detail page's structured places: the company card (`.carer-box .con` spans) and `mailto:` links.
  - Emails are lower-cased; phones keep only digits and a leading `+`.
  - Each value is listed once per posting.
  - The description text is never regex-scanned: that is story 8's job.
- **Storage:** contacts are stored per posting in `sourcing`'s own new table, through a new migration `V3__sourcing_posting_contacts.sql`. A cross-source duplicate adds its contacts to the canonical posting. A contact already stored for that posting is not stored twice.
- **Failures:**
  - A list page that fails (non-2xx, or no job table) fails the whole source.
  - A detail page that fails, or has no job box, skips that job and counts it as skipped; it is retried next Run, since it was never stored.
- **Tests:** use saved fixture HTML under `src/test/resources/sources/infopark/` and `FakeOutboundHttp`. No test calls infopark.in.

**Never:**
- Editing V1 or V2.
- Reading contacts from the description text.
- Rendering or exposing contacts in any API or UI (stories 7 and 8).
- Purging contacts. The 90-day DPDP purge is story 8's, and it must also cover this table.
- Fetching Infopark company profile pages.
- Using the Infopark search box.
- Filtering jobs by the profile.
- Following any link off infopark.in.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Fresh job | After baseline, row dated today (IST), detail has `hr@x.com` and `+91 95394 94809` | `NEW` posting, one infopark source row, contacts `EMAIL hr@x.com`, `PHONE +919539494809` | N/A |
| Yesterday's job | Run at 05:30 IST on 04-11, row dated 03-11 | `NEW`: end of 03-11 IST ≥ runStart−24h | N/A |
| Two days old | Same run, row dated 02-11 | Emitted (inside 48h) and inserted `DROPPED(STALE)` | N/A |
| Window end | Page 2's rows all older than runStart−48h | Page 2 fetched, page 3 not; old rows not emitted, no detail fetches for them | N/A |
| Same email twice | Card span and mailto both `HR@X.com` | One `EMAIL hr@x.com` contact | N/A |
| No contacts | Detail page without email or phone | Posting stored with zero contacts | N/A |
| Detail fails | One detail URL returns 500 | That job skipped and counted; the others collected | Skipped count |
| List fails | Page 1 returns 503 or has no table | Source reported failed, nothing stored, no baseline | Error in the per-source result |
| Bad row | Row with an unreadable date or no details link | Row skipped and counted | N/A |
| Duplicate with contacts | Canonical posting from another source has no contacts; the Infopark duplicate has one | Contact added to the canonical posting | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/sourcing/source/NormalizedPosting.java` -- add `List<PublishedContact> publishedContacts` as the last component (`List.copyOf`, never null); remove the "not carried yet" javadoc note. Update every constructor call (Himalayas, Jobicy, tests) to pass `List.of()`.
- `backend/src/main/java/com/jobhunt/sourcing/source/` -- new `PublishedContact(ContactKind kind, String value)` record; new public enum `com.jobhunt.sourcing.ContactKind {EMAIL, PHONE}` (top level, so story 8's `contacts` module can use it).
- `backend/src/main/java/com/jobhunt/sourcing/source/HimalayasJobSource.java` -- model for the adapter: `@Component`, `NAME`, package-private constructor taking `Duration requestGap` (tests pass zero), `pause()`, cap warning. Mirror it; do not refactor it.
- `backend/src/main/java/com/jobhunt/sourcing/source/HtmlText.java` -- `toText(String html)`; reuse for the description (pass the cleaned job-box HTML).
- `backend/src/main/java/com/jobhunt/sourcing/source/SourceJson.java` -- `USER_AGENT`; reuse. JSON helpers don't apply.
- `backend/src/main/java/com/jobhunt/platform/http/OutboundHttp.java` -- follows redirects itself: `/company-jobs/details/378/26584` 301s to `/jobs/{company-slug}/{title-slug}`. `OutboundResponse.bodyAsString()` and `statusCode()`.
- `backend/src/main/java/com/jobhunt/platform/Ist.java` -- `ZONE`.
- `backend/src/main/java/com/jobhunt/sourcing/posting/PostingCollectionService.java` -- in `store`, save contacts for a new posting (after `postings.save`) and in `credit` for a duplicate; nothing for already-seen.
- `backend/src/main/java/com/jobhunt/sourcing/posting/` -- new `PostingContact` entity + repository (package-private, like `PostingSource`).
- `backend/src/main/resources/db/migration/V3__sourcing_posting_contacts.sql` -- new: `sourcing_posting_contact (id uuid pk, posting_id uuid not null references sourcing_posting(id), source_name text not null, kind text not null check in ('EMAIL','PHONE'), value text not null, first_seen_at timestamptz not null, unique (posting_id, kind, value))` plus an index on `posting_id`.
- Live captures of 2026-11-03 to trim into fixtures (keep head-less pages small; scrub nothing, all data is published by the companies):
  - `<scratchpad>/infopark/list1.html`, `list2.html` -- table `table.table`, rows `tbody tr` with 5 `td`: date `dd-MM-yyyy`, title, company, last date, `a[href]` to details. Pagination `ul.pagination a.page-link[href*=page=]`.
  - `.../infopark/job-26584.html`, `job-26577.html`, `job-26540.html` -- detail pages: company card `.carer-box .con` (`h4` company, `span` phone, `span` email); job box `.comp-job-deatiil .deatil-box` (`h4` title, text with `<br>`, then `div.contact` with a `mailto:`).
- `backend/src/test/java/com/jobhunt/sourcing/source/Fixtures.java`, `.../HimalayasTestSources.java` -- fixture loader and the zero-gap pattern to copy.
- `backend/src/test/java/com/jobhunt/sourcing/posting/PostingCollectionIT.java` -- add IT cases here (or a sibling IT) for contact storage and duplicate contacts.

## Tasks & Acceptance

**Execution:**
- [x] `backend/src/main/java/com/jobhunt/sourcing/ContactKind.java`, `.../source/PublishedContact.java`, `.../source/NormalizedPosting.java` -- add the contact types and component; fix all callers -- AD-2 field set.
- [x] `backend/src/main/resources/db/migration/V3__sourcing_posting_contacts.sql` -- new table -- storage.
- [x] `backend/src/main/java/com/jobhunt/sourcing/posting/PostingContact.java`, `PostingContactRepository.java`, `PostingCollectionService.java` -- persist contacts for new postings and duplicates, skipping ones already stored -- AD-20 input.
- [x] `backend/src/main/java/com/jobhunt/sourcing/source/InfoparkJobSource.java` -- the adapter per Boundaries -- CAP-1 Kochi.
- [x] `backend/src/test/resources/sources/infopark/*.html` -- trimmed fixtures: a list page in the window, a list page past the window, a last page without a next link, detail pages with card+mailto, without contacts, and without a job box.
- [x] `backend/src/test/java/com/jobhunt/sourcing/source/InfoparkJobSourceTest.java` -- every I/O row that the adapter alone decides, plus the request URLs actually made.
- [x] `PostingCollectionIT` -- contacts stored for a new posting, added on a duplicate, not repeated on re-collection.
- [x] `README.md` -- mention Infopark in the dev-trigger note.

**Acceptance Criteria:**
- Given the dev profile, when `POST /api/sourcing/collections` runs, then the report has an `infopark` entry alongside himalayas and jobicy.
- Given a full `./mvnw verify`, then all existing tests still pass and `ApplicationModules.verify()` is green.

## Design Notes

Only recent rows get detail fetches because the adapter can't ask the store which jobs are new (AD-2), and Infopark ids are sequential with stable dates: a row older than 48h can never be eligible, so skipping it loses nothing. About 20–40 jobs a day means about 25–45 requests a day.

`work_mode UNKNOWN` rather than parsing "Remote / On-site" from free text: the detail pages have no structured field, and scoring (story 6) reads the description anyway.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.

## Implementation Notes

- Planning: stories.yaml sets no spec checkpoint for story 4, and on 2026-11-04 the user asked to build stories 4–16 stopping only at 6, 7, 11 and 16, so this spec was approved without a stop. It is about 2,700 tokens, above the 1,600 guide; kept whole on the story 3 precedent (the user kept a 3,100-token spec).

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| E1 | Labelled card span ("Ph: …") dropped | low | All 3 live cards hold bare values; a prefix stripper adds a branch for markup never seen | reject |
| E2, B5 | 6–15 digit bound accepts a PIN code or date in a card span | low | Card spans observed hold only a phone and an email; no PIN or date appears there | reject |
| E3, E4, B4 | One phone stored in several forms ("+91 …", "0…", "(+91)") | low | Only Infopark publishes contacts today, and one card shows one form; canonical phone form belongs with story 8's regex extraction | reject |
| E5, B5 | `EMAIL` accepts a trailing dot ("hr@x.com.") | low | Real; the fix is a direct strip of trailing dots | patch |
| E6 | `mailto:` with `;`-separated addresses yields none | low | Real; splitting on `[,;]` is a direct correction | patch |
| E7, B3, V1 | No `.company-detail` → whole page scanned, so footer `mailto:` (Infopark's own) becomes an HR contact; untested | medium | `(main == null ? detail : main)`; no fixture has a chrome mailto | patch |
| E8, B3 | `mailto:` inside the description body is collected | false | Spec Boundaries name `mailto:` links as a structured source; only text scanning is excluded | reject |
| E9, V-other | List page redirected off-host is parsed, against the pre-redirect base | low | `getList` never checks `response.uri()`; fix mirrors `fetchDetail` | patch |
| E10, B9 | Old unparseable rows inflate `skipped` every Run | low | Row with a readable old date still added to `skipped`; reorder is direct | patch |
| E11 | Byte-identical bad rows collapse to one skip | low | Cosmetic count; never seen | reject |
| E12 | `postedDate` uses `td` not `> td` | low | Table rows have no nested cells; no reachable divergence | reject |
| E13 | Another `table.table` before the job table | maybe-false | Hypothetical layout; would at worst fail or zero the source, which B2's fix surfaces | reject |
| E14 | Concurrent collections race the contact unique constraint | low | Same exists-then-save shape as story 3's source rows; the dev endpoint is dev-only and story 5's Run lock serializes collections | reject |
| E15 | Redirect to another infopark.in page stores the wrong job | false | Every live details URL redirects to a different path (the slug); comparing paths would skip every job | reject |
| B1, V-other | Off-host redirect target is requested before the adapter sees it | low | True of platform `OutboundHttp` for all sources; preventing it needs a new platform redirect policy, and the harm is one GET with a generic UA | reject |
| B2 | Markup change (e.g. date format) → 0 postings, N skipped, reported success, baseline recorded | medium | Every row rejected → `skipped`, `allOld=false`, walks 5 pages, returns empty batch | patch |
| B6 | Detail pages of already-stored jobs refetched each Run | low | Spec Design Notes choose this: adapters can't ask the store (AD-2); about 40 requests a day | reject |
| B7 | Contacts kept for `DROPPED` postings | false | Dropped postings can be Restored (AD-3) and then need their contacts; the 90-day purge (story 8) covers this table | reject |
| B8a | Redundant `posting_id` index next to the unique constraint | low | The unique btree leads with `posting_id`; V3 is not yet applied to any kept database, so deleting the index is safe | patch |
| B8b | No `on delete cascade`, no `first_seen_at` index | false | Postings are never deleted (AD-17); the purge keys on last activity, not `first_seen_at` | reject |
| B10 | Unit test serves Simelabs' detail page for iLeaf's job 26576 | low | `serveTwoPages` mismatches `PostingCollectionIT.serveInfopark`; direct fixture swap | patch |
| B11 | Untested branches: off-host pagination, query/fragment links, 5-page warning, interrupt | low | Guard-only branches; the redirect skip is covered by V3's patch | reject |
| B12 | 5-page cutoff only logged | low | Same pattern as Himalayas and Jobicy; run health (story 5) is where truncation surfaces | reject |
| B13 | `publishedContacts` not deduplicated in the record; null gives a bare NPE | low | Sources dedupe; contract documented on the component | reject |
| B14 | Invisible U+00A0 literal; README line past 120 columns | low | Both direct corrections | patch |
| V2 | Card NBSP, multi-value split and digit bounds untested | gap | Pre-verified: removing either branch passes all tests | patch |
| V3 | Off-host detail redirect skip untested | gap | Pre-verified: `FakeOutboundHttp` always echoes the request URI | patch |
| V4 | Production 1s gap never exercised | gap | Pre-verified; same untested wiring as Himalayas | defer |
| V5 | Already-seen contacts rule masked by the exists check | gap | Pre-verified: identical re-served contacts hide a regression | patch |
