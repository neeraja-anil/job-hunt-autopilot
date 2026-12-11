---
title: 'Generic, publishable repo: owner data in ignored local files, clean public history'
type: 'chore'
created: '2026-11-29'
baseline_commit: '31be1924f07ba632c5ce6c9b99c62daefcb2f845'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The repo hard-codes the owner's identity (name, employer, career facts, contact paths, resume filename) in the email templates, the candidate profile, code comments, ~20 tests, README and the planning docs, so it can't be published for others to use.

**Approach:** Ship generic example files (a fictional candidate) and read the owner's real profile and email templates from git-ignored files in `config/`, scrub the rest, then publish a fresh one-commit history. The owner's running app keeps working with their real data.

## Boundaries & Constraints

**Always:**
- The owner's real `config/candidate-profile.yaml` and real templates stay on disk, unchanged in content, ignored by git; the Docker app keeps reading them (the `./config` mount already exists).
- One fictional persona everywhere (example profile, example templates, test fixtures): Asha Menon, backend engineer at "Example Tech", Kochi.
- Missing real profile or template → startup fails naming the file and the example to copy.
- Kochi/Kerala/Infopark stay: they are product scope (a source and search locations), not identity.
- Decisions: fresh start — the public history is ONE new root commit of the scrubbed tree; the old history is kept on local branch `archive/pre-public` and never pushed. Planning docs are kept and scrubbed; the spec's `candidate-profile.md` and every `.memlog.md` are removed from git but kept on disk (ignored). The public commit is authored with the owner's GitHub noreply address, which the owner pastes in at publish time.

**Never:** push; put the owner's name or emails in any tracked file, including this spec or a scrub-check script; change app behaviour beyond where templates are read from; touch the owner's database.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Owner's app | real profile + 3 real templates in `config/` | drafts identical to today's | N/A |
| New user, no setup | only `*.example.*` files | app refuses to start | message: copy `config/candidate-profile.example.yaml` to `config/candidate-profile.yaml` |
| Template missing | profile present, `config/templates/application-email.txt` absent | app refuses to start | message names the missing file and its `.example.txt` |
| Public tree scan | owner-marker list (kept outside git) | `git grep` finds nothing | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/resources/templates/{application-email,referral-note,referral-message}.txt` -- classpath templates, all three personal; move out of the jar.
- `backend/src/main/java/com/jobhunt/drafting/template/ApplicationEmailTemplate.java`, `ReferralTemplates.java` -- `load()` reads classpath; change to read from a directory (`parse` and record shape unchanged).
- `backend/src/main/java/com/jobhunt/drafting/step/TemplateConfig.java`, `drafting/referral/ReferralTemplateConfig.java` -- the beans; inject the templates dir.
- `backend/src/main/resources/application.yml` -- `jobhunt.profile.path: ../config/candidate-profile.yaml`; add `jobhunt.templates.dir: ../config/templates` beside it.
- `backend/src/main/java/com/jobhunt/profile/internal/CandidateProfileLoader.java:88` -- `NoSuchFileException` → improve message (copy the example).
- `docker-compose.yml` -- add `JOBHUNT_TEMPLATES_DIR: /app/config/templates` next to `JOBHUNT_PROFILE_PATH`.
- `config/candidate-profile.yaml` -- owner's real profile; becomes ignored. New `config/candidate-profile.example.yaml` with the same schema and fictional values.
- `backend/src/test/resources/candidate-profile.yaml`, `scoring/golden-set.yaml`, and tests: `ats/AtsIT`, `ats/scan/AtsFormatChecksTest`, `ats/scan/AtsScanServiceTest`, `drafting/DraftingIT`, `drafting/ReferralsIT`, `drafting/engine/ClaudeEngineTest`, `drafting/template/{DraftTemplateTest,ReferralTemplatesTest,ReferralNotesTest}`, `pipeline/run/ScoringRunIT`, `profile/internal/CandidateProfileLoaderTest`, `resumes/text/PdfResumeTextsTest`, `scoring/score/{ClaudeScorerTest,PrefilterTest}`, `sourcing/watchlist/WatchListIT` -- swap to the persona; template tests read test-resource templates.
- `scoring/score/Prefilter.java:24`, `sourcing/CompanyNames.java:13` -- employer name in Javadoc examples.
- `_bmad/core/config.yaml`, `_bmad/bmm/config.yaml` -- `user_name` → `BMad` (the owner's name is already in ignored `_bmad/config.user.toml`).
- `README.md`, `_bmad-output/**` (SPEC, message-templates, stories, stories.yaml, architecture spine and reviews, research) -- scrub identity; keep design content.

## Tasks & Acceptance

**Execution:**
- [x] `.gitignore` -- ignore `/config/candidate-profile.yaml`, `/config/templates/*.txt` except `*.example.txt`, `_bmad-output/specs/spec-job-hunt-autopilot/candidate-profile.md`, `**/.memlog.md`; `git rm --cached` those files.
- [x] `config/templates/` -- move the 3 owner templates here (ignored); add fictional `*.example.txt` twins.
- [x] template classes + configs + `application.yml` + `docker-compose.yml` -- read templates from the configured dir; clear missing-file error.
- [x] `CandidateProfileLoader.java` -- missing-file message points to the example.
- [x] `config/candidate-profile.example.yaml` -- fictional, full schema, commented.
- [x] tests and fixtures -- persona swap; template tests use test-resource templates; add a test for the missing-template message.
- [x] Javadoc, `_bmad/*/config.yaml`, `README.md`, `_bmad-output/**` -- scrub; README gains a "First-time setup" (copy the example files).
- [ ] publish prep -- after merge to `main`: `git branch archive/pre-public main`, then an orphan commit of the tree with the noreply author, made the new `main`; set repo-local `user.email` to the noreply.

**Acceptance Criteria:**
- Given the scrubbed tree, when the owner-marker list (scratchpad only) is grepped over `git ls-files`, then nothing matches.
- Given the owner's real files, when the app is rebuilt, then a draft for an existing posting matches the pre-change draft text.
- Given the new `main`, when `git log` runs, then there is exactly one commit, authored with the noreply address.

## Implementation Notes

- (orchestrator) Owner-marker list for the scrub check: `.git/owner-markers.txt` (inside `.git`, so never tracked; never copy its lines into tracked files). Run `git grep -iEf <that file>` after `git add -A` so untracked new files are included.
- (orchestrator) The implementer skips the last task (publish prep) and makes no commits; the orchestrator does both after review and merge.

## Spec Change Log

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | blind | Merging into `main` deletes the now-ignored real profile, templates, memlogs and spec profile from disk | high | `main` tracks them; a fast-forward to a tree without them removes them from the working tree | patch (orchestrator: build the orphan commit from the branch tree, never switch through old `main`; back the files up first) |
| 2 | blind | Owner's current and target pay left in SPEC.md, review-rubric.md and a loader test | high | `SPEC.md:85`, `review-rubric.md:186`, `CandidateProfileLoaderTest.java:362`; the marker list only had names | patch (scrub; marker list extended) |
| 3 | blind | Tracked docs cite the now-private `candidate-profile.md` and `.memlog.md` | low | SPEC frontmatter, spine line 15, review-rubric and review-versions cite them | patch (one note in `_bmad-output/README.md`) |
| 4 | blind | Story 18 and stories.yaml replacement left nested backticks / double parentheses | low | text as quoted | patch |
| 5 | blind | Test profile header claims it is the example's candidate, but facts differ | low | MQTT vs RabbitMQ, Oracle vs PostgreSQL | patch (reword header) |
| 6 | blind | An unedited copy of the examples starts fine and drafts as Asha Menon | low | true, but the README says to rewrite, drafts are never sent automatically, and a fix adds a guard | reject |
| 7 | blind + edge | A user's own template is only checked per draft; the required "can join immediately" phrase is undocumented in setup | medium | `DraftChecks.AVAILABILITY` fails every draft without it; README states it only under Email drafts | patch (list the draft rules in First-time setup) |
| 8 | blind + edge | Missing-file message assumes the directory is right | low | only when `jobhunt.templates.dir` is misconfigured; fix adds a branch | reject |
| 9 | blind | Kochi as the candidate's base is hard-coded (`LocationLines.KOCHI_OFFICE`, "can join immediately" rule) | medium | pre-existing product logic, not caused by this change | defer (+ README limitation line) |
| 10 | blind | README setup: `$EDITOR` line needs bash/zsh and a set EDITOR; no list of what to rewrite; message-templates cites a file absent in a fresh clone | low | text as quoted | patch |
| 11 | blind | README invariant row overstates `TemplateFilesTest` (no Spring boot with a missing file) | low | test calls static `load(dir)` only | patch (reword) |
| 12 | blind | No recorded before/after draft text | low | regenerating a stored draft would overwrite the owner's data; templates are byte-identical and `parse` unchanged | reject (manual startup check instead) |
| 13 | blind | `.dockerignore` sends personal profile, templates and `people/` into the build context | low | `.dockerignore` lacks them; image never needs them | patch |
| 14 | edge | UTF-8 BOM in a user template | low | unlikely (modern editors save without BOM); fix adds a guard | reject |
| 15 | edge | Blank referral template passes | low | unlikely; fix adds a guard | reject |
| 16 | verify | Compose `JOBHUNT_TEMPLATES_DIR` wiring only checked by hand | medium | filed disposition defer; fails loudly at startup | defer (manual `docker compose up` run) |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm test && npm run build && npx oxlint` -- expected: success.
- `git grep -iEf .git/owner-markers.txt` -- expected: no output.

**Manual checks:**
- `docker compose up -d --build app`: app starts; Drafts for a known posting reads as before.
- Temporarily rename `config/templates/application-email.txt`: app refuses to start with the copy-the-example message.
