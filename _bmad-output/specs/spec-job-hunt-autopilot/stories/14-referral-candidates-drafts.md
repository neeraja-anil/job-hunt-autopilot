---
title: 'Referral candidates and drafts'
type: 'feature'
created: '2026-11-05'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '7a5aa28ca765f5b6ad6c1540f39c3b435e650296'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/message-templates.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** A referral raises the user's chances, but the app gives no help finding someone at the company or writing to them. CAP-6 needs three things:
- LinkedIn search links for employees who could refer the user;
- a record of the people the user picks;
- for each person, a ready connection note of 199 characters or fewer and a follow-up message.

**Approach:**
- **`contacts` (AD-20)** owns the employee-search links, referral candidates (name, role, profile link) and their sent state.
- **`drafting` (AD-11)** writes each candidate's note and message on demand from the trusted templates in `message-templates.md` §2 and §3. These drafts aren't a pipeline stage.
- **Engines:** the free engine (no key, the user's default) fills the templates with profile facts. Claude writes only the match-point bridge, and only when a key is set. Placeholders are shortened to fit the 199-character limit, and a word is never cut.
- **Tracker:** gets a referral-state filter.

## Boundaries & Constraints

**Always:**
- **Employee-search links:** built at read time and never fetched (AD-9). For each qualifying posting there are two LinkedIn people-search links, each using `PeopleSearchLinks`' quoted company name:
  - **"People you know there":** keywords = company, `network=["F","S"]`.
  - **"Engineers there":** keywords = company + `("software engineer" OR developer OR backend OR "full stack")`.
- **Candidates** (`contacts`):
  - **Fields:** name (required), role, LinkedIn profile URL (an https `linkedin.com` link, optional), notes. They can be added, edited and deleted per qualifying or applied posting.
  - **State:** one of `PICKED → NOTE_SENT → CONNECTED → MESSAGE_SENT → REFERRED`, or `DECLINED`.
    - The user sets the state; any state can be set from any state.
    - Each change records its time.
  - **Activity:** each write counts as contact activity for the posting (`ContactActivity`).
- **Drafts** (`drafting`, on demand: generated when a candidate is added, and regenerated on request):
  - **Note:** template §2 verbatim, filling `{first_name}`, `{role_title}` and `{company}`. It must be at most **199 characters**.
    - **Shortening order:** first the company (legal suffixes, then anything after " - ", "|" or "("). Then the role title (anything after " - ", "|" or "(", then trailing words, whole words only, never mid-word). Then `{first_name}` becomes "there".
    - **Failure:** if it still doesn't fit, the draft fails with "The note can't fit in 199 characters; edit it by hand".
  - **Message:** template §3 verbatim, filling:
    - `{first_name}`, `{role_title}`, `{company}`;
    - `{job_url}`: the posting's URL, or its apply URL; for a text-only paste, "the posting";
    - `{job_id}`: the first credit's external id. For a text-only paste, whose id is a hash, it is "not listed";
    - `{match_point_1}`: one sentence, built as in story 11. The free engine uses the best-matching fact, with "You're looking for <skills>: <fact text>". The Claude engine uses Claude's grounded bridge with the fact text, under the same grounding rejections.
  - **Checks**, the story 11 checks applied to both drafts: no pay words, no unfilled placeholders, and "can join immediately" is not required, since these templates don't contain it. Template and engine text are checked, not posting text.
  - **Storage:** `generated_note`, `generated_message` (immutable, with `{first_name}` stored unfilled and filled at read time from the current candidate name), `edited_note`, `edited_message`, the engine, the profile version and the fact id.
  - **Edits:** the user edits the note and message or resets them. An edited note longer than 199 characters is refused with a 400.
  - **UI:** each candidate row shows its note and message with a copy button, a character count for the note, the state selector and an Open profile link. There is no sending: the user pastes them into LinkedIn.
- **Tracker:**
  - A "Referral state" filter: `requested` means the posting has a candidate in `NOTE_SENT`, `CONNECTED` or `MESSAGE_SENT`; `referred` means one is in `REFERRED`.
  - Each tracker row shows a small referral badge.
  - This is read through `contacts`' public query API.
- **Retention (DPDP, 90 days):** candidates are personal data.
  - Contacts retention deletes a posting's candidates together with its contacts.
  - The drafting retention job clears the edited note and message of deleted candidates; generated drafts hold no name.
  - The detail page says when candidates were removed after 90 days.
- **Morning view:** the posting detail gets a "Referrals" section: the two search links, an add-candidate form, and the candidate list with their drafts.
- **API types:** the OpenAPI snapshot and TS types are regenerated.

**Human decisions:**
- **No paid key (2026-11-04):** the free engine is the default. Claude is used only for the match-point bridge, and only when a key is set.
- **No checkpoints:** story 14 has none (stories.yaml), so this spec runs without a stop (user instruction, 2026-11-04).

**Never:**
- Any request to LinkedIn.
- Scraping profiles.
- Sending messages.
- Changing application status automatically from referral state (the user sets it).
- Template text changes other than placeholders.
- Cutting a word to fit the note.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Links | `DRAFTED` posting at "ThoughtMinds System Pvt Ltd" | Two people-search URLs with `"ThoughtMinds System"`; network link has `network=["F","S"]` | N/A |
| Add candidate | Name "Rahul Menon", role "Senior Engineer", profile `https://www.linkedin.com/in/rahul` | Candidate `PICKED`; note and message drafted | 400 on bad link |
| Short note | Role "Java Developer", company "Acme" | Note ≤199 with full names | N/A |
| Long note | Role "Senior Backend Engineer - Java | Immediate Joiner", company "ThoughtMinds System Pvt Ltd" | Role shortened to "Senior Backend Engineer", company "ThoughtMinds System"; ≤199; no cut word | N/A |
| Can't fit | Role of 150 characters with no separators | Trailing whole words dropped until it fits, or the failure message | N/A |
| Message | Same posting | §3 with the job URL, job id `26584`, one match point | N/A |
| Text-only paste | Posting from a text-only paste | `{job_url}` "the posting", `{job_id}` "not listed" | N/A |
| Rename | Candidate renamed "Rahul M." | Note and message greet "Hi Rahul," (first word) | N/A |
| Edit too long | Edited note of 210 characters | 400 | `ProblemDetail` |
| State | Set `NOTE_SENT` | Saved with its time; tracker filter `requested` lists the application | N/A |
| Not qualifying | Add a candidate to a `DROPPED` posting | 409 | `ProblemDetail` |
| Retention | Posting contacts purged at 90 days | Candidates deleted; edited drafts cleared; detail says removed | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/contacts/query/PeopleSearchLinks.java` -- `searchName`, `url`, encoding; add the two referral links (the `network` parameter must be URL-encoded JSON).
- `backend/src/main/java/com/jobhunt/contacts/user/*`, `store/ContactStore.java`, `retention/ContactRetention.java`, `ContactQueries.java`, `ContactActivity.java` -- patterns for candidate endpoints, store, retention (delete candidates with contacts), and a public query (`referralState(postingIds)`, candidates per posting) for inbox and tracking.
- `backend/src/main/java/com/jobhunt/drafting/engine/*` (`FreeEngine`, `ClaudeEngine`, `FirstNames`), `template/*` (`DraftTemplate`, `DraftChecks`), `user/DraftReading.java`, `retention/*` -- reuse fact ranking, grounding, first-name rules, checks, read-time name filling and edit retention. Add `templates/referral-note.txt` and `referral-message.txt` copied verbatim from §2/§3 (with a test comparing them to `message-templates.md`).
- `backend/src/main/java/com/jobhunt/sourcing/` -- posting fields and first credit (url, external id, source) via existing queries.
- `backend/src/main/java/com/jobhunt/tracking/store/ApplicationSearch.java`, `ApplicationFilter.java` -- referral filter; tracking may depend on contacts (read the referral state through its public API; filter in SQL by posting ids it returns, or join on a view — keep module boundaries).
- `backend/src/main/java/com/jobhunt/inbox/postings/*`, `frontend/src/PostingDetail.tsx`, `Contacts.tsx`, `Draft.tsx`, `Tracker.tsx` -- Referrals section, tracker filter and badge.
- `backend/src/main/resources/db/migration/` -- new `V15__referrals.sql`: `contacts_referral_candidate` (posting_id, name, role, profile_url, notes, state check, state_changed_at, created_at, updated_at), `drafting_referral_draft` (candidate_id unique, generated fields immutable via trigger, edited fields, engine, profile_version, fact_id). Never edit V1–V14.

## Tasks & Acceptance

**Execution:**
- [x] `V15__referrals.sql`.
- [x] `contacts`: referral links, candidate CRUD + state, retention, public queries.
- [x] `drafting`: templates, note fitting, message, engines, storage, edit/reset endpoints, retention of edits.
- [x] `tracking` referral filter; inbox Referrals section; frontend; OpenAPI + types.
- [x] Tests: unit tests for note fitting (every shortening step, never cuts a word, 199 boundary), templates verbatim, placeholders; ITs for every matrix row through HTTP; retention; existing suites green.
- [x] `README.md`.

**Acceptance Criteria:**
- Given the daily app, when the user opens a qualifying posting, searches the "Engineers there" link, and adds the person they found, then a note of 199 characters or fewer and a follow-up message appear ready to copy.
- Given `./mvnw verify` and the frontend build/lint, then all pass.

## Design Notes

The note is fitted by shortening placeholder values, never the template, because the template is the user's approved wording (AD-11); the order (company noise first, first name last) keeps the most personal part longest.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: no checkpoints for story 14; approved without a stop per the user's 2026-11-04 instruction.

## Spec Change Log

## Review Triage Log

Iteration 0 (blind, edge-case, verification-gap):

| # | Source | Finding | Verdict | Evidence | Route |
|---|--------|---------|---------|----------|-------|
| 1 | edge | `ReferralNotes.tidy` strips trailing `+`/`.` attached to a word | medium | `withoutLastWord("Senior C++ Developer")` → "Senior C++" → `TRAILING_PUNCTUATION` `[\s,;:/&+\-–—.]+$` → "Senior C": cuts a word (spec Never) | patch |
| 2 | edge | Legal form before a separator ("Acme Pvt Ltd (India)") survives | low | step 1 runs before step 2 only, so "Acme Pvt Ltd" remains and the role is shortened needlessly; one-line re-strip | patch |
| 3 | blind | Delete confirm says "Their note and message go too" | low | edits stay until the daily `DraftEditRetention` run; wording correction | patch |
| 4 | gap | `progressOf` order and the `requested` state set untested (mixed states, CONNECTED/MESSAGE_SENT, PICKED/DECLINED badges) | low | pre-verified by gap layer | patch |
| 5 | gap + blind | 409 on edit/state/delete/draft/save/reset after the posting leaves qualifying untested; read-only list not asserted | low | pre-verified; only add is tested | patch |
| 6 | gap | `candidatesRemoved` conditions untested (contacts-only purge; activity leaving zero candidates) | low | pre-verified; the "new activity" assertion passes regardless | patch |
| 7 | gap | Draft failure path (201 + no draft, 422 on draft again) never exercised | low | pre-verified | patch |
| 8 | gap-other | Claude bridge with a pay word fails the checks instead of falling back | low | true (`ungrounded` checks numbers/skills only), but the system prompt forbids pay and it is covered by #7's test; fix adds a branch | reject |
| 9 | blind | Referral Claude calls not counted toward any cap | low | AD per-Run cap covers Runs only; these are user-clicked, one call each, and only with a key the user does not have | reject |
| 10 | blind | Delete refused (409) once the posting is not open; data waits for retention | low | matches intent ("added, edited and deleted per qualifying or applied posting") and the 90-day DPDP decision | reject |
| 11 | blind | Orphaned referral draft rows never deleted | low | no personal data (generated text has no name); nothing deletes `sourcing_posting`; spec says edits are cleared | reject |
| 12 | blind + edge | Read-time `{first_name}` fill re-fills posting values containing `{…}` | low | needs a posting title/company literally containing `{first_name}`; fix is a redesign | reject |
| 13 | blind | Tracker filter and badge use different rules | false | filter is exactly the spec's definition ("has a candidate in NOTE_SENT, CONNECTED or MESSAGE_SENT") | reject |
| 14 | blind | Draft failure reason not shown after add | low | only pay-word failures reach it; "Draft" then shows the 422 detail | reject |
| 15 | blind + edge | Concurrent drafts → unique violation 500; concurrent save lost | low | UI disables buttons while busy; needs two tabs racing; fix adds handling | reject |
| 16 | blind | Profile link accepts any linkedin.com path | low | spec asks for "an https linkedin.com link"; user-typed, opened only by the user | reject |
| 17 | blind | openapi.json missing from the diff | false | excluded from the review diff on purpose; it is modified in the tree and the snapshot test passes | reject |
| 18 | blind | Multi-line notes lost in UI | low | the UI input cannot produce newlines; only raw API calls can | reject |
| 19 | blind | Message can't be saved alone when the note didn't fit | low | the user must write the note by hand anyway (spec failure text) | reject |
| 20 | blind | Referral filter not kept in the URL hash | false | no tracker filter except `reply` is in the hash; consistent | reject |
| 21 | blind | Dead PICKED/DECLINED branches in `postingsWithReferral` | false | required for an exhaustive switch over `ReferralProgress` | reject |
| 22 | edge | "Draft again" drops unsaved textarea edits without a prompt | low | regenerate is an explicit replace; lifting dirty state adds complexity | reject |
| 23 | edge | Same-state PUT doesn't touch activity | false | a no-op is not a write | reject |
| 24 | edge | Can't-fit stores a draft with `note_problem` instead of failing | false | the note fails with the spec's text; matrix row allows "or the failure message"; the message is still useful | reject |
