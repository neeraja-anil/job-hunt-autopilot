---
title: 'Drafting outside Kochi'
type: 'feature'
created: '2026-12-12'
baseline_commit: 'b69b6edad674730b32586d0e119a9ae8e48bc78f'
status: 'done'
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
- [x] profile record, YAML shape, loader -- add and validate `locations.base_city` and `availability`.
- [x] `LocationLines`, `FreeEngine`, `ClaudeEngine` -- base city from the profile.
- [x] `DraftChecks`, `DraftingService` -- availability phrase from the profile.
- [x] tests -- every matrix row; loader rejections.
- [x] example profile, test profile, owner's profile -- add the keys.
- [x] `README.md`, `deferred-work.md` -- document; drop the limitation; mark the entry resolved.

**Acceptance Criteria:**
- Given the owner's profile with the two keys added, when the app is rebuilt, then it starts and drafts as before.
- Given `rg -n "Kochi office|KOCHI_OFFICE|can join immediately" backend/src/main/java`, then nothing matches.

## Implementation Notes

- **No module cycle:** the not-a-city list (countries, regions, states) and the place normalization moved from `LocationLines` into a new public `profile.Places` (`notACity`, `words`), which the loader's `locations.base_city` check and `LocationLines` both use, so the two cannot disagree. `drafting` already depends on `profile`.
- **Schema:** `CandidateProfile` gains `availability` (last component; the shorter convenience constructors take it too) and `Locations` gains `baseCity` (last component; the no-geoId constructor is now `(remote, onsiteHybrid, baseCity)`). Both are validated by the loader: `locations.base_city` non-blank and not `Places.notACity`; `availability` non-blank, one line, at most 80 characters, no pay wording (the loader's existing `PAY_FIGURE` pattern, as for `signature`, a superset of salary/CTC/LPA/₹) and no braces. Values are stripped.
- **Lines:** `LocationLines.office(city)` builds "happy to work from the <city> office"; `line`/`allowed` take the base city, matched as a whole phrase through the same alias canonicalization as before. Every other rule is unchanged.
- **Checks:** `DraftChecks.problems(subject, body, availability)`; case-insensitive contains, failure message quotes the profile's spelling. Referral checks untouched.
- **Tests:** matrix rows in `LocationLinesTest` (same as today, other base, other base with a Kochi job, alias), `FreeEngineTest`/`ClaudeEngineTest` (both engines use the base city; Claude's office line is rejected for a Pune-based profile), `DraftTemplateTest` (availability passes/fails quoting the phrase), `CandidateProfileLoaderTest` (Kerala, India, Delhi NCR, punctuation, blank or missing base city; blank, missing, CTC, salary, LPA, ₹, braces, 81 characters, two-line availability; a Kerala base fails a Spring context start naming the key). No IT runs drafting with a non-Kochi profile: the service only forwards `profile.availability()` and the engines' base city, covered by the unit tests.

- **Review fixes (pass 1):** startup fails when the application-email template's body does not say `availability` (`ApplicationEmailTemplate.load(dir, availability)` from `TemplateConfig`, naming both files; `TemplateConfigTest`, plus a test that the example profile and template agree); the availability comparison (`DraftChecks.says`) ignores case and collapses whitespace runs on both sides, so a wrapped phrase passes; `locations.base_city` must be one city (no commas, slashes, bars, semicolons, brackets, spaced dashes or work-mode words; `Places.isOneCity`, the patterns moved from `LocationLines`) and its inner spaces are collapsed; a hybrid posting in the base city reads "happy to work hybrid from <base city>" even when only a state covers it in `onsite_hybrid` (also allowed for Claude); README rewrapped and says to edit "based in Kochi" and the subject's phrase, and to cover the base city in `onsite_hybrid`.

## Spec Change Log

## Review Triage Log

| # | Layer | Finding | Verdict | Evidence | Route |
|---|-------|---------|---------|----------|-------|
| 1 | blind + edge | Profile `availability` and the email template can disagree; the app starts and every draft fails 3 times into Needs attention | medium | no startup check; the template is fixed between attempts | patch (fail startup naming both files) |
| 2 | blind | Example template still says "based in Kochi" and "can join immediately" in the subject | medium | `application-email.example.txt` lines 1 and 11 | patch (README setup step says to edit both); placeholders deferred |
| 3 | blind + edge | `base_city` accepts several parts ("Kochi, Kerala", "Kerala, India") and runs of spaces | medium | `Places.notACity` checks the whole string; "kochi kerala" never matches "Infopark, Kakkanad" | patch (reject separators and work-mode words; collapse spaces) |
| 4 | blind + edge | A hybrid posting in the base city says "open to relocating to" it when the base is not a listed hybrid city | medium | only the ONSITE branch checks `baseCity` | patch (hybrid from the base city before relocating) |
| 5 | blind | Base city not covered by `onsite_hybrid` drops its on-site postings before drafting | low | prefilter rule; one doc sentence | patch (README + YAML comment) |
| 6 | blind | Alias tables duplicated between `LocationLines` and `Prefilter` and already differ | medium | pre-existing duplication, not caused by this story | defer |
| 7 | blind + edge | Availability check does not normalize whitespace (a wrapped phrase fails) | medium | plain `contains` | patch (collapse whitespace both sides) |
| 8 | blind + edge | One-line check misses U+2028/U+2029/U+0085 | low | unlikely in YAML; fix adds a guard | reject |
| 9 | blind | README formatting: stray space nests the signature paragraph in a bullet; a long line | low | text as quoted | patch |
| 10 | blind | `ClaudeEngineTest` asserts `doesNotContain("office")` (fragile) | low | breaks on "in-office" text | patch (assert the exact line) |
| 11 | blind | Test helpers borrowed across test classes; `LocationLines` asserted in `ClaudeEngineTest` | low | test organisation only | reject |
| 12 | blind + verify | No service-level test drafts with a non-default availability | medium | filed disposition defer; needs a second Spring context | defer |
| 13 | blind + edge | Records only null-check the new fields; blank availability would skip the check | low | the loader rejects blank; only direct construction (tests) could pass "" | reject |
| 14 | blind | Deferred entry marked resolved though Kochi assumptions remain (template, aliases) | low | true | patch (new deferred entry) |
| 15 | edge | `base_city` with braces or pay words | low | unlikely; covered in part by #3 | reject |
| 16 | edge | Pay word after an underscore passes the loader but fails the draft check | low | unlikely | reject |

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `git grep --untracked -iEf .git/owner-markers.txt` -- expected: no output.

**Manual checks:**
- After `docker compose up -d --build app`: the app starts with the owner's profile; the log line "Loaded candidate profile" appears.
