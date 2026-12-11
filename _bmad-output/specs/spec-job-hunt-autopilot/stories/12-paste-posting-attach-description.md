---
title: 'Paste a posting or attach a description'
type: 'feature'
created: '2026-11-05'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '6a6aefcb23fab94b24eba5ecf8404ca4911ff7e8'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Jobs the user finds through the LinkedIn, Naukri and Indeed checklist links never enter the app. A preliminary posting (title only) can't get a full score without its description. CAP-11 needs both handled within minutes, not at the next morning Run.

**Approach:** Add `PostingIntake` to `sourcing` (AD-2, AD-17). The user pastes a job, as an optional URL plus the fields and description they copied. It's stored through the same dedupe and credit path as collected postings, exempt from the 24h rule, then a targeted Run scores it, finds its contacts and drafts it right away (AD-13).

The user can also attach a full description to a preliminary posting, which uses the same targeted Run. A pasted job the app dropped earlier reports "seen earlier (reason)" and offers Restore.

## Boundaries & Constraints

**Always:**
- **Never fetch:** nothing in intake makes an HTTP request, whatever the URL (AD-9). Everything comes from what the user typed or pasted.
- **Paste input:**
  - **Fields:**
    - **Required:** title, company, and the description (the pasted text; it may be long, up to 50,000 characters).
    - **Optional:** URL (`http(s)` only, up to 2,000 characters), location, work mode (default UNKNOWN), salary text.
  - The description is stored as plain text, with whitespace normalized and HTML tags stripped if pasted.
- **Identity:**
  - **Source:** `source_name = paste`.
  - **`external_id`:** the SHA-256 of the normalized URL (lower-case scheme and host, no fragment, no trailing slash, tracking parameters `utm_*`, `trk`, `refId`, `trackingId`, `src` removed), or of the normalized description text (lower case, whitespace collapsed) when there's no URL.
  - **Links:** `url` and `apply_url` are the URL when given. A text-only paste has no URL: those columns, and its source row's `source_url`, may be null, for `paste` rows only (check constraint). The UI then shows no Apply or credit link for it.
- **Outcomes**, in this order:
  - **Already pasted:** `(paste, external_id)` already stored → `ALREADY_SEEN`, with that posting's id. A description given now that the posting lacks is attached, and attaching starts a targeted Run.
  - **Duplicate:** a normalized-key duplicate within 30 days (AD-17) → a `paste` source row is credited to the canonical posting.
    - If the canonical posting is `DROPPED`, it answers `SEEN_EARLIER`, naming the reason, and the UI offers Restore. Restore is the existing story 7 path.
    - If it is qualifying or `APPLIED`, it answers `ALREADY_LISTED`, with its id.
    - If it is `PRELIM_SCORED`, has no description and the paste has one: it attaches the description and answers `UPDATED`, with a targeted Run.
  - **New:** otherwise a new canonical posting is stored as `NEW` (never `STALE`: paste is exempt from AD-4) with `first_seen_at` = now, and the answer is `CREATED`. A targeted Run (trigger `PASTE`) starts for it.
- **Attach description:**
  - On a `PRELIM_SCORED` posting's detail page, the user pastes the full description. `sourcing.attachFullDescription` moves the posting to `NEW`, and a targeted Run (trigger `ATTACH`) starts for it.
  - 409 when the posting already has a description or isn't `PRELIM_SCORED`.
- **Runs:**
  - Endpoints: `POST /api/postings/intake` and `POST /api/postings/{id}/description`.
  - Both live in `pipeline`, next to Dismiss and Restore, because they start Runs. They answer 202 with the outcome, the posting id and the Run id when a Run started. A Run that can't be queued still answers 202, with a null Run id, as Restore does.
- **UI:**
  - An "Add a posting" page (`#/add`, in the nav) with the form. After submit it shows the outcome with a link to the posting. The posting page shows "Being processed…" and updates when the Run finishes, using the story 7 polling rule.
  - The posting detail of a `PRELIM_SCORED` posting has an "Attach the full description" box.
- **Credits:** a `paste` credit renders as "Added by you" with a link to the URL when there is one. The credit name for a pasted URL on an assisted site (linkedin.com, naukri.com, indeed.*) is that site's name ("Added by you from LinkedIn").
- **API types:** the OpenAPI snapshot and TS types are regenerated.

**Human decisions:**
- **Manual fields, no Claude:** the user has no paid key (2026-11-04), so intake uses fields the user fills in; no Claude extraction.
- **No checkpoints:** story 12 has none (stories.yaml), so this spec runs without a stop (user instruction, 2026-11-04).

**Never:**
- Fetching any pasted URL.
- Claude extraction.
- Editing a stored posting's fields other than attaching a missing description.
- Pasting on behalf of anyone else.
- Bulk import.
- Browser extensions.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| New with URL | URL `https://www.linkedin.com/jobs/view/123?trk=x`, title, company, description | `CREATED`, posting `NEW`, credit "Added by you from LinkedIn", targeted Run → scored → contacts → drafted | N/A |
| No HTTP | Any paste | `OutboundHttp` receives no request | N/A |
| Old job | Same, description says "posted 3 weeks ago" | Still `NEW` (exempt), scored | N/A |
| Same URL again | Same URL with a different `utm_source` | `ALREADY_SEEN`, same posting | N/A |
| Text only | No URL | `external_id` = hash of normalized text; url null; no Apply link | N/A |
| Same text again | Same text with different spacing | `ALREADY_SEEN` | N/A |
| Duplicate of collected | Same company/title/location as a `DRAFTED` Infopark posting | `ALREADY_LISTED`; a `paste` credit added | N/A |
| Seen earlier | Duplicate of a `DROPPED(BELOW_THRESHOLD)` posting | `SEEN_EARLIER` "below threshold", Restore offered | N/A |
| Fills a prelim | Duplicate of a `PRELIM_SCORED` posting without description | Description attached, `UPDATED`, targeted Run → full score | N/A |
| Attach | Attach on a `PRELIM_SCORED` posting | `NEW` → targeted Run → `SCORED` or dropped by the full score | N/A |
| Attach twice | Posting already has a description | 409 | `ProblemDetail` |
| Missing fields | No title, or empty description | 400 | `ProblemDetail` |
| Bad URL | `ftp://x` or `javascript:` | 400 | `ProblemDetail` |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/sourcing/posting/PostingCollectionService.java` -- `store`/`canonicalFor`/`credit`: reuse the dedupe and credit logic for intake (extract a shared method rather than duplicating); intake skips eligibility (always `NEW`) and baselines.
- `backend/src/main/java/com/jobhunt/sourcing/source/NormalizedPosting.java` -- `url`/`applyUrl` must allow null for `paste` (or intake builds the posting through a sibling path); keep every collected source's validation unchanged.
- `backend/src/main/java/com/jobhunt/sourcing/source/HtmlText.java` -- strip tags from pasted HTML.
- `backend/src/main/java/com/jobhunt/sourcing/PostingStages.java` -- `attachFullDescription`; the duplicate-with-description path already calls it for collected duplicates.
- `backend/src/main/java/com/jobhunt/platform/http/AssistedSiteDenylist.java` -- reuse its host list to name the site of a pasted assisted URL (no request is made).
- `backend/src/main/java/com/jobhunt/pipeline/run/PostingActionsController.java`, `pipeline/RunTrigger.java`, `Runs.startTargeted` -- add the intake and attach endpoints here; triggers `PASTE`, `ATTACH` (widen the `pipeline_run.trigger` check).
- `backend/src/main/java/com/jobhunt/inbox/postings/*`, `frontend/src/PostingSummary.tsx` (credits), `PostingDetail.tsx`, `App.tsx` (routes, nav) -- new `AddPosting.tsx` (`#/add`), attach box, credit label, null-URL handling.
- `backend/src/main/resources/db/migration/` -- new `V13__sourcing_paste_intake.sql`: make `sourcing_posting.url`, `apply_url` and `sourcing_posting_source.source_url` nullable with checks that only `paste`-only postings may lack them (posting: null url only if its first source row is `paste` — enforce at least on the source row; document the posting rule in the service); widen the trigger check. Never edit V1–V12.

## Tasks & Acceptance

**Execution:**
- [x] `V13__sourcing_paste_intake.sql`.
- [x] `sourcing` `PostingIntake` (normalize, identity, dedupe, store) + tests.
- [x] `pipeline` intake and attach endpoints with targeted Runs.
- [x] Inbox/credits/null-URL handling; frontend Add page, attach box; OpenAPI + types.
- [x] Tests: unit tests for URL and text normalization and hashing; IT for every matrix row through HTTP, awaiting the targeted Run and asserting stages through `DRAFTED` where contacts exist; a test that intake makes no outbound request; existing suites green.
- [x] `README.md`.

**Acceptance Criteria:**
- Given the daily app, when the user pastes a job from a LinkedIn checklist link, then within a minute it appears scored, with contacts found in its text and a draft when an email is present.
- Given `./mvnw verify` and the frontend build/lint, then all pass.

## Design Notes

URL normalization drops tracking parameters so the same job copied twice from different LinkedIn pages is one posting; text hashing collapses whitespace so re-pasting the same description is idempotent even when line breaks differ.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: no checkpoints for story 12; approved without a stop per the user's 2026-11-04 instruction.
- Implementation:
  - Dedupe and credit were extracted from `PostingCollectionService` into `PostingStore`, shared with `PostingIntakeService`. `credit` now reports whether it attached a description.
  - A duplicate whose canonical posting is `NEW` with no description also gets the description and answers `UPDATED` with a Run. `UPDATED` and its Run are given only when the paste left the posting `NEW`; any other non-dropped duplicate answers `ALREADY_LISTED`.
  - The attach endpoint uses a new compare-and-set, `PostingStages.attachFullDescriptionIfPreliminary`, guarded by `PRELIM_SCORED` and a missing description. Its answer reuses the intake shape, with `outcome = UPDATED`.
  - Both answers also carry `stage` and `dropReason`, so the UI can offer Restore.
  - Credits: `PostingCredit` and `InboxCredit` gained a nullable `site` (the assisted-site name, from `AssistedSiteDenylist.siteName`), and `sourceUrl` became nullable. `InboxPostingDetail.applyUrl` became nullable.
  - Drafting's "(posted on …)" names a paste's assisted site, or no site at all, never "Paste".
  - Polling: the posting page polls only when this tab received a Run id for the posting (paste, attach or Restore), for up to 10 minutes after that, using the browser's clock. It polls while the posting is `NEW`, or while it is `SCORED` or `CONTACTS_READY` and `InboxPostingDetail.runActive` is true; `runActive` was added for this.
  - Review fixes:
    - A text-only paste's identity hashes the normalized company, title and description together.
    - LinkedIn and Indeed job URLs are canonicalized for identity only.
    - Pasted URLs are encoded before parsing (IDN host, underscores allowed, illegal characters percent-encoded), and the encoded form is the stored link.
    - A paste with no location matches on company and title, newest first.
    - Only a unique violation (23505) is retried; a second one answers 409.
    - The 50,000 limit is judged after HTML stripping.
    - The attach resets `attempts` and `last_error`.
  - Limits not given by the spec: title, company and location up to 300 characters, salary text up to 200 (400 beyond). Location is stored as `""` when not given. The frontend has no `maxLength` on the URL or description; a counter and a message block submitting when over the limit.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B1 | Text-only pastes keyed by description alone: two roles sharing a recruiter's description collide | medium | Second paste comes back `ALREADY_SEEN` and the form clears; "normalized text" read as company + title + description | patch |
| B3 | A paste with no location never matches the collected copy | medium | Dedupe key has `''` for location; with a blank paste location, match on company and title | patch |
| B13 | Same LinkedIn job from `/jobs/view/…-<id>` and `?currentJobId=<id>` gets two ids | low | Direct: canonicalize LinkedIn job ids and Indeed `jk` | patch |
| B2 | Input discarded on a duplicate, silently | low | The UI should say the existing posting was kept | patch (UI text) |
| B4, E6, E7, E8 | "Being processed…" when no Run was queued; `runActive` true for any Run; clock skew | low | Poll only when this tab got a Run id | patch |
| B5 | A queued Run that never starts still returns its id | low | Same as story 7 E4: the posting waits for the next full Run | reject |
| B6, E2 | `UPDATED` says "had only a preliminary score" for a `NEW` canonical | low | Wording fix | patch |
| B7 | Attach moves to `NEW` without resetting attempts | low | Every other move to `NEW` resets them | patch |
| B8, E1 | Retry catches every integrity error and a second failure is a 500 | low | Catch only unique violations; second failure → 409 | patch |
| B8b | Two pastes, or a paste during collection, can create two canonicals | low | Needs a cross-module lock; rare for one user | reject |
| B9 | No-fetch test checks direct dependencies only | low | Reword the claim | patch (docs) |
| B11, E5 | `maxLength` silently truncates; HTML length checked before stripping | low | Direct | patch |
| B12 | Site name recomputed per read; no test that site names cover the denylist | low | Add the coverage test | patch (test) |
| B14 | Misleading info log; hand-copied `allowableValues` | low | Direct | patch |
| E3 | Attach races an in-flight prelim score | maybe-false | The scoring claim holds the row lock, so the attach waits and then sees `PRELIM_SCORED` | reject |
| E4 | IDN, underscore and unencoded URLs rejected | low | Browser-copied links refused; encode first | patch |
| E9 | Re-pasting a pasted job the app dropped doesn't show the reason or offer Restore | low | The answer carries stage and reason; UI fix | patch |
| B10, V1 | No test that text-only and non-assisted pastes draft without "(posted on" | gap | Pre-verified | patch |
| V2 | Duplicate of a `NEW` canonical unpinned | gap | Pre-verified | patch |
| V3 | Concurrent identical pastes untested | gap | Pre-verified | patch |
| V4 | `runActive` true never asserted | gap | Pre-verified; moot after the B4 change unless kept | patch |
| V5 | Field length limits unpinned | gap | Pre-verified | patch |
| B10b | Frontend untested | gap | No frontend harness (deferred since story 7) | defer |
