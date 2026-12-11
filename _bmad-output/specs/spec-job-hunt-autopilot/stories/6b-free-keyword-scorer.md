---
title: 'Free keyword scorer (no API key needed)'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: 'ac63ae907f3db2e35ce58b4b447d442fa07fc9a4'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/6-scoring-qualify-or-drop.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The user has no paid Anthropic API key and can't buy one. Today every posting that passes the prefilter waits in `NEW` forever, so the morning view stays empty.

**Approach:** Give `scoring` a second, free engine: a deterministic keyword scorer that needs no network. With `jobhunt.scoring.engine: auto` (the default), it is used whenever no API key is configured, and Claude whenever one is. It produces the same 0–100 score, a summary and short insights, and goes through the same decision, thresholds and stages as a Claude score.

## Boundaries & Constraints

**Always:**
- **Engine selection:**
  - `jobhunt.scoring.engine` takes `auto | keyword | claude`.
  - `auto` means Claude if `LlmPort.configured()`, else keyword. `keyword` never calls Claude. `claude` keeps story 6's behaviour, including the no-key `PARTIAL`.
  - The prefilter, the transaction per posting with its claim, the decision (`Decision`) and the thresholds are unchanged and shared by both engines.
- **Keyword score:** the sum below, clamped to 0–100.
  - **Title (up to 40):**
    - 40 when the title contains any `search_terms` phrase, matched as whole words, case-insensitive and ignoring punctuation.
    - Otherwise 30 when the title contains the whole word "java" ("JavaScript" doesn't count).
    - Otherwise 15 when it contains a generic engineering word: engineer, developer, SDE, programmer, backend, full stack/fullstack.
    - Otherwise 0.
  - **Skills (up to 40, full kind only):** 8 points for each distinct `keyword_scoring.skills` entry found as a whole word or phrase in the description.
  - **Experience (up to 20, full kind only):**
    - Read the first "N years", "N+ years", "N–M years" or "N to M years" in the description.
    - 20 when its lower bound is within `experience_years`; 10 when none is stated or it is below the range; 0 when it is above the maximum.
  - **Preliminary kind** (no description): title points × 2, capped at 100. The posting is then decided against `thresholds.prelim`, so a search-term title (80) qualifies, a "java" title (60) qualifies, and a generic one (30) is dropped.
  - **Negative titles:** these set the disqualifier to the matched entry (whole word, case-insensitive). The decision then becomes `DROPPED(EXCLUDED)`, the keyword counterpart of Claude's semantic disqualifier.
  - `keyword_scoring.negative_title_terms` (e.g. QA, SDET, Selenium) always apply.
  - `keyword_scoring.negative_unless_java` (e.g. JavaScript, Python) apply only when the title doesn't contain the whole word "java".
- **Profile** (`config/candidate-profile.yaml`):
  - A new optional `keyword_scoring` section holds `skills[]`, `negative_title_terms[]` and `negative_unless_java[]`, loaded and validated by `profile`. Without the section, built-in defaults apply (listed in Design Notes).
  - The user's file and the test copy both get the section.
- **What gets stored:**
  - The score row records `engine` (`CLAUDE` or `KEYWORD`) and `model` null for keyword.
  - The summary names the match, e.g. "Title matches “Java Backend Developer”; 5 of your skills; asks 3–5 years."
  - The insights are 2–4 lines: the title match, the skills found (up to 6, comma-separated), the experience asked against the range, and the negative term when there is one.
- **Run accounting:**
  - Keyword scoring makes no LLM call, adds no tokens and is not counted against the call cap.
  - With `auto` and no key, the Run is not `PARTIAL` because of the missing key.
  - The run-health panel shows "Scoring: keyword (no API key)" or "Scoring: Claude".
- **Restore:** works the same with either engine. A restored posting without a stored score is scored by the active engine, then qualifies.
- **Morning view:** a keyword-scored posting shows a "keyword score" label next to its score.
- **Golden set:** `GoldenSetTest` also runs the real keyword scorer over the golden set and reports its outcomes. A golden posting may carry `expect_keyword` when the keyword engine is expected to differ from Claude. That test is deterministic and runs in CI.

**Human decisions:**
- **No paid key (user, 2026-11-04):** keyword scoring is the free default. Claude is optional and takes over automatically when a key is set.

**Never:**
- Network calls from the keyword engine.
- Rescoring postings already decided by the other engine when a key is added or removed.
- Changing story 6's prefilter rules or thresholds.
- Drafting changes: story 11 handles the no-key drafts.
- New dependencies.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Strong match | `auto`, no key; title "Java Backend Developer"; description has Java, Spring Boot, Kafka, REST, Microservices, Docker; "3-5 years" | 40 + 40 (5 skills = 40) + 20 = 100 → `SCORED`, engine `KEYWORD` | N/A |
| Java title, few skills | "Senior Java Engineer" (no search-term phrase in it); description with Java, SQL; "4+ years" | 30 + 16 + 20 = 66 → `SCORED` | N/A |
| Generic | "Software Engineer" (no search-term phrase in it); description with React only; "8+ years" | 15 + 8 + 0 = 23 → `DROPPED(BELOW_THRESHOLD)` | N/A |
| Java + JS title | "Java / JavaScript Full Stack Developer" | Not disqualified: JavaScript is a language negative and the title has "java" | N/A |
| JS-only title | "JavaScript Developer" | `DROPPED(EXCLUDED)`, disqualifier "JavaScript" | N/A |
| QA title | "QA Automation Engineer (Java)" with `qa` a negative term | `DROPPED(EXCLUDED)`, disqualifier "qa" | N/A |
| Prelim | No description, "Java Developer" | 40 × 2 = 80 → `PRELIM_SCORED` | N/A |
| Prelim generic | No description, "Product Engineer" | 15 × 2 = 30 → `DROPPED(BELOW_THRESHOLD)` | N/A |
| Key present | `auto` with a key | Claude path exactly as story 6 | N/A |
| Forced keyword | `keyword` with a key | Keyword engine; no Claude call | N/A |
| Forced Claude, no key | `claude`, no key | Story 6 behaviour: stays `NEW`, Run `PARTIAL` | Run error names the key |
| Restore, no key | Restore a `STALE` posting, no stored score | Keyword-scored, then qualifies | N/A |
| No section | Profile without `keyword_scoring` | Built-in defaults used | N/A |
| Bad section | `skills` contains a blank entry | Startup fails naming the field | `InvalidCandidateProfileException` |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/scoring/score/PostingScoringService.java` -- the per-posting flow; `scorer.score(posting)` (ClaudeScorer) is the seam. Introduce an engine choice there (e.g. an interface both `ClaudeScorer` and a new `KeywordScorer` implement, returning the existing `ClaudeScore`-like result plus engine and token counts — rename the result type if it reads better), and route by `jobhunt.scoring.engine` + `LlmPort.configured()`. Skip the call-cap and no-key branches for the keyword engine. Keep restore logic (stored score reuse) as is.
- `backend/src/main/java/com/jobhunt/scoring/score/Prefilter.java` -- reuse its whole-word/phrase matching helpers (they handle punctuation-edged terms like `.NET`) for title phrases, skills and negative terms rather than writing new regex code.
- `backend/src/main/java/com/jobhunt/scoring/score/Decision.java`, `ScoreStore.java`, `ScoringProperties.java` -- decision unchanged; store `engine`; add `engine` property (enum, default `AUTO`).
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java`, `profile/internal/ProfileYaml.java`, `CandidateProfileLoader.java` -- add `KeywordScoring(List<String> skills, List<String> negativeTitleTerms, List<String> negativeUnlessJava)` with defaults when absent; validate non-blank entries like the other lists.
- `config/candidate-profile.yaml`, `backend/src/test/resources/candidate-profile.yaml` -- add the `keyword_scoring` section with the defaults.
- `backend/src/main/resources/db/migration/` -- new `V7__scoring_engine.sql`: `scoring_score.engine text not null default 'CLAUDE' check in ('CLAUDE','KEYWORD')`; relax the `model`↔`score` check so a keyword score may have `model` null (keep "score null ⇔ summary null" and the prefilter check). Never edit V1–V6.
- `backend/src/main/java/com/jobhunt/scoring/ScoreQueries.java` / `PostingScore` -- expose `engine`; `inbox` passes it to list/detail responses; `frontend/src/PostingSummary.tsx` shows the label. Run health: expose the active engine (e.g. from a small scoring API `activeEngine()`), shown in `frontend/src/RunHealth.tsx`.
- `backend/src/main/java/com/jobhunt/pipeline/run/ScoringStep.java` -- with keyword scoring there is no "ANTHROPIC_API_KEY is not set" problem; per-posting step rows stay.
- `backend/src/test/resources/scoring/golden-set.yaml`, `GoldenSetTest` -- add the deterministic keyword-engine pass.
- `backend/src/test/java/com/jobhunt/pipeline/run/ScoringRunIT.java` -- add keyword-engine Run cases; existing Claude cases must set `engine: claude` or a configured fake so they keep testing Claude.
- `README.md` -- scoring works without a key; how to switch engines; what the keyword score counts.

## Tasks & Acceptance

**Execution:**
- [x] Profile `keyword_scoring` (record, YAML, defaults, validation, both profile files) + tests.
- [x] `KeywordScorer` (pure) + engine routing in `PostingScoringService` + `ScoringProperties.engine`.
- [x] `V7__scoring_engine.sql`, `ScoreStore` engine column.
- [x] Engine in score queries, inbox responses, run health; frontend labels; regenerate OpenAPI + types.
- [x] Tests: `KeywordScorerTest` covering every matrix row; ScoringRunIT keyword cases (auto no key → decided, no PARTIAL; forced keyword with key → no Claude call; forced Claude without key → story 6 behaviour; restore with no key); GoldenSetTest keyword pass.
- [x] `README.md`.

**Acceptance Criteria:**
- Given the daily instance with no key, when a Run processes the 19 waiting postings, then each is decided (none left `NEW` for lack of a key), the Run isn't `PARTIAL` for the key, and qualifying ones appear in Today with keyword scores.
- Given `./mvnw verify` and the frontend build/lint, then all pass.

## Design Notes

Default `skills`: Java, Spring Boot, Spring, Spring MVC, Spring Data, JPA, Hibernate, Spring Batch, Microservices, REST, Kafka, MQTT, SQL, Oracle, PostgreSQL, MongoDB, React, TypeScript, Angular, GraphQL, Docker, Kubernetes, Maven, Jenkins, Git, Linux, JUnit, Mockito, AWS. Default `negative_title_terms`: QA, SDET, Tester, Test Automation, Selenium, Data Scientist. Default `negative_unless_java`: JavaScript, Node.js, Python, iOS, Android, .NET, PHP, Golang, Ruby. Together they are the keyword counterparts of `exclude.semantic`, applied only by the keyword engine (the prefilter's `exclude.title_terms` still applies to both).

The matrix rows spell out the arithmetic so tests pin it. A search-term phrase counts only when the whole phrase appears in the title ("Software Engineer" does not match the term "Senior Software Engineer").

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: the user chose "Free keyword scorer" on 2026-11-04 when told the app needed a paid key; that answer is this story's intent, so no separate spec stop. Built on story 7's branch (not yet merged, pending the user's screen check), so the preview shows keyword scores.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B3, E3 | Skills that are common English words (REST, React, Spring, Oracle, Git) match "the rest of the team", "react quickly" | medium | `wholeWord` is case-insensitive; scores inflate past thresholds | patch |
| B4, E4 | First "N years" anywhere can be company age ("25 years in business") → ABOVE, 0 points | medium | Regex has no experience cue; prefer a match with an experience cue nearby, else the first | patch |
| B5 | Only the lower bound is compared, not overlap | low | Frozen rule says lower bound | reject |
| B6 | V7 leaves `default 'CLAUDE'` on `engine` | low | Future inserts silently labelled Claude; drop the default after backfill | patch |
| B7 | V7 finds the old check by rendered text with `into strict` | low | V7 not yet applied to any kept database; drop V5's constraint by name | patch |
| B8 | Prefilter rows record the configured engine | low | Cosmetic; prefilter rows are marked by `prefilter_rule` | reject |
| B9 | A Run doesn't record which engine it used | low | Panel reads config at read time; adding the engine to the summary step row is direct | patch |
| B10 | `auto` doesn't fall back when a key is set but unusable | low | User has no key; README note instead of fallback logic | patch (docs) |
| B11 | Blank `JOBHUNT_SCORING_ENGINE` fails startup outside Compose | medium | `.env.example` ships it blank and the README sources `.env` for dev runs | patch |
| B12 | Untested: keyword ignores the cap; keyword exception path; mixed engines | gap | First two are direct tests | patch (first two) |
| B13 | Keyword prelim scores drop generic description-less titles for good | low | Intended trade-off of the frozen title-only rule; README states it | patch (docs) |
| B14, B1, E6 | README rule worded backwards, labels incomplete, Javadoc stale, Today-vs-week expectation | low | Doc corrections | patch |
| B15 | `title()` recomputes words per posting | low | Negligible at hundreds of postings a day | reject |
| B2 | Golden case passes by one point via "No Java." | low | Documents the engine's naivety; negation handling adds complexity | reject |
| B-scale | Keyword and Claude scores share one sort | low | Engines rarely mix; the frozen points table sets the scale | reject |
| B-diff | Review diff omits the OpenAPI snapshot | false | Generated; `OpenApiSnapshotTest` passed | reject |
| E1 | Non-breaking spaces stop "Spring Boot" and "3 years" matching | low | Direct whitespace normalization | patch |
| E2 | Multi-word negative terms miss hyphenated or slashed titles | low | Use `Prefilter.words` normalization as `title()` does | patch |
| E5 | "C++" vs "C#" titles equal after punctuation stripping | low | No such search terms in the profile | reject |
| V1 | Inbox `scoreEngine` never asserted | gap | Pre-verified | patch |
