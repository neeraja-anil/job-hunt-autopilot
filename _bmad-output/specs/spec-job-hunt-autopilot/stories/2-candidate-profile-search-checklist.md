---
title: 'Candidate profile and daily search-link checklist'
type: 'feature'
created: '2026-11-03'
status: 'done'
route: 'dispatch'
baseline_commit: 'f1d53d7c0cf65999b59e22b311dcaf4daec7e2ff'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** LinkedIn and Naukri are assisted-only (AD-9), so the user must search them by hand. Retyping the same filters (last 24h, work mode, location, search terms) every morning is slow and easy to get wrong. Every later story also needs one machine-readable candidate profile (AD-12).

**Approach:** Port `candidate-profile.md` into a versioned `config/candidate-profile.yaml`, loaded and validated only by `profile` at startup. `sourcing` builds one checklist of LinkedIn and Naukri search links per IST date on its first view (AD-21), and stores "opened" ticks on the server. The frontend shows today's checklist.

## Boundaries & Constraints

**Always:**
- The profile YAML follows the AD-12 schema exactly: `facts`, `search_terms`, `exclude.{company,title_terms,semantic}`, `experience_years`, `pay_floor_lpa`, `locations.{remote,onsite_hybrid}` and `thresholds`. Unknown or missing keys, empty `search_terms`, thresholds outside 0–100, `min > max`, or "senior" in `title_terms` fail startup with a message that names the key.
- `profile` exposes a read-only `CandidateProfile` API. No other module reads the file.
- A checklist day is created once, on the first view of that IST date, from the profile as it stands then. Later views and restarts return the same links. Two concurrent first views still produce exactly one day.
- One URL builder per site, each with unit tests asserting the 24h, work-mode and location parameters. Links are only built, never fetched.
- The IST date is derived from the platform `Clock`.
- Links open in a new tab with `rel="noopener noreferrer"`.

**Human decisions (2026-11-03):**
- **Grouping:** one link per site × location group, with all `search_terms` OR-combined in each link. LinkedIn uses quoted terms joined by ` OR ` in `keywords`; Naukri uses comma-separated terms in `k`. That makes 8 links: for each site, remote plus on-site/hybrid for each `onsite_hybrid` location.
- **Remote scope:** LinkedIn remote links search `Worldwide`. Naukri remote links carry no location, since Naukri is India-only.
- **Spec size:** keep the full spec, about 2,300 tokens.

**Never:** Any server-side request to LinkedIn or Naukri. Regenerating links on each view. Changing a day's links after it is created. Facts containing pay or CTC figures, since facts feed drafts (AD-11).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| First view of the day | No day row for today's IST date | Day created from the profile with 8 links (2 sites × remote + 3 locations), all unticked | N/A |
| Repeat view | Day exists; profile edited and app restarted | The same links and ticks as before | N/A |
| IST rollover | Clock at 18:29:59Z, then 18:30:00Z | Two different IST dates, so two different days | N/A |
| Tick and untick | `PUT .../links/{id}/opened` with `true`, then `false` | `openedAt` set, then cleared; persisted across reloads | N/A |
| Unknown link | `PUT` on a random UUID | 404 ProblemDetail | N/A |
| Invalid profile | "senior" in `title_terms`, or an unknown key | App fails to start | Message names the key |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/profile/package-info.java` -- `allowedDependencies = {}`. Public API types go in the base package; the implementation goes in `profile.internal`.
- `backend/src/main/java/com/jobhunt/sourcing/package-info.java` -- already allows `profile`. Checklist code goes in `sourcing.checklist`.
- `backend/src/main/java/com/jobhunt/platform/ClockConfig.java` -- the `Clock` bean (UTC). `ArchitectureRulesTest.TIME_ONLY_FROM_PLATFORM_CLOCK` bans `now()` without a Clock outside platform, so use `LocalDate.ofInstant(clock.instant(), IST)`.
- `backend/src/main/java/com/jobhunt/platform/status/StatusController.java` -- the controller pattern to follow (package-private, records as DTOs).
- `backend/src/main/resources/application.yml` -- add `jobhunt.profile.path` (default `../config/candidate-profile.yaml`, which is correct from `backend/` for `spring-boot:run` and surefire).
- `backend/src/main/resources/db/migration/` -- empty (`.gitkeep`). This story adds the first migration.
- `backend/src/test/java/com/jobhunt/{StatusIT,TestcontainersConfiguration}.java` -- the IT pattern (real server, Testcontainers Postgres).
- `backend/src/test/java/com/jobhunt/OpenApiSnapshotTest.java` -- regenerate the snapshot with `-Dopenapi.write=true`.
- `frontend/src/App.tsx`, `frontend/src/api/client.ts` -- the status page and typed client. Add the checklist and keep the status block.
- `docker-compose.yml` -- the `app` service needs the profile file mounted read-only.
- `_bmad-output/specs/spec-job-hunt-autopilot/candidate-profile.md` -- the content to port.
- Jackson 3 (`tools.jackson.*`) is already in use. `tools.jackson.dataformat:jackson-dataformat-yaml` is managed by the Boot 4.1 BOM.

## Tasks & Acceptance

**Execution:**
- [x] `config/candidate-profile.yaml` -- port `candidate-profile.md`. Expand slash variants into concrete terms ("Java Backend Developer", "Java Backend Engineer", …). `facts` hold skills, experience, domain and notice-period facts with stable ids, and no pay. `locations.remote: any`, `onsite_hybrid: [Kochi, Bangalore, Kerala]` -- AD-12 source of truth.
- [x] `backend/pom.xml` -- add `jackson-dataformat-yaml` (BOM-managed).
- [x] `backend/src/main/java/com/jobhunt/profile/**` -- `CandidateProfile` record tree (public API) plus a loader that reads `jobhunt.profile.path` once at startup, with strict YAML (snake_case, fail on unknown properties) and the validation listed under Always.
- [x] `backend/src/main/java/com/jobhunt/platform/Ist.java` -- `ZoneId` constant `Asia/Kolkata`, shared because later stories (scheduler, display) need it too.
- [x] `backend/src/main/resources/db/migration/V1__sourcing_search_checklist.sql` -- `sourcing_checklist_day(id uuid pk, ist_date date unique, created_at timestamptz)` and `sourcing_search_link(id uuid pk, day_id fk, position int, site text, label text, url text, opened_at timestamptz null)`.
- [x] `backend/src/main/java/com/jobhunt/sourcing/checklist/**` -- `LinkedInSearchUrlBuilder`, `NaukriSearchUrlBuilder`, the day service (get-or-create, catching the unique-constraint race and re-reading), JPA entities and the controller: `GET /api/sourcing/checklist/today` and `PUT /api/sourcing/checklist/links/{id}/opened` with body `{opened}`.
- [x] `backend/src/test/java/com/jobhunt/**` -- builder unit tests (24h, work-mode and location parameters, plus encoding of spaces, `+` and `&`), profile loader tests (the shipped file loads; each invalid case fails naming its key), and a checklist IT covering every matrix row with a fixed `Clock`.
- [x] `frontend/src/api/openapi.json`, `frontend/src/App.tsx` -- regenerate the snapshot. Render today's links grouped by site. Clicking a link ticks it; a checkbox unticks it. Show the IST date.
- [x] `docker-compose.yml`, `README.md` -- mount `./config:/app/config:ro` with `JOBHUNT_PROFILE_PATH=/app/config/candidate-profile.yaml`, and document "edit, then restart".

**Acceptance Criteria:**
- Given the Compose stack, when the user opens <http://localhost:8080>, then today's LinkedIn and Naukri links appear, and each opens a search filtered to the last 24h, the work mode and the location.
- Given links ticked today, when the page is reloaded or the app restarted, then the ticks remain.
- Given the full test suite, when it runs, then no test opens a connection to linkedin.com or naukri.com.

## Design Notes

URL parameters, from public URL conventions (not official documentation, and the code mappings vary between sources). The user verifies them at the done checkpoint by opening one link of each kind:

- LinkedIn: `https://www.linkedin.com/jobs/search/?keywords=…&location=…&f_TPR=r86400&f_WT=…&sortBy=DD`, where `f_WT` is 1 for on-site, 2 for remote and 3 for hybrid, and `1%2C3` covers on-site plus hybrid.
- Naukri: `https://www.naukri.com/<terms-slug>-jobs-in-<location-slug>?k=…&l=…&jobAge=1&wfhType=…` (remote: `/<terms-slug>-jobs?k=…`), where `wfhType` is 0 for office, 2 for remote and 3 for hybrid. Naukri reads the location from the path: at the done checkpoint, `/jobs?k=…&l=Kochi` showed the same results for every location.

Keep each site's codes as named constants in its builder, so a correction is a one-line change and a test update.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: all tests pass
- `cd frontend && npm ci && npm run build && npx oxlint` -- expected: success
- `docker compose up -d --build && curl -s localhost:8080/api/sourcing/checklist/today` -- expected: today's IST date and its links

## Implementation Notes

- `CandidateProfile.version` is the SHA-256 of the file bytes (for AD-11's `profile_version`), not a YAML key.
- The loader is stricter than the spec: blank values, repeated fact ids, a negative pay floor or `experience_years.min`, pay/CTC wording in facts, `Sr`/`Snr` in title terms, and `remote` other than `any` are all rejected. YAML syntax errors report the line and column.
- "Full Stack Developer (Java + React/Angular)" became two terms: "Full Stack Developer Java React" and "Full Stack Developer Java Angular".
- Naukri on-site plus hybrid is sent as the repeated parameter `wfhType=0&wfhType=3`. LinkedIn `location` is the raw profile value ("Kochi", "Bangalore", "Kerala").
- The checklist refetches when the tab becomes visible, so a tab left open past IST midnight shows the new day.
- To verify at the done checkpoint, in a browser: LinkedIn reads "Kochi" as Kochi, India; `f_WT` and `wfhType` filter the intended work modes; and neither site truncates the 15 OR-combined terms.

## Spec Change Log

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | blind | Tab open past IST midnight shows yesterday; ticks land on yesterday's links | medium | `SearchChecklist.tsx` fetches `/today` only in a mount effect; a morning tool left open overnight is the normal case | patch (refetch on visibility/focus) |
| 2 | edge | PUT accepts links from past IST days | low | `setOpened` looks up by id only; reachable only from a stale tab, which #1 closes | patch, grouped with #1 |
| 3 | edge | Page left open past midnight shows yesterday | medium | Same root cause as #1 | patch, grouped with #1 |
| 4 | blind | Overlapping tick PUTs can apply out of order | low | Real, but needs two PUTs on one link within one round trip; fix adds pending state per link | rejected (low, unlikely, adds state) |
| 5 | edge | Concurrent tick/untick has no `@Version`; last write wins | low | Single user, one tab; last write wins is the intended outcome of the latest click | rejected (low, unlikely, adds guard) |
| 6 | edge | Link click during an in-flight untick early-returns on stale `openedAt` | low | Same overlapping-request race as #4 | rejected (low, unlikely, adds state) |
| 7 | blind | README "Opening a link ticks it" is untrue for the context menu or dragging | low | Only `onClick` and middle-button `onAuxClick` tick | patch (reword) |
| 8 | edge | Context-menu or dragged open leaves the link unticked | low | Same as #7; the checkbox covers it | patch, grouped with #7 |
| 9 | blind | No frontend tests for the checklist UI | medium | No test runner in `frontend/package.json`; no test files | defer (needs a harness, shared with the story 1 entry) |
| 10 | verify | Checklist interactions have no automated verification | medium | Pre-verified gap; same root cause as #9 | defer, grouped with #9 |
| 11 | blind | Duplicate `search_terms` / `onsite_hybrid` entries accepted | low | `strings()` does not dedupe; the shipped file has none, and a duplicate only adds a repeated link | rejected (low, unlikely, adds guard) |
| 12 | edge | Duplicates in `search_terms` / `onsite_hybrid` | low | Same as #11 | rejected (low, unlikely, adds guard) |
| 13 | blind | `PAY_FIGURE` blocks "lakh"/"crore" used as counts, and misses "$90k", "per year", "12 L" | low | Real both ways; a false positive fails startup with a clear message naming the key, and the spec's rule binds file content, which is clean | rejected (low, unlikely, fix adds complexity) |
| 14 | edge | `PAY_FIGURE` misses "$", USD, "p.a.", "per year", "6,40,000" | low | Same as #13 | rejected (low, unlikely, fix adds complexity) |
| 15 | blind | The "senior" guard is bypassed by `Sr`, `Sr.`, `Snr` | low | `SENIOR` is `\bsenior\b`; widening the pattern is a one-line correction | patch |
| 16 | blind | `CandidateProfile` records do not enforce documented invariants | low | Only the loader and one unit test build profiles; the loader validates everything | rejected (low, adds guards, no named caller diverges) |
| 17 | edge | Public record accepts empty `searchTerms` or `min > max` | low | Same as #16 | rejected, grouped with #16 |
| 18 | blind | Restart IT can pass vacuously; "edits show next day" untested | low | `replace(...)` results never asserted; no test advances past 18:30Z after a profile edit | patch (assert edit; next-day test) |
| 19 | verify | Restart IT edit not asserted to apply | low | Same as #18 | patch, grouped with #18 |
| 20 | edge | Restart IT replace no-op (CRLF, rewording) | low | Same as #18 | patch, grouped with #18 |
| 21 | blind | URL parameters unverified; no `geoId`; long OR queries | maybe-false | Whether LinkedIn and Naukri honour these parameters and long queries needs a browser check, which the Design Notes assign to the done checkpoint | rejected here: settled by the human check at the done checkpoint |
| 22 | blind | Migration has no `check` constraints on `site` / `position` | low | Only the app writes these rows, through the enum and `links.size()` | rejected (low, unlikely, adds guard) |
| 23 | blind | YAML syntax errors give no line or column | low | `parse()` reports `getOriginalMessage()` plus a key path that is empty for syntax errors; the user hand-edits this file | patch |
| 24 | blind | Checkbox `id` is set but unused | low | No `<label htmlFor>`; the checkbox has an `aria-label` | patch (delete the `id`) |
| 25 | verify | Profile boundary values and pay keywords untested | low | Pre-verified gap: thresholds tested only at -1 and 101, no `min == max`, no negative `min`, pay cases only CTC/LPA and ₹ | patch (add tests) |
| 26 | verify | Compose profile mount and env var not exercised automatically | low | Pre-verified gap; checked only by the manual Compose command | defer |
| 27 | edge | `version().substring(0, 12)` throws for a short version in the service | false | `version` always comes from the loader as 64-char SHA-256 hex; the only short version (`"v1"`, `ChecklistLinkPlannerTest`) never reaches the service | rejected |
| 28 | edge | Same `substring(0, 12)` in `ProfileConfiguration` | false | `ProfileConfiguration` logs the profile the loader just built from SHA-256 | rejected |
| 29 | edge | A `"` or newline in a search term breaks LinkedIn's boolean query | low | No such term exists or is likely; fix adds a validation branch | rejected (low, unlikely, adds guard) |
| 30 | edge | A comma in a search term splits it on Naukri | low | Same reasoning as #29 | rejected (low, unlikely, adds guard) |
