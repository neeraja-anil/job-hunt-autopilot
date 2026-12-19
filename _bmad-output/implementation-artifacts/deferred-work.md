- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/1-walking-skeleton-platform-guards.md`
  summary: Add a frontend test harness (e.g. Vitest + Testing Library) and render tests for the status page's ready, DOWN and error states.
  evidence: frontend/ has no test runner and `npm run build` type-checks only, so inverting App.tsx's up/down class or dropping its error branch keeps the build green. Story 7 (morning view) is the natural place to add it.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/2-candidate-profile-search-checklist.md`
  summary: Add component tests for SearchChecklist (grouping by site, tick on click, untick via checkbox, `rel="noopener noreferrer"`, error states) once a frontend test harness exists.
  evidence: No frontend test runner exists, so removing the link's `onClick` tick or inverting the early-return guard in `setOpened` keeps `npm run build`, oxlint and `mvnw verify` green. Same harness as the story 1 entry.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/2-candidate-profile-search-checklist.md`
  summary: Add a scripted Compose smoke check (stack starts, `/api/sourcing/checklist/today` returns 200) so the profile mount and `JOBHUNT_PROFILE_PATH` wiring are verified automatically.
  evidence: Every automated test sets `jobhunt.profile.path` another way; a typo in the Compose env var or mount target would fail container startup with "file not found" while all tests pass. Today it is checked only by the spec's manual `docker compose up` command.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/3-posting-store-himalayas-jobicy.md`
  summary: Add a context-level test that setting `HIMALAYAS_API_KEY` puts `Authorization: Bearer <key>` on Himalayas requests.
  evidence: `HimalayasJobSourceTest` passes the key to the constructor directly; a misspelt `jobhunt.sources.himalayas.api-key` placeholder silently defaults to "" and every test still passes. Cost if broken: the keyless rate limit.

- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/4-infopark-kochi-adapter.md`
  summary: No test exercises the production 1-second request gap of InfoparkJobSource (or HimalayasJobSource); tests only use the zero-gap constructor.
  evidence: Changing the public constructor to `Duration.ZERO` passes every test; a two-request test on `new InfoparkJobSource(recording)` asserting ≥1s elapsed would settle it.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/5-morning-run-scheduler-run-health.md`
  summary: Add component tests for RunHealth (status classes, IST formatting, zero-results alert, "Run now" 202/409 handling, polling stops when the Run finishes) once a frontend test harness exists.
  evidence: No frontend test runner exists, so breaking the polling effect's `running` guard or the 409 branch in `runNow` keeps `npm run build`, oxlint and `mvnw verify` green. Same harness as the story 1 entry.

- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/7-morning-view.md`
  summary: The frontend has no test harness, so UI behaviour such as Dismiss refreshing the list after a 409 is checked only by hand.
  evidence: `frontend/package.json` has no test runner and no `*.test.*` files exist; removing `refresh()` from `usePostingActions` passes build and lint. Adding Vitest with React Testing Library would settle it.

- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/10-resume-versions.md`
  summary: Add component tests for Resumes (upload via FormData, the 10 MB client check, 201 vs 200 notices) and the application form's resume select (defaults to the latest on add until picked, keeps the current version on edit, "None" sends null) once a frontend test harness exists.
  evidence: No frontend test runner exists, so breaking `resumePicked` in `ApplicationForm.tsx` (a new application then records no resume) keeps `npm run build`, oxlint and `mvnw verify` green; the backend behaviour is covered by `ResumesIT`. Same harness as the story 1 entry.

- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/11-email-drafts-open-in-gmail.md`
  summary: `AnthropicLlmAdapter.complete()` is never exercised, so the routing of Opus drafting calls to the beta API with refusal fallbacks is untested.
  evidence: Only the static helpers are unit-tested; deleting the `refusalFallback(use)` branch passes every test. A local HTTP stub behind the SDK client would settle it.

- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/15-watch-list-ats-board-adapters.md`
  summary: Add a test that a throwing `NameGuessProbe` does not fail a full Run's collection (`PostingCollectionService.probeWatchList`).
  evidence: Removing the catch fails no test; a test config overriding the probe bean to throw would settle it.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/15-watch-list-ats-board-adapters.md`
  summary: Add a test that a throwing `WatchListService.notice` still lets a paste answer 202 with the posting stored (`PostingIntakeService.noticeOnWatchList`).
  evidence: Removing the catch fails no test; story 16 reuses `notice`, a natural time to add it.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/15-watch-list-ats-board-adapters.md`
  summary: Check whether Ashby's posting API is case-sensitive for board names; tokens are stored lower-cased (unverified, medium if true).
  evidence: Only one live board (`Ashby` as `ashby`) was seen to work; a mixed-case board returning 404 on its lower-cased name would fail every Run. A live request for a mixed-case board settles it.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/16-job-alert-emails.md`
  summary: Add a unit test proving ImapMailbox redacts the Gmail address from IMAP error messages (safe()).
  evidence: No test drives a MessagingException carrying the username through the generic catch; awkward with GreenMail, needs a package-private seam (verification-gap review, story 16).
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/17-app-shell-sidebar-counts.md`
  summary: Refresh the sidebar counts after in-page actions (dismiss, track, status change, reply), not only on route change — do it in story 19 alongside the card quick actions.
  evidence: Story 17 reloads counts on route change only (its frozen trigger); dismissing on Today leaves the Today badge one too high until the next navigation (story 17 review B2/E2).
- source_spec: `_bmad-output/implementation-artifacts/spec-generic-public-repo.md`
  summary: Drafting assumes the candidate is based in Kochi and can join immediately (`LocationLines.KOCHI_OFFICE`, `DraftChecks.AVAILABILITY`); make both come from the profile so the app suits candidates elsewhere.
  evidence: Generic-repo review finding 9; pre-existing product logic, now documented as a known limitation in README First-time setup.
  status: resolved by `_bmad-output/specs/spec-job-hunt-autopilot/stories/23-drafting-outside-kochi.md` (2026-12-12): the profile's required `locations.base_city` and `availability` replace both constants; the README's known-limitation lines are gone.
- source_spec: `_bmad-output/implementation-artifacts/spec-generic-public-repo.md`
  summary: No automated check that Compose's `JOBHUNT_TEMPLATES_DIR` and the `./config` mount reach the templates directory.
  evidence: Generic-repo review finding 16; every Spring test overrides `jobhunt.templates.dir`, so only a manual `docker compose up` exercises the wiring (it fails loudly at startup).
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/21-posting-cards-score-badges-quick-actions.md`
  summary: Add a service-level test that score bands follow a non-default profile threshold (e.g. full 70 makes 85 borderline) through `InboxPostingsService`, not only `ScoreBand.of`.
  evidence: Story 21 review finding 11; `MorningViewIT` runs on the 60/40 test profile, so a hard-coded `Thresholds(40, 60)` in the service would pass every test.
  status: resolved by `_bmad-output/implementation-artifacts/spec-followups-drafting-anywhere.md` (2026-12-19): `ElsewhereBandsIT` runs the morning view on a 50/70 profile and sees 85, 75 and 65 banded borderline, borderline and below.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/23-drafting-outside-kochi.md`
  summary: Keep Kerala-centred assumptions out of drafting for other users — one shared, wider place-alias table (now split between `LocationLines.ALIASES` and `Prefilter.PLACE_ALIASES`, which differ), and `{base_city}`/`{availability}` template placeholders so the example template need not say "Kochi" and "can join immediately".
  evidence: Story 23 review findings 2 and 6.
  status: resolved by `_bmad-output/implementation-artifacts/spec-followups-drafting-anywhere.md` (2026-12-19): one wider alias table in `com.jobhunt.profile.Places` serves the prefilter and the location lines; the example template says `{base_city}` and `{availability}`, filled from the profile.
- source_spec: `_bmad-output/specs/spec-job-hunt-autopilot/stories/23-drafting-outside-kochi.md`
  summary: Add a service-level test that drafting checks a non-default `availability` phrase (second Spring context with another test profile).
  evidence: Story 23 review finding 12; every drafting IT uses "can join immediately", which the test template already contains.
  status: resolved by `_bmad-output/implementation-artifacts/spec-followups-drafting-anywhere.md` (2026-12-19): `ElsewhereDraftingIT` drafts on a Pune, "can join in 30 days" profile (`ElsewhereProfileConfig`).
- source_spec: `_bmad-output/implementation-artifacts/spec-followups-drafting-anywhere.md`
  summary: Office areas (Infopark, Kakkanad, Technopark, Whitefield, Hinjewadi, Gachibowli, Madhapur) should name their city in drafts: "Hinjewadi, Pune" for a Kochi candidate reads "open to relocating to Hinjewadi", and an area as `base_city` makes every posting in the parent city "happy to work from the <area> office".
  evidence: Follow-ups review findings 3 and 4. `LocationLines.city` names the location's raw first part, and the alias table maps both sides, as it already did for Infopark and Kakkanad before this change. A display name per canonical city, plus refusing an area as `base_city` in the loader, would settle it.
