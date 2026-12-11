---
title: 'ATS scanner page'
type: 'feature'
created: '2026-11-23'
status: 'done'
baseline_commit: 'af027d0168b79fe29da79f5255576329c069028c'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/SPEC.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/18-ats-keywords-per-job-match.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The ATS match exists only for postings already in the app, and it can't say whether the resume itself is ATS-safe (headings, contact details, title and city in the header), so a job found elsewhere can't be checked at all (CAP-18).

**Approach:** A Tools → ATS scanner page where the user pastes any job description, picks a resume version and gets the story 18 keyword match plus resume-pipeline's five format checks and its overall verdict.

## Boundaries & Constraints

**Always:**
- **Reuse story 18:** the same vocabulary, matching, score, pass mark, states and resume text. No second copy of the rules.
- **Format checks (port of `lens.py` `format_checks`), on the resume's extracted text; "header" = its first 6 lines:**
  1. *Standard section headings:* `SUMMARY`, `SKILLS`, `PROFESSIONAL EXPERIENCE` and `EDUCATION` all appear (exact, uppercase, as the lens checks).
  2. *A target title in the header:* any profile `search_terms` entry, matched with story 18's whole-term rule.
  3. *Email present:* `[\w.+-]+@[\w-]+\.[\w.]+` anywhere.
  4. *Phone present:* `\+?\d[\d\s-]{8,}\d` anywhere.
  5. *A target city in the header:* any `locations.onsite_hybrid` entry, whole-term.
- **Verdict (lens parity):** `Pass` only when the keyword score is ≥ 80 **and** all five checks pass; otherwise `Needs work`. The page shows the keyword score, the checks (each Pass/Fail) and the verdict.
- **States:** `NO_RESUME`, `NO_RESUME_TEXT` as in story 18. `NO_KNOWN_KEYWORDS` still shows the format checks (they need only the resume) and gives no verdict.
- **API:** `POST /api/ats/scan` with `{ description, resume? }` (`resume` omitted = latest). Blank description or over 50,000 characters → 400. Unknown hash → 404. Read-only.
- **Privacy:** the pasted description is never stored, logged or sent anywhere.
- **UI:** route `#/ats`; sidebar TOOLS becomes Resumes, **ATS scanner**, Watch list. The page has a description box, the version picker (latest selected), a **Scan** button, and results: missing keywords first, then found, weights shown as in story 18, the format checks and the verdict, plus the note "Add a keyword only where the skill is real." Component tests for every state.

**Never:** storing or logging pasted text; any network call or LLM; editing the resume; changing story 18's per-posting section or its "Keywords:" verdict.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Full pass | ≥ 80% keywords, all 5 checks pass | Verdict Pass | N/A |
| Keywords pass, check fails | 90%, no phone in resume | Phone: Fail; verdict Needs work | N/A |
| Headings | Resume says "Experience" not "PROFESSIONAL EXPERIENCE" | Headings: Fail | N/A |
| Header only | Title and city appear only on line 10 | Title and city checks Fail | N/A |
| No keywords | Pasted text names no vocabulary term | "No known keywords"; checks still shown; no verdict | N/A |
| Image PDF | Chosen version has no readable text | `NO_RESUME_TEXT` message; no checks | N/A |
| Blank | Empty or whitespace description | Scan disabled; API 400 | 400 problem |
| Too long | 50,001 characters | API 400 naming the limit | 400 problem |
| Not stored | Any scan | No row, file or log line holds the pasted text | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/ats/scan/AtsScanService.java`, `AtsVocabulary.java`, `AtsController.java`, `AtsMatchState.java` -- story 18's scan; add a description-based scan and the format checks beside it, sharing the vocabulary and resume-text path.
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java` -- `searchTerms()` (target titles) and `locations().onsiteHybrid()` (target cities).
- `~/.claude/skills/resume-pipeline/scripts/lens.py` -- `HEADINGS`, `EMAIL`, `PHONE`, `format_checks`, `cmd_ats` verdict: the reference.
- `frontend/src/AtsMatch.tsx` -- reuse its keyword list, weight labels and unscored messages rather than duplicating them.
- `frontend/src/Sidebar.tsx`, `frontend/src/App.tsx` -- the TOOLS group and the hash routes.

## Tasks & Acceptance

**Execution:**
- [x] `ats` module -- format checks, description scan, `POST /api/ats/scan`; unit tests for every matrix row; an IT proving the pasted text is not logged; OpenAPI snapshot regenerated.
- [x] `frontend/src/AtsScanner.tsx` + route + sidebar item -- the page, sharing story 18's components; component tests.

**Acceptance Criteria:**
- Given an uploaded resume, when the user opens Tools → ATS scanner, pastes a job description and clicks Scan, then the keyword match, missing keywords, five format checks and verdict appear without the text being stored.
- Given `./mvnw verify` and `npm test && npm run build && npx oxlint`, then all pass.

## Implementation Notes

- `POST /api/ats/scan` reads its body itself (an `InputStream` parsed with Jackson) instead of `@RequestBody`: with Spring's binding, a malformed body's Jackson error (which quotes the offending token) and the DEBUG "Read … to […]" line could both put pasted text in the log. Invalid JSON is a 400 that quotes nothing; `AtsIT` proves no log line holds the text with `org.springframework.web` at DEBUG.
- The city check ports the lens's `city_parts` (after review): an entry starting "remote" is skipped; others split on `/`, `,`, `(`, `)` into places (parts of 2 characters or fewer and work-style words dropped), any of which matches whole-term. Blank titles and cities are skipped. The scanner's `resume` must be 64 lowercase hex (else a 400 that quotes nothing), and the endpoint consumes only `application/json` (else 415).
- The response reuses story 18's `AtsMatchState` enum; the scanner never returns `NO_DESCRIPTION` (a blank description is a 400).

## Spec Change Log

## Review Triage Log

| ID | Finding | Verdict | Evidence | Route |
|----|---------|---------|----------|-------|
| B6/E1/E8 | `city_parts` not ported: composite city entries never match | low | Profile cities are single names today, but the intent promises the lens's five checks; the port is a few lines | patch |
| E2 | A blank title or city entry matches every header | low | Strip and skip blank entries alongside the city port; direct correction | patch |
| B9 | Verdict explanation reads as if the criteria were met | low | Wording states the Pass rule in the past tense; direct text fix | patch |
| G1 | Stale banner after editing the description is untested | gap | Pre-verified: the only stale test changes the version | patch |
| G-O/E5 | Stale banner shows when the latest version is re-picked | low | Compares the picked value (null vs hash), not the resolved version; direct correction | patch |
| B2 | `POST /api/ats/scan` no longer enforces `application/json` | low | Reading the body by hand dropped the 415 check; `consumes` restores it | patch |
| B3 | `resume` not validated and echoed in the 404 detail | low | Validate 64 lowercase hex, 400 that quotes nothing; direct correction | patch |
| B4 | 50,000 limit duplicated; `CharacterCount` text says "submit"/"HTML stripped" | low | `PostingIntake.MAX_DESCRIPTION` exists and `ats` depends on `sourcing` | patch |
| B13 | `LINE_BREAK` holds invisible literal U+2028/U+2029 | low | A reformat could turn them into spaces; write escapes | patch |
| B14 | README has no ATS section | low | Doc direct correction | patch |
| B5 | Phone regex passes on "2019 - 2023" | low | Lens parity; the frozen intent fixes this exact regex (raised to the user) | reject |
| E3/E4/B1 | Trailing JSON tokens accepted; body unbounded before the length check | low | Localhost-only single-user app; self-inflicted only | reject |
| B7/E6 | Versions-load error and no-resume state not shown up front | low | Rare; same choice as story 18 | reject |
| B8 | "Go to Resumes" discards the pasted text | low | One paste to redo; fix adds client state | reject |
| B10/B11/B12 | Shared test id, no `aria-live`, malformed-JSON exception type | low | No user-facing harm named | reject |
| E7 | JS trim vs Java isBlank disagree on exotic whitespace | low | Control characters only | reject |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm test && npm run build && npx oxlint` -- expected: success.

**Manual checks:**
- After `docker compose up -d --build app`, Tools → ATS scanner scores a pasted description against the uploaded resume.
