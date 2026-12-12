---
title: 'Tailoring suggestions'
type: 'feature'
created: '2026-12-12'
status: 'ready-for-dev'
route: 'dispatch'
review_loop_iteration: 0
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
- Backed = a profile `facts` entry mentions the skill: a keyword through its term or aliases with the scan's own `AtsVocabulary` patterns; a dictionary skill through story 24's lenient resume-side patterns (facts are the candidate's own words). The first backing fact in profile order is cited (id and text).
- Placement, per backing fact: after removing every vocabulary and dictionary name it mentions and the words "and", "or", "with", "plus", "in", "using", what is left has at most two words containing letters → `SKILLS` ("add it to your Skills section"); otherwise `SKILLS_AND_EXPERIENCE` ("add it to Skills, and mention it in the experience this fact describes").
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
| Lenient fact match | Gap Golang; fact "Services in Go and Java." | backed | N/A |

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

## Tasks & Acceptance

**Execution:**
- [ ] `backend/src/main/java/com/jobhunt/ats/scan/Tailoring.java` (new, package-private) -- builds `{ add: [{term, source: KEYWORD|SKILL, factId, factText, where: SKILLS|SKILLS_AND_EXPERIENCE}], gaps: [{term, source}], leadWith: [term] }` from coverage, skill gaps, facts, vocabulary and dictionary per the rules -- the CAP-21 engine.
- [ ] `SkillDictionary.java`, `AtsVocabulary.java` -- minimal accessors the engine needs (skill by term; a keyword's patterns; all names for placement stripping); no behaviour change.
- [ ] `AtsPostingMatch.java`, `AtsDescriptionScan.java`, `AtsScanService.java` -- the `tailoring` field, filled for SCANNED and NO_KNOWN_KEYWORDS, empty otherwise.
- [ ] `backend/src/test/java/com/jobhunt/ats/scan/TailoringTest.java` -- every matrix row; `AtsScanServiceTest`, `AtsIT` -- both endpoints carry it, empty when unscored.
- [ ] `frontend/src/api/openapi.json` -- regenerate.
- [ ] `frontend/src/AtsMatch.tsx`, `frontend/src/AtsScanner.tsx` + tests -- a "Tailor this resume" section after "Other skills this job names": "Add — your profile backs these" (term, where to put it, the fact quoted), "Real gaps — learn or leave out", "Lead with these in your summary"; each list labelled and hidden when empty, the whole section hidden when all are empty; one line saying these are suggestions and nothing is changed.
- [ ] `README.md` -- document the section and its rules, wrapped at 120 columns.

**Acceptance Criteria:**
- Given a posting whose missing keywords include one a profile fact mentions, when its detail page loads, then it appears under "Add — your profile backs these" with that fact, and the score, keywords and other skills are as before.
- Given the same description pasted into the ATS scanner, when scanned, then the same suggestions appear.
- Given a missing skill no fact mentions, when either page shows suggestions, then it appears only under real gaps.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw -B -q verify` -- expected: BUILD SUCCESS
- `cd frontend && npm test -- --run && npx tsc -b && npx oxlint src` -- expected: all pass, no lint errors
