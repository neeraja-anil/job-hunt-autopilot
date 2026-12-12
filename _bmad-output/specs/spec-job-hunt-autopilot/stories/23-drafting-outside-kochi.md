---
title: 'Drafting outside Kochi'
type: 'feature'
created: '2026-12-12'
baseline_commit: 'b69b6edad674730b32586d0e119a9ae8e48bc78f'
status: 'in-progress'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/specs/spec-job-hunt-autopilot/stories/11-email-drafts-open-in-gmail.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Drafting hard-codes the original owner's situation: an on-site posting in Kochi gets "happy to work from the Kochi office" (`LocationLines.KOCHI_OFFICE`), and every application draft must contain "can join immediately" (`DraftChecks.AVAILABILITY`) or it fails. Now that the repo is public, a candidate based elsewhere, or with a notice period, gets wrong location lines or every draft failing.

**Approach:** Two new required candidate-profile keys, `locations.base_city` and `availability`, replace the hard-coded values: an on-site posting in the base city gets "happy to work from the <base city> office", and the draft check requires the profile's availability phrase. Same behaviour as today for a profile with `base_city: Kochi` and `availability: can join immediately`.

## Boundaries & Constraints

**Always:**
- `locations.base_city`: required, non-blank, a city (rejected if it is a country, region or state that `LocationLines` never names, e.g. "Kerala", "India"); compared with the same aliases and whole-word matching as today (so `Kochi` still matches "Infopark, Kakkanad" and "Cochin"); the line names the city as the profile spells it.
- `availability`: required, non-blank, at most 80 characters, no pay words (salary, CTC, LPA, ₹) and no `{`/`}`; the application-email check is a case-insensitive "contains" of this phrase; the failure message quotes it.
- Strict validation as for every profile key: missing or invalid → startup fails naming the key.
- Both engines (free and Claude) use the base city: the free engine's `{location_line}` and the Claude engine's allowed lines.
- Add both keys to `config/candidate-profile.example.yaml` (persona: Kochi, "can join immediately"), the test profile, and the owner's git-ignored `config/candidate-profile.yaml` with `base_city: Kochi` and `availability: can join immediately`, so the running app behaves exactly as before.
- README: document both keys in the Candidate profile and Email drafts sections and in First-time setup's rules (the email must contain your `availability` phrase); remove the "Known limitation" lines.
- Close the matching entry in `_bmad-output/implementation-artifacts/deferred-work.md` (mark it resolved by this story; do not delete it).

**Never:** change referral templates or checks (they have no availability phrase); change stored drafts; put the owner's details in tracked files.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Same as today | base Kochi; on-site "Infopark, Kakkanad" | "happy to work from the Kochi office" | N/A |
| Other base | base Pune; on-site "Pune, Maharashtra" | "happy to work from the Pune office" | N/A |
| Other base, Kochi job | base Pune; on-site "Kochi, Kerala" | "open to relocating to Kochi" | N/A |
| Alias | base Bengaluru; on-site "Bangalore" | "happy to work from the Bengaluru office" | N/A |
| Availability | availability "can join in 30 days"; body says it | draft passes | N/A |
| Availability missing | body lacks the phrase | draft fails: the body does not say "can join in 30 days" | as today |
| Bad profile | `base_city: Kerala`, blank `availability`, or `availability` with "CTC" | startup fails naming the key | validation message |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/drafting/engine/LocationLines.java` -- `KOCHI_OFFICE`, `KOCHI`, `line(...)`, `allowed(...)`, `NOT_CITIES`, `canonical`; replace the Kochi constant with a base-city parameter ("happy to work from <city> office" helper); keep every other rule.
- `backend/src/main/java/com/jobhunt/drafting/engine/FreeEngine.java:76`, `ClaudeEngine.java:103` -- callers; pass the profile's base city.
- `backend/src/main/java/com/jobhunt/drafting/template/DraftChecks.java` -- `AVAILABILITY`, `problems(subject, body)`; take the phrase as a parameter. Caller: `drafting/step/DraftingService.java:207`.
- `backend/src/main/java/com/jobhunt/profile/CandidateProfile.java`, `profile/internal/ProfileYaml.java`, `profile/internal/CandidateProfileLoader.java` -- the schema record, the raw YAML shape, and strict validation; add both keys. `LocationLines`' not-a-city list lives in `drafting`; for the base-city check either expose a small predicate the profile module may use, or validate in `profile` with its own short list — do not add a module cycle.
- Tests: `drafting/engine/LocationLinesTest`, `ClaudeEngineTest`, `drafting/template/DraftTemplateTest`, `profile/internal/CandidateProfileLoaderTest`, drafting ITs using `TestProfiles`; `backend/src/test/resources/candidate-profile.yaml`.
- `config/candidate-profile.example.yaml`, `config/candidate-profile.yaml` (owner, git-ignored), `README.md`, `_bmad-output/implementation-artifacts/deferred-work.md`.

## Tasks & Acceptance

**Execution:**
- [ ] profile record, YAML shape, loader -- add and validate `locations.base_city` and `availability`.
- [ ] `LocationLines`, `FreeEngine`, `ClaudeEngine` -- base city from the profile.
- [ ] `DraftChecks`, `DraftingService` -- availability phrase from the profile.
- [ ] tests -- every matrix row; loader rejections.
- [ ] example profile, test profile, owner's profile -- add the keys.
- [ ] `README.md`, `deferred-work.md` -- document; drop the limitation; mark the entry resolved.

**Acceptance Criteria:**
- Given the owner's profile with the two keys added, when the app is rebuilt, then it starts and drafts as before.
- Given `rg -n "Kochi office|KOCHI_OFFICE|can join immediately" backend/src/main/java`, then nothing matches.

## Implementation Notes

## Spec Change Log

## Review Triage Log

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `git grep --untracked -iEf .git/owner-markers.txt` -- expected: no output.

**Manual checks:**
- After `docker compose up -d --build app`: the app starts with the owner's profile; the log line "Loaded candidate profile" appears.
