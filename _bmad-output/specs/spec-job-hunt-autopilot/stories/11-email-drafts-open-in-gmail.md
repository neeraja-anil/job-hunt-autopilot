---
title: 'Email drafts and Open in Gmail'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'de6986a8d295b3f573712bda6af9da9a87b8f946'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/message-templates.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** For a qualifying posting with a contact, the user still has to write the application email by hand. CAP-5 needs a draft ready for every fully scored posting, and one click that opens Gmail compose with the recipient, subject and body filled in. That click records the application as Applied with the chosen resume. The app itself never sends anything (AD-7).

**Approach:**
- **A drafting step:** added to every Run after contacts (AD-3, AD-11). It turns each `CONTACTS_READY` posting into an email draft from the trusted application-email template, then moves the posting to `DRAFTED`.
- **Two engines:**
  - **Free (no key):** a deterministic engine chooses the facts (the user's no-key decision, 2026-11-04).
  - **Claude:** when a key is set, Claude Opus 5.5 instead returns only fact ids, bridge sentences, the first name and the location line. The code inserts the canonical facts and rejects anything ungrounded.
- **Editing and sending:** the user edits the draft on the posting page, picks a resume, and clicks Open in Gmail. That calls the single entry point `POST /api/tracking/applications/from-draft`, which is idempotent.

## Boundaries & Constraints

**Always:**
- **Template:**
  - The subject and body are `message-templates.md` §1, copied verbatim into `drafting`'s trusted templates (`src/main/resources/templates/application-email.txt`).
  - Only these placeholders are filled: `{role_title}`, `{company}`, `{first_name}`, `{posted_on_source}`, `{match_point_1}`, `{match_point_2}`, `{location_line}`, `{signature}`.
  - The rest of the text is never changed by code or Claude.
- **Match points:** at most two. Each is "<bridge sentence> <the fact's canonical text from the profile>", and its fact must be one of the profile's `facts`.
  - **Free engine:** it ranks facts by how many of the posting's matched skills (the keyword engine's `skills` found in the description) appear in the fact text. Ties go to the profile order, and the top two are used. The bridge is "You're looking for <up to 3 matched skills>:". With no match, it uses the `java-spring` and `rest-microservices` facts with the bridge "Relevant experience:".
  - **Claude engine:** Claude (`LlmUse.DRAFTING`) returns only `{fact_id, requirement_text, bridge_sentence}` ×≤2, `first_name` and `location_line`, as structured output.
  - **Rejection (Claude engine):** the draft is rejected, counting as a failed attempt, when:
    - a fact id is unknown;
    - a bridge sentence contains a number, or a profile skill word, that isn't in the fact it cites;
    - `first_name` isn't a word of the recorded contact's name;
    - `location_line` isn't one of the allowed lines below.
- **Other placeholders:**
  - `{first_name}`: the first word of the first contact with a name, otherwise "Hiring Team".
  - `{posted_on_source}`: " (posted on <first credit's source label>)", or empty.
  - `{location_line}`, from work mode and location:
    - REMOTE → "open to remote work";
    - HYBRID in a profile city → "happy to work hybrid from <city>";
    - ONSITE in Kochi → "happy to work from the Kochi office";
    - ONSITE elsewhere → "open to relocating to <city>";
    - UNKNOWN → "open to remote, hybrid or on-site work".
  - `{signature}`: the profile's optional new `signature` lines (blank when absent). It is never sent to Claude.
- **Checks on every draft (both engines):**
  - It must contain "can join immediately".
  - It must not contain "salary", "CTC", "LPA" or "₹", case-insensitive.
  - Every `{…}` must be filled.
  - A failed check counts as a failed attempt; three failures → `NEEDS_ATTENTION`.
- **The step:**
  - It claims `CONTACTS_READY` postings with `FOR UPDATE SKIP LOCKED`, one transaction per posting.
  - It stores the draft (`generated_body`, `generated_subject`, immutable; `edited_subject` and `edited_body` nullable and owned by the user; `profile_version`; `engine`; the fact ids used), then advances `CONTACTS_READY → DRAFTED`.
  - Each attempt writes a step row (`DRAFTING`) and a summary row.
  - The Claude engine follows the scoring rules for the call cap, a missing key, and token accounting.
- **Editing:** on the posting page the user edits the subject and body (saved to the `edited_*` fields) or resets them to the generated text. Compose uses the edited text when present, otherwise the generated text.
- **From-draft** (`POST /api/tracking/applications/from-draft {draftId, resumeHash}`, owned by `tracking`):
  - **Idempotent:** a second call for a draft whose application is still open returns the same application and compose URL. The application stores `draft_id`, unique among non-terminal applications.
  - **Records the application:** it creates the application (status Applied, channel EMAIL, the chosen resume, the posting's details and current contact) and moves the posting to `APPLIED`.
  - **Contact email:** it answers 409 when the posting has no contact email.
- **The compose URL:**
  - It is `https://mail.google.com/mail/?view=cm&fs=1&to=<email>&su=<subject>&body=<body>`, built at click time from the posting's current first contact email.
  - When the encoded body is longer than 1,800 characters, the URL has no `body` and the response flags `copyBody`. The UI then copies the body to the clipboard and tells the user to paste it.
- **Undo applied:**
  - On an application made from a draft, while its status is still Applied, it appends a Withdrawn row (note "Undo applied").
  - The draft can then be used again. The posting stays `APPLIED`.
- **UI:**
  - The posting page's Draft section has the subject, the body (textarea), Save, Reset, a resume picker (defaulting to the latest, with an Open link), and Open in Gmail.
  - Open in Gmail is disabled with a reason when there is no contact email or no resume. It opens Gmail in a new tab.
  - After a send, the page shows "Applied <date>" with a link to the tracker, and Undo applied.
- **No sending:** there is no SMTP or `Transport` code anywhere; ArchUnit already bans it. The OpenAPI snapshot and types are regenerated.

**Human decisions:**
- **No paid key (2026-11-04):** drafts use the free fact-matching engine. Claude tailoring is used only when a key is set.
- **Spec checkpoint (user, 2026-11-05):** approved as written.
- **Signature (user, 2026-11-05):** `candidate-profile.yaml` gains an optional `signature` list of lines (e.g. phone, LinkedIn URL) that fills `{signature}`; it is inserted by code and never sent to Claude. Absent or empty means the email ends at the candidate's name.
- Done checkpoint after review: stories.yaml `done_checkpoint: true`.

**Never:**
- Sending email.
- Recipients baked into the draft.
- Salary or CTC mentions.
- Any change to the template text other than its placeholders.
- Claude choosing the wording outside its bridge sentences.
- Referral notes or messages (story 14).
- Drafts for `PRELIM_SCORED` postings.
- Attaching the resume: the user attaches it in Gmail.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Free draft | `CONTACTS_READY` "Senior Backend Engineer - Java" at ThoughtMinds, description with Spring Boot, Kafka, REST; contact email only | Draft: "Hi Hiring Team,", match points from `java-spring` and `messaging`/`rest-microservices` with bridges naming matched skills; posting `DRAFTED` | N/A |
| Named contact | User contact "Anu Mathew", role TA | "Hi Anu," | N/A |
| Location lines | REMOTE / HYBRID Bangalore / ONSITE Kochi / ONSITE Pune / UNKNOWN | The five lines in Boundaries | N/A |
| Checks | Generated body missing "can join immediately" (template edited wrongly) | Attempt failed; third → `NEEDS_ATTENTION` | Step row error |
| Claude ungrounded | Claude cites fact id "kubernetes" or a bridge with "5 years" not in the fact | Rejected; failed attempt | N/A |
| Edit | User edits the body and saves | `edited_body` stored; compose uses it | N/A |
| Open in Gmail | Draft, contact `hr@x.com`, resume chosen | Application Applied (EMAIL, resume), posting `APPLIED`, compose URL with to/su/body | N/A |
| Twice | Same click again | Same application and URL, no new row | N/A |
| No email | Only a phone contact | 409; button disabled with the reason | `ProblemDetail` |
| Long body | Encoded body > 1,800 chars | URL without body, `copyBody: true`; UI copies | N/A |
| Contact changed | Contact email edited after drafting | Compose uses the new email | N/A |
| Undo | Undo applied on Applied | Withdrawn row; from-draft makes a new application | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/drafting/package-info.java` -- deps `sourcing`, `contacts`, `profile`; add `scoring` if the matched-skill list or score kind is needed (read through `ScoreQueries`), else reuse the profile's `keyword_scoring.skills` directly. Public API (`Drafts`, `DraftCompose`) for pipeline and tracking.
- `backend/src/main/java/com/jobhunt/scoring/score/KeywordScorer.java`, `Prefilter.java` -- whole-word/case rules for matching skills in the description (reuse via a small public helper rather than duplicating; or copy the matching rules into drafting with a test pinning equality).
- `backend/src/main/java/com/jobhunt/scoring/score/ClaudeScorer.java`, `platform/llm/AnthropicLlmAdapter.java`, `LlmProperties` -- the Claude call pattern; `LlmUse.DRAFTING` model `claude-opus-5-5`. Per the Claude API guidance, Opus 5.5 requests should opt into server-side refusal fallbacks (`fallbacks: "default"` with the `server-side-fallback-2026-07-01` beta) — check the SDK for the builder; if not exposed in 3.2.0, treat a refusal as a failed attempt and note it.
- `backend/src/main/java/com/jobhunt/contacts/ContactQueries.java` -- contacts (name, email) at draft and compose time.
- `backend/src/main/java/com/jobhunt/sourcing/` -- claim `CONTACTS_READY` (mirror `claimScored`), credits for `{posted_on_source}`.
- `backend/src/main/java/com/jobhunt/pipeline/run/ContactsStep.java`, `RunExecutor.java`, `Step.java` -- add `DraftingStep` after contacts.
- `backend/src/main/java/com/jobhunt/tracking/user/ApplicationService.java`, `store/ApplicationStore.java` -- from-draft creation, `draft_id`, undo; reuse Mark-as-applied's posting prefill and `markApplied`.
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java`, `profile/internal/ProfileYaml.java` -- optional `signature` list (validated non-blank lines, max 5); add an empty `signature:` example (commented) to `config/candidate-profile.yaml` and the test copy.
- `backend/src/main/resources/db/migration/` -- new `V12__drafting_drafts.sql`: `drafting_draft` (unique posting_id, immutable generated fields enforced by trigger), `tracking_application.draft_id` + partial unique index, `pipeline_run_step.step` += `DRAFTING`. Never edit V1–V11.
- `frontend/src/PostingDetail.tsx`, `Contacts.tsx`, `resumes.ts`, `ApplicationDetail.tsx` -- Draft section, resume picker, Open in Gmail, clipboard fallback, Undo.

## Tasks & Acceptance

**Execution:**
- [x] `V12__drafting_drafts.sql`.
- [x] `drafting/**`: template loader, free engine, Claude engine with grounding checks, draft checks, step service, edit endpoints, compose builder.
- [x] `pipeline` `DraftingStep`; `sourcing` claim; `tracking` from-draft + undo.
- [x] Frontend Draft section; OpenAPI + types.
- [x] Tests: unit tests for placeholder filling, location lines, fact ranking, checks, grounding rejection, compose URL encoding and the 1,800 limit; ITs for every matrix row through the Run and HTTP; existing suites green.
- [x] `README.md`.

**Acceptance Criteria:**
- Given the daily instance without a key, when a Run reaches a `CONTACTS_READY` posting with an email, then the posting page shows a draft, and Open in Gmail opens compose prefilled and records the application.
- Given `./mvnw verify` and the frontend build/lint, then all pass; no test calls the real API.

## Design Notes

The template stays the only source of wording: engines supply placeholder values, and the checks run on the final text, so a wrong template edit, a bad Claude answer and a code bug all fail the same way instead of reaching Gmail.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: about 3,900 tokens, above the 1,600 guide; kept whole as for earlier stories (one user goal: draft → compose → record).
- **Skill matching is shared, not copied:** `drafting` may not depend on `scoring` (the spine graph, pinned by `ModularityTests`), so the keyword scorer's whole-word/case rules moved into `profile.SkillMatcher`, which `KeywordScorer` now delegates to (its tests unchanged and green) and both drafting engines use.
- **Refusal fallbacks:** SDK 3.2.0 exposes `fallbacks` only on the beta Messages API (`BetaFallbacksParam.ofDefault()` + `AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01`). `AnthropicLlmAdapter` now sends requests for fallback-capable models (`claude-opus-5-5`, `claude-opus-5`, `claude-fable-5-1`, `claude-sonnet-5-5`; so drafting and extraction, not Haiku scoring) through `client.beta().messages()` and reads the answer after the last fallback block; a refusal that still stands is an `LlmException` (a failed attempt). Unit-tested on the request shape and a fallback response; never exercised against the real API. Drafting `max-tokens` raised to 16000 (Opus 5.5 always thinks).
- **Call cap:** one per-Run cap (`jobhunt.scoring.max-llm-calls-per-run`): `DraftingStep` passes the Run's `llm_calls` so far, and drafting stops calling Claude at the cap (postings stay `CONTACTS_READY`, Run `PARTIAL`). A key that turns out missing mid-step leaves postings `CONTACTS_READY` with no attempt, as scoring does.
- **Claude answer shape:** exactly two match points on two different facts are required (the template has two slots); fewer, or a repeated fact, is rejected. `first_name` must be a word of the first named contact's name, or "Hiring Team" when no contact has a name. The allowed location lines are the posting's own line, remote, any-mode, the Kochi office, hybrid from each profile city (states excluded) and relocating to the posting's city.
- **Location lines:** hybrid outside the profile's cities reads "open to relocating to <city>" (the spec lists only hybrid in a profile city); no city to name (blank/vague location, or a state only) reads "open to remote, hybrid or on-site work". Place aliases are a small local map (Bengaluru, Cochin/Ernakulam/Infopark/Kakkanad, …), not the prefilter's, since `drafting` cannot use `scoring`.
- **Checks:** "salary(ies)", "CTC" and "LPA" match as whole words (a substring check would reject names such as "Kalpana"); ₹ anywhere. The availability phrase is checked in the body.
- **Re-drafting:** `drafting_draft.posting_id` is unique and the generated text immutable, so a posting that comes back to `CONTACTS_READY` (Retry, Restore) keeps its draft and is moved on with no new one.
- **Undo applied** needed a `note` column on `tracking_status_history` (V12; rows stay insert-only). From-draft requires a resume version (400 without), checks the contact email first (409), and returns the draft's open application unchanged on a second call, also when two calls race (the partial unique index on `draft_id`).
- Existing ITs that end a Run at contacts (`ContactsRunIT`, `TrackingIT`, `PostingApplyIT`, `UserContactsIT`, `ContactRetentionIT`, `ResumesIT` via `ContactsTestConfig`; `MorningViewIT`) use a `NoDrafts` stand-in, as `ScoringRunIT` already does with `NoContacts`; `ScoringRunIT` and `PipelineRunIT` account for the new `DRAFTING` summary row. Every truncate list gains `drafting_draft`.
- Not done: no browser check of the Draft section (build and lint only); draft bodies hold the contact's first name and are not covered by the 90-day contact retention job.

- Done checkpoint (2026-11-05): the user checked real free-engine drafts in the dev preview and approved.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| V1, E1 | From-draft returns 500, not 409, when the posting already has an open application or two clicks race | high | The lookup in the `DuplicateKeyException` catch runs in an aborted Postgres transaction | patch |
| E13 | A repeat click after the contact email was removed gets 409, not the existing application | medium | `compose.to()==null` checked before `openForDraft`; breaks idempotency | patch |
| B2 | Drafts keep the contact's first name past the 90-day rule | high | `generated_body` immutable and never purged; breaks the user's DPDP rule | patch |
| B3 | A reused draft keeps the old greeting after the contact changes | medium | Body filled at draft time while the recipient is read at click time | patch |
| B4 | Edits after sending change what "sent from draft" points at | low | Edits allowed while an open from-draft application exists | patch |
| B5, E6 | Checks scan posting-supplied text: a title with `{…}` or a company with "LPA" fails every attempt | medium | Unfilled and pay checks run on the whole filled text | patch |
| E7 | A signature line containing `{…}` makes every draft fail | low | Not validated at load | patch |
| B6 | Claude may pick a location line that doesn't fit the posting | low | `allowed` includes every line | patch |
| B7, E2 | Vague or delimiter-only locations become fake cities or crash | medium | "Remote - India" → "relocating to Remote - India"; `split` on "," gives an empty array | patch |
| B8, E4, E5 | First names: titles ("Dr."), role words ("HR"), trailing full stops, punctuation-only names (crash) | medium | Doc/code mismatch; `getFirst()` on empty | patch |
| B9 | `requirement_text` requested and discarded | low | Part of AD-11's contract (frozen); harmless | reject |
| B10 | Refusal fallbacks keyed on a fixed model list; extraction moved to the beta API | low | Should be a per-use setting | patch |
| B11 | Row lock held across a long Claude call | low | Accepted design since story 6; one Run at a time | reject |
| B12 | Undo applied leaves the posting `APPLIED` | low | Frozen rule: undo appends a status row; AD-3 keeps `APPLIED` terminal | reject |
| B13 | Saving a body-only edit can 400 on a long generated subject | low | Length check before the "equals generated" comparison | patch |
| B14, E11, E12 | UI: "Recorded" on a repeat click; clipboard copy after the await fails in some browsers; blocked tab shows no link; repeat-click notice names the newly picked resume | low | Direct UI fixes | patch |
| B15 | Missing tests: 409 after Mark as applied, repeat after email removal, edit 400s, terminal list in V12 | gap | Covered with the fixes | patch |
| V2 | Shared call cap untested through a Run | gap | Pre-verified | patch |
| V3 | Drafting step's own FAILED path untested | gap | Pre-verified | patch |
| V4 | Draft rollback path untested | gap | Pre-verified | patch |
| V5 | "Edit equal to generated is no edit" untested | gap | Pre-verified | patch |
| V6 | Adapter `complete()` beta routing untested | gap | Pre-verified; needs an HTTP stub for the SDK | defer |
| E3 | A call counted before any request is made | low | Same as story 6's B15; unreachable with valid inputs | reject |
| E8 | More than 10,000 `CONTACTS_READY` postings truncated silently | low | Unreachable at this volume | reject |
| E9 | Subject with a lone `\r` or U+2028 stored | low | Direct | patch |
| E10 | Form stays dirty after the server strips whitespace | low | Direct | patch |
| B1 | Editor backup `config/candidate-profile.yaml.save` staged | medium | Staged by the review's `git add -N`; unstaged, kept on disk | fixed |
