---
title: 'Follow-ups: drafting for candidates anywhere, plus two profile-driven tests'
type: 'refactor'
created: '2026-12-19'
status: 'ready-for-dev'
route: 'dispatch'
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Four entries in deferred-work.md are still open. Place aliases live in two tables that differ: `LocationLines.ALIASES` has Bombay and Gurugram, while `Prefilter.PLACE_ALIASES` has Alleppey, Trichur and Quilon. The example application-email template hard-codes "Kochi" and "can join immediately". No test proves that drafting honours a non-default `availability`, or that score badges follow non-default thresholds through `InboxPostingsService`.

**Approach:** Move one wider alias table into `com.jobhunt.profile.Places`, used by both the prefilter and the location lines. Add `{base_city}` and `{availability}` placeholders, filled from the profile, and use them in the example and test templates. Add ITs that run on a profile whose base city, availability and thresholds are not the defaults. Mark the four deferred entries resolved. The user said "complete everything", so this runs straight through without a spec stop.

## Boundaries & Constraints

**Always:** A template that still spells the city and the availability literally, as the owner's ignored template does, keeps working unchanged. The startup availability check passes when the body says the phrase, or when it contains `{availability}`. The draft checks run on the filled text, so `{availability}` filled with the profile phrase passes. Aliases are compared per word on both sides, as today; the prefilter's Kerala rules still use canonical names. No owner details go into tracked files.

**Never:** Do not touch the owner's ignored `config/templates/*.txt` or `config/candidate-profile.yaml`. Do not add the new placeholders to the referral note or message. Do not change drafting's line wording or ScoreBand logic. Do not push.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior |
|----------|--------------|---------------------------|
| Placeholder template | body "based in {base_city}, … and {availability}", profile Pune / "can join in 30 days" | starts; draft says "based in Pune" and "can join in 30 days" |
| Literal template | body says "can join immediately", profile the same | starts; drafts as before |
| Neither | body has no phrase and no `{availability}` | startup fails with today's message |
| Prefilter alias | profile onsite_hybrid "Kollam", posting "Quilon" | accepted (unchanged) |
| Drafting alias | base_city "Mumbai", ONSITE posting "Bombay" | "happy to work from the Mumbai office" (unchanged) |
| New aliases | profile "Chennai", posting "Madras"; profile "Pune", posting "Hinjewadi, Pune" | accepted by the prefilter |
| Thresholds 50/70 | FULL scores 85, 75, 65 | 85 → BORDERLINE (STRONG needs 90), 75 → BORDERLINE, 65 → BELOW |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/profile/Places.java` -- gains the shared alias map plus `canonical(String)`: `words()`, then each word replaced by its alias.
- `backend/src/main/java/com/jobhunt/scoring/score/Prefilter.java` -- drop `PLACE_ALIASES`; `canonical` delegates to `Places.canonical`; update the javadoc alias list to point to `Places`; `KERALA_CITIES` stays.
- `backend/src/main/java/com/jobhunt/drafting/engine/LocationLines.java` -- drop `ALIASES`; `canonical` delegates; update the javadoc.
- `backend/src/main/java/com/jobhunt/drafting/template/Placeholders.java` -- add `BASE_CITY` and `AVAILABILITY` to `ALL`.
- `backend/src/main/java/com/jobhunt/drafting/template/ApplicationEmailTemplate.java` -- `load(dir, availability)` accepts a body that says the phrase once `{availability}` is filled with it.
- `backend/src/main/java/com/jobhunt/drafting/step/DraftingService.java` `values(...)` -- put `base_city` from `profile.locations().baseCity().strip()` and `availability` from `profile.availability()`.
- `config/templates/application-email.example.txt`, `backend/src/test/resources/templates/application-email.txt` -- use the placeholders in the subject and body.
- `backend/src/test/java/com/jobhunt/drafting/DraftingIT.java` FakesConfig (clock, fake LLM, empty collector), `inbox/postings/MorningViewIT.java` -- reuse their posting-insert and score-insert helpers.
- `README.md` (lines ~29–36, ~610–640, ~903–920) and `_bmad-output/specs/spec-job-hunt-autopilot/message-templates.md` §1 -- document the placeholders.

## Tasks & Acceptance

**Execution:**
- [ ] `Places.java` -- add the alias map: the union of both tables (bengaluru, cochin, ernakulam, infopark, kakkanad, trivandrum, technopark, calicut, alleppey, trichur, quilon, bombay, gurugram) plus madras→chennai, calcutta→kolkata, poona→pune, mysore→mysuru, mangalore→mangaluru, baroda→vadodara, whitefield→bangalore, hinjewadi/hinjawadi→pune, gachibowli/madhapur/secunderabad→hyderabad. Add `canonical`.
- [ ] `Prefilter.java`, `LocationLines.java` -- delegate to `Places.canonical`, delete the local tables and fix the javadocs.
- [ ] `PlacesTest` (new, profile package) -- test aliases from both old tables and the new ones; extend `PrefilterTest` and `LocationLinesTest` with one formerly one-sided alias each (Quilon for drafting, Bombay for the prefilter).
- [ ] `Placeholders.java`, `ApplicationEmailTemplate.java`, `DraftingService.java` -- add the placeholders and fill them; startup check as in the matrix. Extend `DraftTemplateTest`/`TemplateConfigTest` with the placeholder, literal and neither cases.
- [ ] Example and test templates -- use `{base_city}` and `{availability}`.
- [ ] `backend/src/test/java/com/jobhunt/ElsewhereProfileConfig.java` (new) -- a `@Primary` `CandidateProfile` copying the loaded test profile with base_city "Pune", onsite_hybrid plus "Pune", availability "can join in 30 days" and thresholds 50/70.
- [ ] `drafting/ElsewhereDraftingIT.java` (new) -- with the free engine, an ONSITE Pune posting reaches DRAFTED; its subject and body say "can join in 30 days", the body says "based in Pune" and "happy to work from the Pune office", and never "can join immediately".
- [ ] `inbox/postings/ElsewhereBandsIT.java` (new) -- the morning view's bands for FULL scores 85, 75 and 65 are BORDERLINE, BORDERLINE, BELOW.
- [ ] `README.md`, `message-templates.md` -- document both placeholders and drop the "change Kochi by hand" advice.
- [ ] `deferred-work.md` -- mark the alias/placeholder, availability-IT and threshold-band entries resolved by this spec.

**Acceptance Criteria:**
- Given the repo's example template copied unchanged and a profile for another city and availability, when the app drafts, then no "Kochi" or "can join immediately" appears.
- Given the owner's literal template, when the app starts, then it starts and drafts exactly as before.
- Given `./mvnw verify`, then every test passes, including the two new ITs.

## Implementation Notes

## Spec Change Log

## Review Triage Log

## Design Notes

The startup check fills only `{availability}` before calling `DraftChecks.says`. That keeps one rule: the email must say the phrase, either literally or through the placeholder. The two new ITs share one configuration class, so Spring caches a single extra context.

## Verification

**Commands:**
- `cd backend && ./mvnw -q verify` -- expected: BUILD SUCCESS
- `git grep --untracked -iEf .git/owner-markers.txt` -- expected: no new hits in tracked files
