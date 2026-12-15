---
title: 'Tailoring suggestions'
type: 'feature'
created: '2026-12-12'
baseline_commit: 'fa29b291bdbb928da422ef23d28bdb7e22b8b0ac'
status: 'done'
route: 'dispatch'
review_loop_iteration: 1
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/24-skill-gaps-beyond-the-ats-list.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The ATS match (story 18) and skill gaps (story 24) say what a job wants that the resume lacks, but not what to do about it: which missing skills the candidate really has and can add, which are real gaps, and what to put first.

**Approach:** For each scan (posting detail and ATS scanner), sort the job's missing skills — the missing keywords and the `skillGaps` — into "add: your profile backs it" (a profile fact mentions it; show that fact and where to put it) and "real gaps: learn or leave out", and list the job's top-weighted keywords the resume already has as ones to lead with in the summary. Suggestions only: no resume is generated or changed, no API key. Covers CAP-21.

## Boundaries & Constraints

**Always:**
- Deterministic and free; same description + resume + profile → same suggestions. Nothing stored; the pasted text is still never stored or logged.
- Backed = a profile `facts` entry names the skill (decision, 2026-12-15: exact spelling + show the word): a keyword through its term or aliases with the scan's own `AtsVocabulary` patterns; a dictionary skill through its names as story 24 matches them in a description — exact spelling for case-sensitive skills (REST, Spring, React, Swift…), never the resume-only short forms ("Go"), otherwise ignoring case and also accepting a version number right after the name ("Python3"). The first backing fact in profile order is cited, with the name that matched in it, and the page shows that name ("matched “caching”") so the user can judge backing that came through a profile alias.
- Placement, per backing fact: after removing every vocabulary and dictionary name it mentions (matched as in the backing rule) and the words "and", "or", "with", "plus", "in", "using", what is left has at most two words containing letters → `SKILLS` ("add it to your Skills section"); otherwise `SKILLS_AND_EXPERIENCE` ("add it to Skills, and mention it in the experience this fact describes").
- An unbacked missing skill is a real gap and is never suggested for the resume.
- Order: add and gaps — missing keywords first (weight descending, then term), then `skillGaps` in their own order. Lead with — keywords found in the resume, weight descending then term, at most five.
- Computed for SCANNED and NO_KNOWN_KEYWORDS (lead with is empty there: no keyword matched); every list empty in every other state.

**Never:**
- Suggesting a skill no profile fact mentions; inventing text; editing the resume or profile.
- Changing the score, keywords, `skillGaps`, verdict or state.
- New module dependencies or an LLM call.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Backed keyword, list fact | Missing keyword Redis; fact "PostgreSQL, MySQL and Redis." | add: Redis, fact cited, `SKILLS` | N/A |
| Backed skill, work fact | Gap Kafka; fact "Built event pipelines with Apache Kafka for order tracking." | add: Kafka, `SKILLS_AND_EXPERIENCE` | N/A |
| Unbacked | Gap Terraform; no fact mentions it | gaps: Terraform; not in add | N/A |
| Two facts | Two facts mention Redis | the first in profile order cited | N/A |
| Lead with | Found keywords weights 3,3,2,2,2,1,1 | the five highest, weight then term | N/A |
| No keyword matched | NO_KNOWN_KEYWORDS with gaps | add/gaps filled; lead with empty | N/A |
| Unscored | NO_DESCRIPTION, NO_RESUME, NO_RESUME_TEXT | all lists empty | N/A |
| Exact name in fact | Gap Golang; fact "Services in Golang and Java." | backed, matched "Golang" | N/A |
| Short form not enough | Gap Golang; fact "Services in Go and Java." or "Led the Go-live." | not backed: gaps | N/A |
| English word in fact | Gap REST; fact "Covered the rest of the on-call rota." | not backed: gaps | N/A |
| Alias backing shown | Missing keyword Redis (profile alias "caching"); fact "Added caching to the search service." | add: Redis, matched "caching" | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/ats/scan/AtsScanService.java` -- `scan` / `scanDescription` build the responses; `gapsIfReadable` (story 24) gives `skillGaps`; compute tailoring from the same coverage, gaps and resume text.
- `backend/src/main/java/com/jobhunt/ats/scan/AtsVocabulary.java` -- keyword patterns (`namedPatterns()`, `Entry`); `Coverage.keywords()` gives found/missing with weights.
- `backend/src/main/java/com/jobhunt/ats/scan/SkillDictionary.java` -- `SKILLS`, `Skill.inResume` (lenient patterns); add a lookup by term and expose the names needed to strip a fact for placement.
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java` -- `facts()` → `Fact(id, text)`; inject `CandidateProfile` (the `ats` module already depends on `profile`).
- `AtsPostingMatch.java`, `AtsDescriptionScan.java` -- add a required `tailoring` object after `skillGaps`, documented with `@Schema`; `unscored(...)` gives empty tailoring.
- Tests: `AtsScanServiceTest.java`, `SkillDictionaryTest.java`, `backend/src/test/java/com/jobhunt/ats/AtsIT.java`; regenerate `frontend/src/api/openapi.json` via `OpenApiSnapshotTest -Dopenapi.write=true`, then `npm run gen:api`.
- `frontend/src/AtsMatch.tsx` (`Scanned`, NO_KNOWN_KEYWORDS branch, `SkillGaps`), `frontend/src/AtsScanner.tsx` (`Results`); tests `AtsMatch.test.tsx`, `AtsScanner.test.tsx`.
- `README.md` -- ATS section, after "Other skills this job names".
- Previous attempt (reverted after review, loop 1): rebuilt from its diff; see the Spec Change Log KEEP list.

## Tasks & Acceptance

**Execution:**
- [x] `backend/src/main/java/com/jobhunt/ats/scan/Tailoring.java` (new, package-private) -- builds `{ add: [{term, source: KEYWORD|SKILL, factId, factText, where: SKILLS|SKILLS_AND_EXPERIENCE}], gaps: [{term, source}], leadWith: [term] }` from coverage, skill gaps, facts, vocabulary and dictionary per the rules -- the CAP-21 engine.
- [x] `SkillDictionary.java`, `AtsVocabulary.java` -- minimal accessors the engine needs (skill by term; a keyword's patterns; all names for placement stripping); no behaviour change.
- [x] `AtsPostingMatch.java`, `AtsDescriptionScan.java`, `AtsScanService.java` -- the `tailoring` field, filled for SCANNED and NO_KNOWN_KEYWORDS, empty otherwise.
- [x] `backend/src/test/java/com/jobhunt/ats/scan/TailoringTest.java` -- every matrix row; `AtsScanServiceTest`, `AtsIT` -- both endpoints carry it, empty when unscored.
- [x] `frontend/src/api/openapi.json` -- regenerate.
- [x] `frontend/src/AtsMatch.tsx`, `frontend/src/AtsScanner.tsx` + tests -- a "Tailor this resume" section after "Other skills this job names": "Add — your profile backs these" (term, where to put it, the fact quoted), "Real gaps — learn or leave out", "Lead with these in your summary"; each list labelled and hidden when empty, the whole section hidden when all are empty; one line saying these are suggestions and nothing is changed.
- [x] `README.md` -- document the section and its rules, wrapped at 120 columns; say facts come from `config/candidate-profile.yaml`.
- [x] Review fixes -- `Addition` carries `matched` (the name found in the fact); the UI shows it and drops the raw fact id; additions with source KEYWORD are marked as raising the ATS score; a `skillGaps` term `byTerm` cannot resolve fails loudly (`orElseThrow`) instead of becoming a real gap; the `tailoring` field gets an `@Schema` description (which states fill it; never affects score or verdict); tests for facts that must not back ("Go-live", "JavaScript" vs Java, lower-case "rest"/"spring") and for a capitalised joiner deciding placement ("Using Kafka for messaging." → SKILLS).

**Acceptance Criteria:**
- Given a posting whose missing keywords include one a profile fact mentions, when its detail page loads, then it appears under "Add — your profile backs these" with that fact, and the score, keywords and other skills are as before.
- Given the same description pasted into the ATS scanner, when scanned, then the same suggestions appear.
- Given a missing skill no fact mentions, when either page shows suggestions, then it appears only under real gaps.

## Spec Change Log

- Loop 1 (2026-12-15). Trigger: review found facts backing skills they never name — the lenient resume-side patterns let "the rest of the on-call rota" back REST and "Go live" back Golang, and a profile alias let "Added caching" back Redis with no hint why — which breaks the frozen "never suggest a skill no fact mentions". The human chose "exact spelling + show the word"; the frozen block records it. Amended: Code Map (previous attempt), Tasks (review fixes folded in). Known-bad state avoided: honest-looking "add" suggestions for skills the candidate never claimed. KEEP: `Tailoring` record shape `{add, gaps, leadWith}` with `Source`/`Placement` enums and OpenAPI names `TailoringAddition`/`TailoringGap`; `Tailoring.NONE` from the `unscored` factories; facts injected via `CandidateProfile` with a `List<Fact>` test constructor; the `TailoringSuggestions` component (heading "Tailor this resume", three labelled lists, suggestions-only note) placed after "Other skills this job names" and before Format checks; ordering and lead-with limit; README section placement.

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | blind + edge | Facts back case-sensitive skills through lower-case prose ("rest", "spring", "react") and "Go live" backs Golang | high | `Skill.inResume` patterns are case-insensitive and include "Go"; contradicts the Never rule | intent_gap → human chose exact spelling + show the word |
| 2 | blind + edge | The same lenient patterns blank ordinary words during placement, tipping work facts to SKILLS | medium | `DICTIONARY_PATTERNS` from resume patterns | intent_gap → same decision (placement matches as backing) |
| 3 | blind | A profile alias backs a skill the fact never names ("Added caching" → Redis) with no hint | medium | alias match; UI shows only the term | intent_gap → same decision (show the matched name) |
| 4 | blind | Placement threshold calls short work sentences skill lists ("Designs Kafka pipelines.") | low | frozen ≤ 2-word rule; the Skills advice is still right | reject |
| 5 | blind | No tests for facts that must not back a skill | medium | positive cases only | patch (folded into tasks) |
| 6 | blind | UI ignores `source`: which additions raise the score is hidden | low | `source` sent, not rendered | patch (folded into tasks) |
| 7 | blind | "Lead with" ignores what the summary already says | low | CAP-21 defines lead-with as top-weighted found keywords | reject |
| 8 | blind | A `skillGaps` term `byTerm` can't resolve silently becomes a real gap | low | `isPresent() &&` swallows it; direct correction | patch (folded into tasks) |
| 9 | blind | `tailoring` field has no schema description | low | bare `$ref` | patch (folded into tasks) |
| 10 | blind | Placement recomputed per citation | low | small lists; negligible | reject |
| 11 | blind | Drafting's `SkillMatcher` and tailoring decide fact-skill matches differently | low | different purposes; no user-visible clash shown | reject |
| 12 | blind | Raw fact id shown; README "the file" unclear | low | text only | patch (folded into tasks) |
| 13 | verify | No test where a capitalised joiner decides placement | low | all test joiners lower-case | patch (folded into tasks) |
| 14 | blind + edge | Missing keywords are still backed case-insensitively, so lower-case "rest"/"spring"/"react" in a fact backs a REST/Spring/React keyword; placement blanks them too | medium | `vocabulary.patterns(keyword)` ignores case; the human's decision covers English words generally | patch |
| 15 | edge | Fact names are matched alone, without story 24's longest-name shadowing: "REST Assured" backs REST, "Spring Boot" backs Spring | medium | `factPatterns` matched per skill; frozen rule says "as story 24 matches them in a description" | patch |
| 16 | blind | An alias-only fact ("Deployed on Azure") is worded as "add AWS" | medium | human chose to keep alias backing but show the word; wording should say the ATS counts it as the term | patch |
| 17 | blind | "(matched …)" shown even when it repeats the term; quote punctuation reads badly | low | text only | patch |
| 18 | blind | Real gaps don't mark ATS keywords; the overlap with Missing keywords is unexplained | low | `source` not rendered for gaps | patch |
| 19 | blind | `byTerm(...).orElseThrow` would 500 the whole ATS page | false | unreachable: `skillGaps` terms come from the dictionary, and `everySkillIsFoundByItsTerm` guards renames | reject |
| 20 | blind | Spec held a scratchpad path | low | replaced by a pointer to the change log | patch (done in spec) |
| 21 | blind | `tailoring` schema descriptions disagree; nested `term` fields undocumented | low | schema text | patch |
| 22 | blind | Acceptance Criteria still say "mentions" | low | fix edits this spec | reject |
| 23 | blind | Same boundary+version regex built twice in `Skill` | low | drift risk between resume and fact matching; extract a helper | patch |
| 24 | blind + verify | Missing tests: earliest-name pick, overlapping vocabulary/dictionary span in placement, vocabulary-only aliases deciding placement, scanner showing the matched word | low | tests read | patch |
| 25 | edge | Duplicate profile keyword terms give duplicate entries and React keys | false | profile validation rejects repeated terms | reject |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw -B -q verify` -- expected: BUILD SUCCESS
- `cd frontend && npm test -- --run && npx tsc -b && npx oxlint src` -- expected: all pass, no lint errors
