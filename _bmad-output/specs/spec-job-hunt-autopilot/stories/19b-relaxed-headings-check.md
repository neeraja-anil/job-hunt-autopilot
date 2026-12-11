---
title: 'Relaxed ATS headings check'
type: 'feature'
created: '2026-11-23'
status: 'done'
baseline_commit: '610365bf5fa4053fc128d37cf23c316d3eb1e31d'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/19-ats-scanner-page.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The scanner's headings check accepts only resume-pipeline's exact uppercase headings (`SUMMARY`, `SKILLS`, `PROFESSIONAL EXPERIENCE`, `EDUCATION`), so both of the user's uploaded resumes ("Professional Summary", "Experience", "Technical Skills", "Education") fail a check that a real ATS would pass (CAP-18).

**Approach:** Each of the four sections passes when any common heading for it appears, in any case, alone on its own line of the extracted text. The user chose this over lens parity (2026-11-23); the other four checks and the verdict rule are unchanged.

## Boundaries & Constraints

**Always:**
- **Accepted headings, per section** (matched case-insensitively against a whole line after trimming spaces and one trailing colon):
  - *Summary:* Summary, Professional Summary, Profile, Professional Profile, Career Summary, Career Profile, About Me, Objective, Career Objective
  - *Skills:* Skills, Technical Skills, Core Skills, Key Skills, Skills & Tools, Technologies, Tech Stack, Core Competencies
  - *Experience:* Experience, Professional Experience, Work Experience, Employment, Employment History, Work History, Career History
  - *Education:* Education, Academic Background, Educational Qualifications, Qualifications
- **Pass** only when all four sections are found. The check's label becomes "Standard section headings extract (any common wording)". On a fail the page names the missing sections, e.g. "Missing: Experience".
- **Unchanged:** the other four checks, the 80% pass mark, the verdict rule, story 18's per-posting section, the API shapes apart from an added list of missing sections on the headings check.
- README's ATS section says the headings check is looser than resume-pipeline's, so the two can disagree on it.

**Never:** matching a heading word inside a sentence (it must be the whole line); changing the keyword rules.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Skill-built | SUMMARY / SKILLS / PROFESSIONAL EXPERIENCE / EDUCATION | Pass | N/A |
| User's resume | Professional Summary / Experience / Technical Skills / Education | Pass | N/A |
| Colon | "Skills:" on its own line | Skills found | N/A |
| In a sentence | "5 years of experience in Java" but no Experience heading | Experience missing | N/A |
| Missing one | No education heading | Fail, "Missing: Education" | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/ats/scan/AtsFormatChecks.java` -- the `HEADINGS` check and its line splitting (reuse it); keep the other checks untouched.
- `backend/src/main/java/com/jobhunt/ats/scan/AtsFormatCheckView.java` (or equivalent) -- add the missing-sections list.
- `frontend/src/AtsScanner.tsx` -- show "Missing: …" under a failed headings check.
- `README.md` -- the ATS section.

## Tasks & Acceptance

**Execution:**
- [x] Backend check, view field, unit tests for every matrix row, OpenAPI snapshot.
- [x] Frontend "Missing: …" line with a component test; README note.

**Acceptance Criteria:**
- Given the user's uploaded resume, when it is scanned, then the headings check passes.
- Given `./mvnw verify` and `npm test && npm run build && npx oxlint`, then all pass.

## Implementation Notes

- `AtsFormatCheckView` gained `missing` (required, a list of section names: Summary, Skills, Experience, Education, in that order); it is filled only on a failed `HEADINGS` check and is `[]` on every other check. The headings list lives in `AtsFormatChecks.SECTIONS`.
- A line is normalised by first replacing every run of whitespace or no-break space (`[\s\u00A0\u2007\u202F]+`, which `strip()` alone would miss) with one space, then trimming, dropping one trailing colon (then trimming again, so "SKILLS :" counts), and lower-casing; lines split as the header already splits them (`LINE_BREAK`). So "Technical  Skills" with two spaces and a heading padded with no-break spaces both match.
- Verified against the two PDFs in the running app's resume store with the app's own PDFBox extraction: both pass the headings check.

## Spec Change Log

## Review Triage Log

| ID | Finding | Verdict | Evidence | Route |
|----|---------|---------|----------|-------|
| B2/E1 | NBSP and doubled inner spaces stop a heading matching | low | `strip()` ignores U+00A0/U+2007/U+202F and inner runs are not collapsed; "trimming spaces" covers both, and normalising whitespace is a direct correction | patch |
| G1 | Accepted-heading table tested only against the code's own list | gap | Pre-verified: dropping or moving a heading passes every test | patch |
| B9 | Doc comment and long lines not re-wrapped | low | Cosmetic direct correction | patch |
| B1 | "Skills: Java, Spring" (heading and content on one line) now fails | low | The frozen intent requires the heading alone on its line; changing that edits the approved intent (raised to the user) | reject |
| B3/E2 | Missing Indian-resume variants; bullets, numbering, dashes, letter-spacing | low | The accepted list and whole-line rule are frozen; additions are the user's call (raised to the user) | reject |
| B4/E3 | "Qualifications" ambiguous; one-word body lines can false-pass | low | Frozen list; rare in single-column resumes | reject |
| B5 | `openapi.json` not in the diff | false | Excluded from the review diff on purpose; the snapshot test passed | reject |
| B6/B7/B8/B10 | `missing` on every check, `check()` shape, test text joins, page silent on looser rule | low | No named user harm; label says "any common wording" | reject |
| G-O | SPEC.md still states the exact-uppercase headings rule | low | SPEC.md is re-rendered by the orchestrator from the memlog decision | patch (orchestrator) |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm test && npm run build && npx oxlint` -- expected: success.
