---
title: 'LinkedIn city links use geoIds'
type: 'bugfix'
created: '2026-11-23'
status: 'done'
baseline_commit: '7f44a6539cec85db216548561ccc33512655b2a7'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/SPEC.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The daily checklist's LinkedIn city links send only the city's name (`location=Kochi`). LinkedIn resolves a bare name loosely, so the Kochi link shows Bangalore jobs (CAP-1: links must be filtered to the profile's locations).

**Approach:** Let the profile give each on-site/hybrid city its LinkedIn `geoId`, and have the LinkedIn builder add `geoId` and a 50 radius to that city's link. A city without an ID keeps today's name-only link.

## Boundaries & Constraints

**Always:**
- **Profile:** a new optional map `locations.linkedin_geo_ids` in `config/candidate-profile.yaml`: city name (exactly as listed in `onsite_hybrid`) → numeric LinkedIn geoId. Seed it with the user's values: Kochi `100100512`, Bangalore `105214831`, Thiruvananthapuram `109045472`, Hyderabad `105556991`. Kerala and Mumbai have none yet. Validation fails startup when a key is not one of `onsite_hybrid`'s entries or a value is not all digits. A missing map means none.
- **LinkedIn link for a city with an ID:** keep every current parameter (`keywords`, `location`, `f_TPR`, `f_WT`, `sortBy`) and add `geoId=<id>` and `distance=50`. Without an ID, the link is exactly as today.
- **Only LinkedIn changes.** Naukri, Indeed, the remote link and the labels stay as they are.
- **Checklists are per IST day:** today's stored checklist keeps its links; the next day's uses the IDs (existing behaviour; say so in the README).

**Never:** fetching or calling LinkedIn to look IDs up; guessing IDs for Kerala or Mumbai; changing other sites' links.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| City with ID | Kochi → 100100512 | Kochi link has `geoId=100100512&distance=50` plus all current parameters | N/A |
| City without ID | Mumbai | Link identical to today's | N/A |
| Remote | Remote link | Unchanged (no geoId) | N/A |
| Other sites | Naukri, Indeed Kochi links | Unchanged | N/A |
| Unknown key | `linkedin_geo_ids: {Pune: 123}`, Pune not in onsite_hybrid | Startup fails naming the key | Like other profile errors |
| Bad value | `Kochi: abc` | Startup fails naming the key | Like other profile errors |
| No map | Section absent | Every link as today | N/A |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/sourcing/checklist/LinkedInSearchUrlBuilder.java` -- `onsiteHybrid(searchTerms, location)` and `url(...)`; add the two parameters as named constants (`distance` value 50).
- `backend/src/main/java/com/jobhunt/sourcing/checklist/ChecklistLinkPlanner.java`, `SearchUrlBuilder.java` -- how builders get their inputs; pass the city's geoId (or the profile) to the LinkedIn builder without changing Naukri/Indeed.
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java` (`Locations`), `internal/ProfileYaml.java` (`LocationsYaml`), `internal/CandidateProfileLoader.java` (~line 368) -- the new map and its validation.
- `backend/src/test/java/com/jobhunt/sourcing/checklist/LinkedInSearchUrlBuilderTest.java`, `SearchChecklistIT.java`, `backend/src/test/resources/candidate-profile.yaml` -- tests and the test profile.

## Tasks & Acceptance

**Execution:**
- [x] Profile map, seed values in both profile YAMLs, validation and loader tests.
- [x] LinkedIn builder and planner wiring; builder tests for every matrix row; README note.

**Acceptance Criteria:**
- Given the seeded profile, when the next day's checklist is built, then the Kochi, Bangalore, Thiruvananthapuram and Hyderabad LinkedIn links carry their geoId and `distance=50`, and every other link is unchanged.
- Given `./mvnw verify`, then it passes.

## Implementation Notes

## Spec Change Log

## Review Triage Log

| ID | Finding | Verdict | Evidence | Route |
|----|---------|---------|----------|-------|
| B4/E3 | Leading-zero or over-long geoIds pass validation | low | `[0-9]+` accepts `0123` and 22 digits; a typo then yields a silently wrong link. `[1-9][0-9]{0,11}` is a direct correction | patch |
| G1 | Unquoted geoIds beyond int range (Long) untested | gap | Pre-verified; cheap once the length rule exists | patch |
| B8 | Shipped profile's four pinned links not checked end to end | low | Only a loader assertion covers `config/`; a planner test over it pins the AC | patch |
| B1/E1 | `Locations` accepts null keys or values | low | Fails late in `Map.copyOf`; requireNonNull in the record is a direct correction | patch |
| B3 | No warning that removing a place needs its geoId removed too | low | Doc direct correction (YAML comment and README) | patch |
| B11/B12 | README omits the radius unit; geoId text splits the Indeed sentence | low | Doc direct corrections | patch |
| B2/E2 | Record does not enforce keys-in-onsite_hybrid and digits | low | The loader is the only producer; no named harm | reject |
| B5/B6 | Odd messages for null or list values; duplicate errors when onsite_hybrid is invalid | low | Cosmetic, startup only | reject |
| B7 | Test-only public constructors and helper | low | No named harm | reject |
| B9/B10 | Position-based test asserts; minor validation cases | low | Test style; core cases covered | reject |
| B13 | Unrelated spec changes in the working tree | false | Committed separately from story 2b by the orchestrator; 19b stays untracked until approved | reject |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.

**Manual checks:**
- Tomorrow's Kochi LinkedIn link shows Kochi-area jobs.
