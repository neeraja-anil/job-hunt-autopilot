---
title: 'Scoring and qualify-or-drop'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '8bb6daff159640900c55be9a5bcb662817b406c9'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Every eligible posting stays `NEW`. Nothing removes the excluded and unrelated ones, or tells the user which jobs fit and why. CAP-2 needs every eligible posting scored 0–100 against the profile, and decided once: qualified or dropped.

**Approach:** Add a `scoring` step to every Run, after collection (AD-10, AD-12, AD-16). It works in three stages:
- **Prefilter:** a deterministic profile check drops excluded postings without any Claude call.
- **Score:** Claude Haiku 5.5 scores the rest through `LlmPort` with structured output. A posting with a description gets a full score with insights; one without gets a preliminary score from title, company and location only.
- **Decide:** in the same transaction as the score, the posting becomes `SCORED`, `PRELIM_SCORED` or `DROPPED`.

The first real `LlmPort` adapter, on the Anthropic Java SDK, ships with it.

## Boundaries & Constraints

**Always:**
- **Which postings:** the step takes postings in `NEW` only, one at a time. It claims each with `FOR UPDATE SKIP LOCKED` before any Claude call, writes the score to `scoring`'s own table, and decides the stage in that same transaction. A full Run scores every `NEW` posting; a targeted Run scores only its posting ids that are `NEW`.
- **Prefilter** (before any Claude call; a match means `DROPPED(EXCLUDED)`, stored with the rule that matched):
  - `exclude.company`: normalized, case-insensitive equality.
  - `exclude.title_terms`: whole word, case-insensitive. "SAP" drops "SAP Consultant" but not "Sapient"; ".NET" matches as a token.
  - `pay_floor_lpa`: drop only when the stated *maximum* INR yearly pay is below the floor ("INR 500,000–800,000 per year" is kept, "INR 400,000–600,000 per year" is dropped). Monthly INR is ×12. Any other currency, period, or unparseable text means keep.
  - Remote location: drop when the posting is `REMOTE` and its `location_restrictions` are non-empty and none of them includes India. The regions that include India are India, Asia, APAC / Asia Pacific, South Asia, Worldwide, Anywhere and Global.
  - On-site or hybrid location: drop when the posting is `ONSITE` or `HYBRID` and its location names none of `locations.onsite_hybrid`. Matching is case-insensitive with these aliases: Bengaluru = Bangalore, Cochin / Ernakulam / Infopark = Kochi, Trivandrum / Technopark = Thiruvananthapuram. Kerala also matches any Kerala city in the list. `UNKNOWN` work mode is never dropped on location.
- **Claude:**
  - **Full score** (the posting has a description): the prompt carries the profile facts, the experience range, and `exclude.semantic` as hard disqualifiers. The structured result is `{score 0–100, disqualifier: null | which semantic rule, experience_fit, insights[] (2–4 short points), summary}`. A disqualifier means `DROPPED(EXCLUDED)`, whatever the score.
  - **Preliminary score** (no description): title, company and location only. The result is `{score, summary}`.
  - The model and effort come from config per `LlmUse` (scoring: `claude-haiku-5-5`, effort `low`).
- **Decision:**
  - Full: score ≥ `thresholds.full` → `SCORED`, otherwise `DROPPED(BELOW_THRESHOLD)`.
  - Preliminary: score ≥ `thresholds.prelim` → `PRELIM_SCORED`, otherwise `DROPPED(BELOW_THRESHOLD)`.
  - Dropped postings keep their score.
- **Failures:**
  - A Claude error, refusal, or invalid output increments `attempts` and stores `last_error`, leaving the stage `NEW`. A third failure moves the posting to `NEEDS_ATTENTION`. The Run continues with the next posting.
- **Spending limits:**
  - **LLM call cap:** a per-Run cap, `jobhunt.scoring.max-llm-calls-per-run` (default 300). When it's reached the step stops, the remaining postings stay `NEW`, and the Run is `PARTIAL`.
  - **No API key:** with `ANTHROPIC_API_KEY` blank, the prefilter still runs. Postings that would need Claude stay `NEW` with no attempt counted, and the Run is `PARTIAL` with the error "ANTHROPIC_API_KEY is not set".
- **Run accounting:** the Run records its LLM calls and input/output tokens. Every posting attempt is a `pipeline_run_step` row (`SCORING`, posting id, stage before and after, outcome).
- **Golden set:** a fixed golden set of example postings, with the expected qualify/drop for each, lives in test resources. CI checks the prefilter and decision logic against it with a fake `LlmPort`. A manual, opt-in test runs the same set against real Claude and reports per-posting scores; it never runs in CI.

**Human decisions:**
- **Spec checkpoint (2026-11-04):** the user approved this spec as written, including the prefilter rules, region list, aliases, 300-call cap, Haiku at effort `low`, and no-key behavior.
- **Size:** the user chose to keep the full spec (about 3,500 tokens) as one story.

**Never:**
- Contacts, drafts, or any posting UI (stories 7, 8, 11).
- Re-scoring a posting already scored. The exception is `PRELIM_SCORED` → `NEW` via `attachFullDescription` (story 12), which this step then scores as full.
- Threshold checks outside `scoring`.
- Calling Claude for a prefilter-excluded posting.
- Sending the user's email or profile contact details to Claude. Only `facts`, ranges and rules are sent.
- Streaming, tools, or batches.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Java backend, full | `NEW`, "Java Backend Developer", Spring Boot description, Kochi hybrid; Claude 78 | Score row, `SCORED`, insights stored | N/A |
| Unrelated, full | "Mechanical Design Engineer"; Claude 12 | `DROPPED(BELOW_THRESHOLD)`, score kept | N/A |
| Semantic exclusion | "QA Automation Engineer (Selenium, Java)"; Claude 65 with disqualifier | `DROPPED(EXCLUDED)` | N/A |
| Preliminary | No description, "Java Developer"; Claude 55 | `PRELIM_SCORED` | N/A |
| Excluded company | Company "Example Tech Pvt Ltd" | `DROPPED(EXCLUDED)`, no Claude call | N/A |
| Title term | "Salesforce Developer" / "SAP Consultant" | `DROPPED(EXCLUDED)`, no Claude call | N/A |
| Senior kept | "Senior Java Developer" | Goes to Claude (no title rule) | N/A |
| Pay below floor | `salary_text` "INR 300,000–500,000 per year", floor 6 | `DROPPED(EXCLUDED)`, no Claude call | N/A |
| Pay unknown | "USD 3,000 per month" or none | Goes to Claude | N/A |
| Remote, US only | `REMOTE`, restrictions ["United States"] | `DROPPED(EXCLUDED)` | N/A |
| Remote, APAC | `REMOTE`, restrictions ["APAC"] | Goes to Claude | N/A |
| On-site elsewhere | `ONSITE`, "Pune" | `DROPPED(EXCLUDED)` | N/A |
| On-site alias | `HYBRID`, "Bengaluru, Karnataka" | Goes to Claude | N/A |
| Claude fails | Claude throws or refuses, attempts 0 → 1 | Stage `NEW`, attempts 1, `last_error` set | Step continues |
| Third failure | attempts 2 → 3 | `NEEDS_ATTENTION` | N/A |
| Cap | 301 `NEW` postings, cap 300 | 300 scored, 1 left `NEW`, Run `PARTIAL` | N/A |
| No key | Key blank | Prefilter drops applied; others stay `NEW`, attempts unchanged; Run `PARTIAL` | Run error names the key |
| Targeted | Targeted Run over one `NEW` posting | Only that posting scored | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/platform/llm/LlmPort.java`, `LlmRequest`, `LlmResponse`, `LlmUse` -- the port; `backend/src/test/java/com/jobhunt/platform/llm/FakeLlmPort.java` is the test fake (extend it to script outputs/failures per call). Add the real adapter in `platform/llm` (e.g. `AnthropicLlmAdapter`), the only class importing `com.anthropic.*` (add an ArchUnit rule like the HTTP-client one).
- Anthropic Java SDK `com.anthropic:anthropic-java:3.2.0` (Stack table; add to `backend/pom.xml`). Client: `AnthropicOkHttpClient.builder().apiKey(key).build()` (key from `${ANTHROPIC_API_KEY:}`; build the bean even when blank and report "not configured" instead of calling). Structured output: `MessageCreateParams.builder().model(id).maxTokens(n).outputConfig(MyRecord.class).system(...).addUserMessage(...).build()` → `client.messages().create(params)`; typed result via `content().stream().flatMap(cb -> cb.text().stream())` → `.text()`. Effort lives in `OutputConfig` (`OutputConfig.builder().effort(OutputConfig.Effort.LOW)`); if the class-based `outputConfig(Class)` overload can't also carry effort, build the `OutputConfig` with an explicit JSON schema format instead — let the compiler decide, don't research. Check `stopReason()` for refusal before reading content; usage via `response.usage().inputTokens()/outputTokens()`. Errors: `com.anthropic.errors.*` (`RateLimitException`, `AnthropicServiceException`); SDK retries 2× by default. Haiku 5.5: omit `thinking`; no temperature/top_p; no assistant prefill.
- `backend/src/main/resources/application.yml` -- add `jobhunt.llm.uses.{scoring,drafting,extraction}.{model,effort,max-tokens}` (scoring `claude-haiku-5-5`/`low`; drafting and extraction `claude-opus-5-5`/`medium`, used later) and `jobhunt.scoring.max-llm-calls-per-run: 300`.
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java` -- `facts`, `exclude {company, titleTerms, semantic}`, `experienceYears`, `payFloorLpa`, `locations {remote, onsiteHybrid}`, `thresholds {prelim, full}`, `version`. Store `profile_version` on each score.
- `backend/src/main/java/com/jobhunt/scoring/package-info.java` -- allowed deps `sourcing`, `profile`; add `platform` only if Modulith requires it for `LlmPort` (platform is shared — check how sourcing uses `OutboundHttp` without declaring it).
- `backend/src/main/java/com/jobhunt/sourcing/` -- add the public read/claim surface scoring needs, implemented in `sourcing/posting`:
  - `PostingClaims`: `claimNew(UUID postingId)` → `Optional<PostingForScoring>`, which takes the row lock `FOR UPDATE SKIP LOCKED` inside the caller's transaction and is empty if it is not `NEW` or is locked; and `newPostingIds(limit)` plus a filter for targeted ids.
  - `PostingForScoring`: id, title, company, location, work mode, restrictions, description, salary text, attempts.
  - `recordFailure(id, Stage.NEW, error)`: attempts++ and `last_error`; at 3 → `NEEDS_ATTENTION` through the AD-3 transition.
  - Reuse `PostingStages.advanceStage/drop`. Their `TransactionTemplate` joins the caller's transaction (`PROPAGATION_REQUIRED`), so the score and decision commit together.
- `backend/src/main/java/com/jobhunt/sourcing/posting/PostingStageService.java`, `StageTransitions.java` -- the CAS and the AD-3 table (`NEW → SCORED/PRELIM_SCORED/DROPPED/NEEDS_ATTENTION` already allowed).
- `backend/src/main/java/com/jobhunt/sourcing/posting/Normalization.java` -- reuse `company()` for the excluded-company match (expose what scoring needs through a public helper rather than duplicating).
- `backend/src/main/java/com/jobhunt/sourcing/source/SalaryText.java` -- the format being parsed: `"INR 900,000–2,000,000 per year"`, `"from EUR 50,000 per year"`, `"up to USD 3,000 per month"`, plain `"10"`.
- `backend/src/main/java/com/jobhunt/pipeline/run/RunExecutor.java`, `CollectionStep.java`, `Step.java`, `StepAttempt.java`, `RunStore.java` -- add a `ScoringStep` after collection for full Runs and as the only step for targeted Runs. It calls a public scoring API (e.g. `com.jobhunt.scoring.PostingScoring.scoreNext(...)` returning per-posting outcomes and token counts). Fold its status into the Run's: collection `SUCCESS` + scoring capped / no key / any failure → `PARTIAL`. Update `pipeline_run.llm_calls` and the token columns. Pipeline already may depend on `scoring`.
- `backend/src/main/resources/db/migration/` -- new `V5__scoring_scores.sql`:
  - `scoring_score` (id, posting_id, kind `PRELIM`/`FULL`, score 0–100 check, disqualifier, prefilter_rule, experience_fit, insights `text[]`, summary, model, profile_version, input/output tokens, created_at), one row per decided posting (unique on posting_id);
  - alter the `pipeline_run_step.step` check to allow `SCORING`.
  - Never edit V1–V4.
- `backend/src/main/java/com/jobhunt/inbox/runhealth/*` + `frontend/src/RunHealth.tsx` -- show the last full Run's LLM calls and tokens (already stored columns). Regenerate the OpenAPI snapshot and types if the response changes.
- `backend/src/test/resources/scoring/golden-set.yaml` -- new: about 20 postings (Java backend and full-stack across sources; QA/SDET, JavaScript-only, Python-only, SAP, mechanical; excluded company; low pay; US-only remote; Pune on-site), each with the expected outcome. Its manual eval test is tagged and excluded from Surefire and Failsafe by default, and runs with `-Dgolden.eval=true` plus a key.
- `README.md` -- `ANTHROPIC_API_KEY` in `.env`, cost note, how to run the golden eval.

## Tasks & Acceptance

**Execution:**
- [x] `backend/pom.xml`, `platform/llm/AnthropicLlmAdapter.java`, config properties, ArchUnit rule -- the real `LlmPort`.
- [x] `sourcing` public claim/read/failure API and its implementation + tests.
- [x] `scoring/**` -- `Prefilter` (pure), prompt building, structured output records, `PostingScoring` service (claim → prefilter → Claude → score row → decision, one transaction per posting), cap and no-key handling.
- [x] `V5__scoring_scores.sql`.
- [x] `pipeline/run/ScoringStep.java` + RunExecutor/RunStore wiring, step rows, LLM totals, status folding.
- [x] Run-health LLM totals in API and panel.
- [x] Tests: `PrefilterTest` covering every prefilter matrix row and alias; decision unit tests; IT (Testcontainers + `FakeLlmPort`) for full and targeted Runs, failure → attempts → `NEEDS_ATTENTION`, cap → `PARTIAL`, no key → `PARTIAL` with postings untouched, score + stage atomic (a failing decision write leaves no score row); golden-set test with a fake that returns the expected scores, asserting outcomes; the opt-in real-Claude golden eval.
- [x] `README.md`.

**Acceptance Criteria:**
- Given `./mvnw verify` and the frontend build/lint, then all pass, no test calls the real Anthropic API, and `ApplicationModules.verify()` is green.
- Given a key and `-Dgolden.eval=true`, when the manual eval runs, then it prints every golden posting's score and outcome and fails if any expected qualify/drop is wrong.

## Design Notes

One transaction per posting, holding the row lock across the Claude call (seconds, Haiku), is what AD-3 asks for: a second Run (or a crashed one's successor) can never pay for the same posting twice, and the score and stage can never disagree.

The prefilter is deliberately conservative — it only drops on rules the profile states exactly; anything fuzzy (experience, "JavaScript-only") is Claude's call in the full score, where a wrong guess costs a score, not a silently lost posting.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B1, E9 | Any location containing "Kerala" (e.g. "Thrissur, Kerala") passes when the list has one Kerala city | medium | `keralaOnly = names(text, KERALA)` is true for any mention; contradicts the "just Kerala" rule | patch |
| B2, E10 | Calicut/Alleppey/Trichur/Quilon/Kakkanad spellings not aliased | low | `PLACE_ALIASES` lacks them; direct map entries | patch |
| E11 | Infopark campuses outside Kochi pass a Kochi rule | low | Infopark adapter always says "Infopark, Kochi"; other campuses not in any source | reject |
| B3, E6 | Disqualifier text not in `exclude.semantic` (e.g. "No disqualifier applies") drops the posting as EXCLUDED | medium | `ClaudeScorer.full` accepts any non-none string | patch |
| B4 | Posting text can close the `<posting>` block and inject instructions | low | Raw insertion; escaping `<`/`>` is direct | patch |
| B5 | Scoring rubric hard-codes "Java backend / full-stack" instead of reading the profile | medium | Changing `search_terms` never changes scoring; AD-12 makes the profile the one source | patch |
| B6, E2, E3 | Reaching the cap also stops the free prefilter; cap 0 passes validation; `leftByCap` over-counts | low | `tally.llmCalls >= cap` checked before prefilter | patch |
| B7, E1 | More than 10,000 `NEW` postings silently truncated | low | Daily volume is in the hundreds; unreachable in practice | reject |
| B8, E4 | Transaction and row lock held across the Claude call | low | Chosen in Design Notes (AD-3 claim); one Run at a time; Postgres idle-in-transaction timeout is off by default | reject |
| B9, V3 | Adapter response mapping (refusal, max_tokens, empty, invalid output, tokens kept) untested | gap | Pre-verified: only request building is tested | patch |
| B10 | Golden eval compares only qualified vs not, so a missed disqualifier passes | low | Direct: compare the actual outcome with `expect` | patch |
| B11 | No run-wide SCORING row for no key, cap, or nothing to score | low | Only per-posting rows; a summary row is direct | patch |
| B12 | `addLlmUsage` and `insertStep` not atomic | low | Two writes in one try; one transaction is direct | patch |
| B13, E7 | ".NET" does not match "ASP.NET"/"VB.NET" | low | Boundary applied on punctuation edges; the profile means .NET roles | patch |
| B14 | "Never sends contact details" test cannot fail | low | Its inputs contain no email or phone | patch |
| B15 | Call counted before the request is made | low | Only a prompt-building error triggers it; unreachable with valid inputs | reject |
| E5 | Shutdown mid-call records a spurious failed attempt | low | Rare; one attempt of three; retried next Run | reject |
| E8 | ONSITE/HYBRID with blank or vague location ("Pan India", "Multiple locations") dropped | medium | Postings that may include the user's cities are lost; keep and leave to Claude | patch |
| E12 | "Indian subcontinent" / "IN" restriction treated as excluding India | low | Direct addition to the India-inclusive list | patch |
| E13 | No-key Run applies prefilter drops | false | Spec matrix row "No key": prefilter drops applied | reject |
| V1 | Scoring after a failed collection untested | gap | Pre-verified: no test has a `NEW` posting when collection fails | patch |
| V2 | Scoring step's own failure path untested | gap | Pre-verified: no test makes `PostingScoring` throw | patch |
