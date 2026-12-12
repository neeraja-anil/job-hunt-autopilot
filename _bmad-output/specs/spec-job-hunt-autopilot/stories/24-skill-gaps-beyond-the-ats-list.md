---
title: 'Skill gaps beyond the ATS list'
type: 'feature'
created: '2026-12-12'
baseline_commit: '30364f6d3d8b900b9ee7008139ef13794ffd9285'
status: 'done'
route: 'dispatch'
review_loop_iteration: 1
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
- Overlaps — longer name wins across both lists (decision, 2026-12-12): in the description, the longest matched name wins wherever vocabulary and dictionary matches overlap (equal length: the vocabulary wins), and a winning match hides every shorter one inside it. So "React Native" is reported as a dictionary skill even when the vocabulary has React, and "Spring" is not reported inside "Spring Boot".
- Other spellings shown (decision, 2026-12-12): a dictionary skill is left out only when the vocabulary actually matched one of that skill's names (ignoring case) in this description. A vocabulary "PostgreSQL" without a "Postgres" alias therefore does not hide a description's "Postgres": it shows under other skills.
- Lenient resume check (decision, 2026-12-12): a skill is in the resume when any of its names matches the resume text ignoring case (case-sensitive flags apply to descriptions only), also when a version number follows directly ("C++17", "Python3", "Java8", "Vue3"); an entry may declare resume-only short forms matched in exact case as whole terms ("Go" for Golang). No masking on the resume side.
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
| Longer name across lists | Vocabulary has React; JD says "React Native"; resume lacks it | React Native in `skillGaps` | N/A |
| Other spelling | Vocabulary has PostgreSQL (no Postgres alias); JD says "Postgres"; resume lacks both | PostgreSQL in `skillGaps` | N/A |
| Lenient resume | JD names Bash, C++ and Golang; resume says "bash", "C++17" and "Go" | none listed | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/ats/scan/AtsVocabulary.java` -- `termPattern`, mention/coverage rules; reuse the pattern, do not change scoring.
- `backend/src/main/java/com/jobhunt/ats/scan/AtsScanService.java` -- `scan` (posting) and `scanDescription` (pasted); posting scan returns NO_KNOWN_KEYWORDS before reading resume text — must still read text there to compute gaps, keeping the returned state unchanged.
- `backend/src/main/java/com/jobhunt/ats/scan/AtsPostingMatch.java`, `AtsDescriptionScan.java` -- response records with `@Schema`; `unscored(...)` factories.
- `backend/src/test/java/com/jobhunt/ats/scan/AtsScanServiceTest.java`, `AtsVocabularyTest.java`, `backend/src/test/java/com/jobhunt/ats/AtsIT.java` -- existing tests to extend.
- `backend/src/test/java/com/jobhunt/OpenApiSnapshotTest.java` -- regenerate `frontend/src/api/openapi.json` with `-Dopenapi.write=true`, then `npm run gen:api`.
- `frontend/src/AtsMatch.tsx` -- `Scanned`, `Unscored` (NO_KNOWN_KEYWORDS), `KeywordBreakdown`; `frontend/src/AtsScanner.tsx` -- `Results`. Tests: `AtsMatch.test.tsx`, `AtsScanner.test.tsx`.
- `README.md` -- ATS section: describe the new list.
- `backend/src/main/java/com/jobhunt/resumes/ResumeTexts.java` -- `text(hash)` throws `ResumeTextUnavailableException` when the stored PDF is missing or altered; `AtsController.unreadable` maps it to 500.
- Previous attempt (reverted after review, loop 1): rebuilt from its diff; see the Spec Change Log KEEP list.

## Tasks & Acceptance

**Execution:**
- [x] `backend/src/main/java/com/jobhunt/ats/scan/SkillDictionary.java` -- new: curated list (~100–150 entries: languages, frameworks, databases, messaging, cloud, DevOps, testing, frontend) of term + aliases + case-sensitive flag, and `gaps(description, resumeText, AtsVocabulary)` applying the masking and ordering rules -- the CAP-20 engine.
- [x] `backend/src/main/java/com/jobhunt/ats/scan/AtsVocabulary.java` -- expose what masking needs (vocabulary patterns or a `mask(text)` helper) without changing scoring.
- [x] `AtsPostingMatch.java`, `AtsDescriptionScan.java`, `AtsScanService.java` -- add required `skillGaps: string[]` (documented) and fill it per the rules.
- [x] `backend/src/test/java/com/jobhunt/ats/scan/SkillDictionaryTest.java` -- every matrix row plus: no duplicate terms/aliases across entries, every alias whole-term matches itself, case-sensitive entries ignore lower-case prose.
- [x] `AtsScanServiceTest.java`, `AtsIT.java` -- gaps on posting and pasted scans, including NO_KNOWN_KEYWORDS; empty for no description / no resume.
- [x] `frontend/src/api/openapi.json` -- regenerate.
- [x] `frontend/src/AtsMatch.tsx`, `frontend/src/AtsScanner.tsx` + tests -- an "Other skills this job names" list (`aria-label`) under the keyword breakdown, and under the NO_KNOWN_KEYWORDS message; a short note that these do not affect the score; hidden when empty.
- [x] `README.md` -- document it (rules as amended; wrap at 120 columns like the rest of the file).
- [x] `SkillDictionary.java` (review fixes) -- every entry that is also an ordinary English word is case-sensitive or alias-only, including React, Angular, Svelte, Hibernate, Swagger, Maven and Airflow, with tests; add common JD terms (SQL, NoSQL, REST, Microservices, CI/CD, Agile, Scrum, Tableau, Power BI, Dart, Perl) and the alias Mongo; the size test allows up to 200 entries.
- [x] `AtsScanService.java` (review fix) -- on the NO_KNOWN_KEYWORDS posting path, an unavailable resume text (`ResumeTextUnavailableException`) gives empty gaps and the same NO_KNOWN_KEYWORDS answer as before this story, not a 500; test it.
- [x] `frontend/src/AtsMatch.tsx` + tests (review fixes) -- the note under the list also says what to do: if you have the skill, add it to the resume (and to `ats.keywords` to score it); never add one you don't have. Test that the list is hidden for NO_RESUME and NO_RESUME_TEXT; wrap edited doc comments at 120 columns.

**Acceptance Criteria:**
- Given a posting whose description names skills outside the profile vocabulary that the latest resume lacks, when its detail page loads, then those skills appear under "Other skills this job names" and the score equals the pre-story score.
- Given the same description pasted into the ATS scanner, when scanned, then the same list appears.
- Given an existing vocabulary term, when it is missing from the resume, then it appears only in Missing keywords.

## Spec Change Log

- Loop 1 (2026-12-12). Trigger: review found the frozen overlap rule hid more specific skills (vocabulary React hid React Native; AWS hid AWS Lambda; Docker hid Docker Compose), the name-equality drop hid other spellings (vocabulary PostgreSQL vs a description's Postgres showed in neither list), and the strict resume check gave false gaps (resume "bash", "C++17", "Go"). The human chose all three rule changes; the frozen block now records them as decisions. Amended: Code Map (previous attempt, `ResumeTexts`), Tasks (review fixes folded in). Known-bad state avoided: a gap list that silently omits specific skills or lists skills the resume has. KEEP: the 150-entry generic dictionary grouped by area with term/aliases/case flag; `skillGaps` placed after `keywords` in both records with its `@Schema` text; the exported `SkillGaps` component reused by the scanner with heading "Other skills this job names", hidden when empty; ordering most mentions then term; the whole-dictionary tests (no name twice, every name matches itself, no bare short words).

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | blind + edge | Vocabulary masking hides longer dictionary skills (React Native, AWS Lambda, Docker Compose) | medium | `mask` runs before the longest-first pass; rule in frozen block | intent_gap → human chose "longer name wins" |
| 2 | edge | Name-equality drop hides a dictionary alias the vocabulary lacks (PostgreSQL/Postgres) | medium | `coveredBy(names)` skips the skill though the vocabulary matched nothing | intent_gap → human chose "show other spellings" |
| 3 | blind + edge | Case-sensitive patterns used on the resume give false gaps ("bash", "jest", "spring boot") | medium | `Skill.in` uses the cased patterns | intent_gap → human chose "lenient resume check" |
| 4 | blind | Resume "C++17", "Python3", "Java8" not recognised → false gaps | medium | lookahead rejects a trailing digit | intent_gap → lenient resume check |
| 5 | blind | Resume "Languages: Go" → false Golang gap | medium | bare Go is never a name | intent_gap → lenient resume check |
| 6 | blind | React, Angular, Svelte, Hibernate, Swagger, Maven, Airflow match English prose ("react quickly") | medium | declared `skill(...)`, not `cased(...)`; spec requires English words cased | patch (folded into tasks) |
| 7 | edge + verify | NO_KNOWN_KEYWORDS posting scan now 500s when the stored resume PDF is missing | medium | `text(hash)` moved before the state check; `AtsController.unreadable` → 500 | patch (folded into tasks) |
| 8 | blind | Common JD terms missing (SQL, REST, Microservices, CI/CD, Agile…); size test caps at 150 | medium | list and `hasSizeBetween(100, 150)` | patch (folded into tasks) |
| 9 | blind | UI note gives no next step | low | text only | patch (folded into tasks) |
| 10 | blind | No frontend test that the list hides for NO_RESUME / NO_RESUME_TEXT | low | tests read | patch (folded into tasks) |
| 11 | blind | Edited README line and doc comment exceed the 120-column wrap | low | line lengths | patch (folded into tasks) |
| 12 | blind + edge | All-caps descriptions miss case-sensitive skills (RUST, SPRING) | low | rare in JDs; fix adds variants | reject |
| 13 | blind | Capitalised sentence starts match cased skills ("Spring 2027 intake") | low | rare; no simple fix | reject |
| 14 | blind | Posting vs pasted scan differ when no known keywords and resume unreadable | low | pre-existing state precedence, which the spec keeps | reject |
| 15 | blind | Readable-text rule written twice (service and dictionary) | low | harmless duplication; tests call `gaps` directly | reject |
| 16 | blind | Short acronyms (SNS, ECS, RDS, DDD, S3, SQS) match in any case | low | rare in tech postings; fix changes many entries | reject |
| 17 | verify | Equal-length tiebreak ("vocabulary wins") has no test that fails when it is removed | low | only same-span test exists; stable sort hides it | patch |
| 18 | edge | Profile vocabulary aliases another dictionary skill (AWS alias Azure) so a JD's Azure shows in neither list | false | the profile deliberately makes Azure/GCP AWS aliases ("any cloud"); the vocabulary matched it, so it is covered by the user's own rule | reject |
| 19 | blind + edge | Resume-only "Go" matches "Go-live", "Go-To-Market", hiding a Golang gap | medium | `termPattern("Go", true)` allows a following hyphen | patch |
| 20 | blind + edge | Lenient resume check counts English prose ("the rest of the team", "at the helm") as REST/Helm | low | follows the human's lenient-resume decision; a hidden gap is less harmful than a false one | reject (raise at review) |
| 21 | blind + edge | Note/README tell the user to add an other-spelling gap (PostgreSQL) to `ats.keywords`, where it already is; a duplicate term fails validation | medium | note text; profile rejects repeated terms | patch |
| 22 | edge | "Rest assured, we offer…" gives a false REST Assured gap | medium | `skill("REST Assured", …)` matches any case | patch |
| 23 | blind | Java/enterprise terms missing (J2EE, JPA, JDBC, Servlets/JSP, bare Oracle, PL/SQL, T-SQL); "PL/SQL" reported as a SQL gap | medium | dictionary list; "/" splits PL/SQL | patch |
| 24 | blind | Common mixed-case spellings miss cased skills ("Rest API", "Restful", "Reactjs", "Angularjs") | low | aliases only cover other casings; additions are data only | patch |
| 25 | blind | Description side rejects glued versions ("Java8") while the resume accepts them | low | frozen whole-term rule for descriptions; rare in JDs | reject |
| 26 | blind | Resume side: a specific skill counts as the general one ("React Native" as React, "PL/SQL" as SQL) | low | specific usually implies general; rare harm | reject |
| 27 | blind | `ResumeTextUnavailableException` swallowed on the NO_KNOWN_KEYWORDS path with no log | low | one warn log by hash | patch |
| 28 | blind | README tells the reader to "use Golang…" and names R, which has no entry | low | doc text | patch |
| 29 | blind | Spec task text out of date (masking, 100–150) | low | fix edits this spec | reject |
| 30 | blind | Keyword note now renders after the skill-gaps note, two near-identical warnings stacked | low | move back under the breakdown | patch |
| 31 | blind | `aria-label` duplicates the `<h4>` text | low | no user harm | reject |
| 32 | blind | Spec Code Map held a scratchpad path | low | line replaced by a pointer to the change log | patch (done in spec) |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw -B -q verify` -- expected: BUILD SUCCESS
- `cd frontend && npm test -- --run && npx tsc -b && npx oxlint src` -- expected: all pass, no lint errors
