---
title: 'Skill gaps beyond the ATS list'
type: 'feature'
created: '2026-12-12'
status: 'ready-for-dev'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/18-ats-keywords-per-job-match.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The ATS match only knows the profile's own `ats.keywords` (about 40 terms), so a job asking for a skill the user never listed (Kafka, Terraform, GraphQL…) shows no gap at all, on the posting detail page or the ATS scanner.

**Approach:** Ship a built-in, curated tech-skill dictionary in code. For a description and a resume version, list the dictionary skills the description names that the resume text lacks, excluding anything the profile vocabulary already covers, and show them beside the ATS match as "Other skills this job names". The ATS score and keyword list do not change. Covers CAP-20.

## Boundaries & Constraints

**Always:**
- Deterministic and free: no network, no LLM, no API key; same description + resume + profile → same list.
- Same whole-term rule as `AtsVocabulary.termPattern` (no ASCII letter or digit touching either side, case-insensitive) except entries flagged case-sensitive, which match only in their exact spelling.
- Dictionary entries that are also common English words (e.g. Swift, Spark, Rust, Express) are case-sensitive or matched only through unambiguous aliases (Express.js); bare one-letter or two-letter words that are ordinary English ("Go", "R", "C") are never terms — use aliases such as Golang, "Go language".
- Overlaps: the profile vocabulary wins, then longer dictionary aliases win. Before dictionary matching, mask (blank out) every span of the description matched by a vocabulary term or alias, then match dictionary aliases longest first, masking each match, so "Spring" is not reported inside "Spring Boot" and nothing in the vocabulary is reported twice. Also drop any dictionary entry whose term or alias equals (ignoring case) a vocabulary term or alias.
- A skill is in the resume when its term or any alias matches the resume text (no masking on the resume side).
- Order: most mentions in the description first, then term ignoring case.
- Gaps are given whenever there is a description and a resume with readable text — including when the state is NO_KNOWN_KEYWORDS (that is when they help most); otherwise the list is empty.
- The pasted scanner text is still never stored or logged.
- The dictionary is generic: no owner name, employer, pay or other personal details.

**Never:**
- Changing the ATS score, pass mark, verdict, `keywords` list or state precedence.
- Reading skills from anywhere but the dictionary and profile (no learning, no stored lists, no profile edits).
- New Spring module dependencies.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Gap found | JD names Kafka twice and Terraform once; resume has neither; neither in vocabulary | `skillGaps` = [Kafka, Terraform] | N/A |
| Already in resume | JD names Docker; resume says "docker" | Docker not listed | N/A |
| Covered by vocabulary | Vocabulary has Kafka (alias Apache Kafka); JD names Apache Kafka; resume lacks it | Kafka only in `keywords` (missing), not in `skillGaps` | N/A |
| Longer match wins | JD says "Spring Boot", vocabulary lacks it, dictionary has Spring and Spring Boot | only Spring Boot considered | N/A |
| English word | JD says "a swift hire" | Swift not reported; "Swift and SwiftUI" is | N/A |
| No vocabulary hits | JD mentions only dictionary skills | state NO_KNOWN_KEYWORDS, score null, `skillGaps` filled | N/A |
| No description / no resume / unreadable resume | — | `skillGaps` empty, state as today | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/ats/scan/AtsVocabulary.java` -- `termPattern`, mention/coverage rules; reuse the pattern, do not change scoring.
- `backend/src/main/java/com/jobhunt/ats/scan/AtsScanService.java` -- `scan` (posting) and `scanDescription` (pasted); posting scan returns NO_KNOWN_KEYWORDS before reading resume text — must still read text there to compute gaps, keeping the returned state unchanged.
- `backend/src/main/java/com/jobhunt/ats/scan/AtsPostingMatch.java`, `AtsDescriptionScan.java` -- response records with `@Schema`; `unscored(...)` factories.
- `backend/src/test/java/com/jobhunt/ats/scan/AtsScanServiceTest.java`, `AtsVocabularyTest.java`, `backend/src/test/java/com/jobhunt/ats/AtsIT.java` -- existing tests to extend.
- `backend/src/test/java/com/jobhunt/OpenApiSnapshotTest.java` -- regenerate `frontend/src/api/openapi.json` with `-Dopenapi.write=true`, then `npm run gen:api`.
- `frontend/src/AtsMatch.tsx` -- `Scanned`, `Unscored` (NO_KNOWN_KEYWORDS), `KeywordBreakdown`; `frontend/src/AtsScanner.tsx` -- `Results`. Tests: `AtsMatch.test.tsx`, `AtsScanner.test.tsx`.
- `README.md` -- ATS section: describe the new list.

## Tasks & Acceptance

**Execution:**
- [ ] `backend/src/main/java/com/jobhunt/ats/scan/SkillDictionary.java` -- new: curated list (~100–150 entries: languages, frameworks, databases, messaging, cloud, DevOps, testing, frontend) of term + aliases + case-sensitive flag, and `gaps(description, resumeText, AtsVocabulary)` applying the masking and ordering rules -- the CAP-20 engine.
- [ ] `backend/src/main/java/com/jobhunt/ats/scan/AtsVocabulary.java` -- expose what masking needs (vocabulary patterns or a `mask(text)` helper) without changing scoring.
- [ ] `AtsPostingMatch.java`, `AtsDescriptionScan.java`, `AtsScanService.java` -- add required `skillGaps: string[]` (documented) and fill it per the rules.
- [ ] `backend/src/test/java/com/jobhunt/ats/scan/SkillDictionaryTest.java` -- every matrix row plus: no duplicate terms/aliases across entries, every alias whole-term matches itself, case-sensitive entries ignore lower-case prose.
- [ ] `AtsScanServiceTest.java`, `AtsIT.java` -- gaps on posting and pasted scans, including NO_KNOWN_KEYWORDS; empty for no description / no resume.
- [ ] `frontend/src/api/openapi.json` -- regenerate.
- [ ] `frontend/src/AtsMatch.tsx`, `frontend/src/AtsScanner.tsx` + tests -- an "Other skills this job names" list (`aria-label`) under the keyword breakdown, and under the NO_KNOWN_KEYWORDS message; a short note that these do not affect the score; hidden when empty.
- [ ] `README.md` -- document it.

**Acceptance Criteria:**
- Given a posting whose description names skills outside the profile vocabulary that the latest resume lacks, when its detail page loads, then those skills appear under "Other skills this job names" and the score equals the pre-story score.
- Given the same description pasted into the ATS scanner, when scanned, then the same list appears.
- Given an existing vocabulary term, when it is missing from the resume, then it appears only in Missing keywords.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw -B -q verify` -- expected: BUILD SUCCESS
- `cd frontend && npm test -- --run && npx tsc -b && npx oxlint src` -- expected: all pass, no lint errors
