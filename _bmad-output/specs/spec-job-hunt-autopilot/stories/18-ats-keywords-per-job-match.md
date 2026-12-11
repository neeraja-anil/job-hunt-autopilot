---
title: 'ATS keywords and per-job match'
type: 'feature'
created: '2026-11-22'
status: 'done'
baseline_commit: 'cb8ddef8afdb36340ce24d38411d7002b6c28794'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/SPEC.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The user can't tell how a resume version reads to an ATS for a given job, or which of that job's important keywords it lacks, without running the resume-pipeline skill by hand (CAP-18).

**Approach:** Copy the skill's weighted keyword vocabulary into the profile, read each stored resume PDF's text the way an ATS does, and show every posting's match and missing keywords for a chosen resume version on its detail page, using the skill's deterministic rules.

## Boundaries & Constraints

**Always:**
- **Vocabulary:** a new `ats.keywords` list in `config/candidate-profile.yaml`, each entry `term`, `aliases` (list, may be empty), `weight` (1, 2 or 3). Seed it once from the resume-pipeline skill's `target.json`, which lives outside the repo: its `keywords` plus every `variants[].keywords`, merged by term (case-insensitive): highest weight, all aliases. The app never reads that path at runtime. A missing `ats` section means an empty vocabulary; a bad entry (blank term, weight outside 1–3, duplicate term) fails startup like other profile errors.
- **Matching (port of resume-pipeline `lens.py`):** a term or alias matches case-insensitively when not touching a letter or digit on either side (`(?<![A-Za-z0-9])…(?![A-Za-z0-9])`, quoted). A keyword is *mentioned* by the job when its term or an alias appears in the description, and *found* when one appears in the resume text.
- **Score:** `round(100 × weight found ÷ weight mentioned)` over the mentioned keywords; pass mark 80. Mentioned keywords are listed by weight (desc) then term, each found or missing. No mentioned keyword → state `NO_KNOWN_KEYWORDS`, never 0%.
- **Resume text:** extracted from the stored PDF (Apache PDFBox, plain text in reading order), exposed by the `resumes` module, computed once per hash and kept in memory (files never change). A PDF yielding no letters → state `NO_RESUME_TEXT` ("an ATS would read nothing from this file").
- **API:** `GET /api/ats/postings/{postingId}?resume={hash}`; `resume` omitted = latest version. Read-only; nothing stored. Unknown posting or hash → 404.
- **UI:** an **ATS match** section on posting detail: resume version picker (latest selected), score with Pass/Needs work, missing keywords first (weight shown), then found ones, and the note "Add a keyword only where the skill is real." Component tests for every state.
- **Module:** a new `ats` module (`allowedDependencies = { "sourcing", "profile", "resumes" }`); only `resumes` touches PDF bytes.

**Never:** any network call or LLM; changing or tailoring a resume; storing scans or pasted text; reading the resume-pipeline workspace at runtime; touching the keyword scoring engine's `keyword_scoring.skills`; the paste-a-description page (story 19).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Match | JD mentions Java(3), Kafka(2), Redis(2); resume has Java, Redis | 71%, Needs work; missing Kafka; found Java, Redis | N/A |
| Alias | JD says "SpringBoot"; resume says "Spring framework" | Spring Boot mentioned and found | N/A |
| Whole term | JD says "Reactive"; vocabulary has React | React not mentioned | N/A |
| Pass | All mentioned found | 100%, Pass | N/A |
| No keywords | JD mentions none of the vocabulary | `NO_KNOWN_KEYWORDS` shown, no % | N/A |
| Preliminary | Posting without description | "Attach a description to scan" | N/A |
| No resume | No version uploaded | "Upload a resume to scan" | N/A |
| Image PDF | Resume PDF with no text layer | `NO_RESUME_TEXT` message | N/A |
| Pick version | Older hash chosen | Scored against that version | Unknown hash → 404 |
| Bad profile | `weight: 5` in `ats.keywords` | Startup fails naming the entry | Like other profile errors |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java`, `internal/ProfileYaml.java`, `internal/CandidateProfileLoader.java` -- add the `ats` section and its validation, following `keywordScoring`'s pattern; `searchTerms`/`locations` stay as they are.
- `backend/src/main/java/com/jobhunt/profile/SkillMatcher.java` -- existing whole-word matcher for `keyword_scoring`; do not change it. ATS uses the lens.py rule above.
- `backend/src/main/java/com/jobhunt/resumes/ResumeVersions.java`, `store/ResumeFiles.java` -- public read API; add text extraction (new public method or interface) over the stored file.
- `backend/src/main/java/com/jobhunt/sourcing/PostingQueries.java`, `PostingDetail.java` -- posting description for the scan.
- `backend/src/main/java/com/jobhunt/*/package-info.java` -- module declarations; `ModularityTests` verifies them.
- `frontend/src/PostingDetail.tsx`, `frontend/src/Resumes.tsx` (`GET /api/resumes` list) -- where the section goes, and the version list.
- The resume-pipeline skill's `target.json` -- seed source (read once at implementation time, outside the repo).
- `~/.claude/skills/resume-pipeline/scripts/lens.py` -- reference rules (`term_regex`, `hits`, `coverage`).

## Tasks & Acceptance

**Execution:**
- [x] `backend/pom.xml` -- add Apache PDFBox (exact version).
- [x] `config/candidate-profile.yaml` + profile classes -- `ats.keywords` seeded and validated.
- [x] `resumes` -- text extraction with per-hash cache; test with a generated text PDF and an image-only PDF.
- [x] `ats` module -- matcher, scan service, controller; unit tests for every matrix row; OpenAPI snapshot regenerated.
- [x] `frontend/src/AtsMatch.tsx` + `PostingDetail.tsx` -- the section, with component tests.

**Acceptance Criteria:**
- Given a scored posting with a description and an uploaded resume, when its detail page opens, then the ATS match shows the score, Pass/Needs work and the missing keywords for the latest version, and picking another version rescans.
- Given `./mvnw verify` and `npm test && npm run build && npx oxlint`, then all pass.

## Implementation Notes

- Human decision (2026-11-23, after review): remove the bare `Spring` alias from Spring Boot; keep the rest of the seeded vocabulary and the exact-phrase rule (lens parity).

## Spec Change Log

## Review Triage Log

| ID | Finding | Verdict | Evidence | Route |
|----|---------|---------|----------|-------|
| B2/E10 | "Pass" ignores the lens's format checks, so it can differ from the skill's verdict | low | Frozen intent defines this story's Pass on the keyword score; format checks arrive in story 19. The label should say it is a keyword pass | patch (wording) |
| B3/E5/E6 | Overlapping aliases (bare `Spring` inside "Spring Batch"; GitHub Actions → Git and CI/CD) count one mention twice | low | No identical names across entries (checked). Prefix overlap is the lens's own behaviour on the same vocabulary, which the frozen intent ports and seeds verbatim; tuning is the user's call (raised to the user) | reject |
| B4 | Multi-word terms missed across line breaks or double spaces | medium | Real, but the frozen rule quotes the term literally (lens parity); changing it edits the approved intent | reject (raised to the user) |
| B5/E3 | 500 problem detail carries the server's absolute file path | low | `ResumeFileException` messages include the path; a generic detail plus a logged cause is a direct correction | patch |
| B6/E1 | PDFBox runtime exceptions escape `extract`, giving an uncached 500 | low | Only `IOException` is caught; catching `RuntimeException` too is a direct correction | patch |
| E2 | Large PDF parsed inside `computeIfAbsent` holds the map lock | low | Single user, 10 MB upload cap | reject |
| B7 | Encrypted or corrupt PDF told "no text layer" | low | Message wording; widen it to "no readable text (a scan, an image, or an encrypted or damaged file)" | patch |
| E4 | Image PDF plus no known keywords shows only NO_KNOWN_KEYWORDS | low | State precedence is a reasonable choice; rare | reject |
| B9 | No rescan when the description text changes or a version is uploaded with the page open | low | Rare; a reload fixes it | reject |
| B10 | `PostingDetail` doc comment lists sections in the wrong order | low | Cosmetic direct correction | patch |
| B11/E8 | Version-list load error hides the picker silently | low | Rare; fix adds a branch | reject |
| E9 | Unknown state renders only the heading | false | API enum is closed and `SCANNED` always has a score | reject |
| E7 | Picker can show a label for a different version than scanned | low | Needs an upload while the page is open | reject |
| B12 | Weight meaning only in a tooltip | low | Show the label text beside the weight; direct correction | patch |
| B13 | Uppercase hash gives 404 | low | The UI always sends lowercase | reject |
| B14/B15 | Public types in `ats.scan`; version looked up twice per scan | low | No named harm in a single-module internal package; one extra indexed lookup | reject |
| B16 | Vocabulary duplicated in two YAMLs with no provenance note | low | A comment naming the source file and date is a direct correction | patch |
| B1 | `openapi.json` missing from the diff | false | Excluded from the review diff on purpose; `OpenApiSnapshotTest` passed on it | reject |
| E11 | PDFBox and pdftotext may extract differently | maybe-false | Would need both run on the user's PDFs; low if true | reject |
| G1 | Attaching a description → rescan is untested | gap | Pre-verified: no test exercises the attach flow with the ATS section | patch |
| G2 | The 500 handler is untested over HTTP | gap | Pre-verified: `AtsIT` covers 200 and 404 only | patch |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm test && npm run build && npx oxlint` -- expected: success.

**Manual checks:**
- After `docker compose up -d --build app`, a Today posting's detail shows an ATS match for the uploaded resume.
