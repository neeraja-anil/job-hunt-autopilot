# Job Hunt Autopilot

A local-only job-search assistant: one Spring Boot 4.1 (Java 25, Spring Modulith) app that also serves a
Vite + React frontend, with PostgreSQL 18, run by Docker Compose on `127.0.0.1`. There is no login: nothing
is reachable from another machine.

Design: `_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md`.

```
backend/    Spring Boot (Maven wrapper), modules under com.jobhunt.<module>
frontend/   Vite react-ts app; API types generated from frontend/src/api/openapi.json
db/init/    Postgres first-start scripts (creates the jobhunt_dev database)
```

## First-time setup

Your candidate profile and email templates are personal, so they are not in git: the repository ships fictional
examples (Asha Menon, a backend engineer at "Example Tech", Kochi) for you to copy and rewrite. The copies are
git-ignored.

```sh
cp config/candidate-profile.example.yaml config/candidate-profile.yaml
for f in config/templates/*.example.txt; do cp "$f" "${f%.example.txt}.txt"; done
```

Then edit these four files:

- `config/candidate-profile.yaml` (see [Candidate profile](#candidate-profile)): rewrite `facts` (true statements from
  your resume), `exclude.company` (your current employer), `locations.base_city` (the city you live in),
  `locations.onsite_hybrid` and `locations.linkedin_geo_ids` (the places you would work in), `availability` (when
  you can join, such as "can join in 30 days"), `search_terms`, `ats.keywords` and `pay_floor_lpa`.
- `config/templates/application-email.txt` (see [Email drafts](#email-drafts-and-open-in-gmail)): your words and name.
  It must keep its `{…}` placeholders, must say your profile's `availability` phrase (through the `{availability}`
  placeholder, as the example does, or word for word; the app refuses to start when the body does neither), and must
  not mention pay (salary, CTC, LPA, ₹); a draft that breaks these rules fails its checks. Your city and availability
  come from the profile through `{base_city}` and `{availability}`, so only the rest of the example (Asha's
  background and name) needs your words. A template copied from the old example, which spells out "Kochi" and
  "can join immediately", keeps working; switch those to `{base_city}` and `{availability}` so it follows the
  profile.
- `config/templates/referral-note.txt` and `referral-message.txt` (see
  [Referrals](#referrals-linkedin-note-and-message)): keep their placeholders and no pay wording; the note must stay
  within 199 characters once filled.

The app refuses to start while any of these four files is missing, naming the file and the example to copy.

## Run it (daily `local` instance)

```sh
cp .env.example .env
chmod 600 .env          # secrets live only here; .env is git-ignored
$EDITOR .env            # set POSTGRES_PASSWORD; ANTHROPIC_API_KEY and IMAP_* are optional (see Scoring, Job-alert emails)
docker compose up -d --build
```

Open <http://localhost:8080>. The home page (Today) opens with a summary strip (new jobs today, replies waiting, the
last Run's status and today's search-link progress), then lists the day's qualifying postings (see
[Morning view](#morning-view)). **Run health** (`#/runs`) shows the last Run and **Database UP** / **Profile local**;
**Search links** (`#/links`) holds today's LinkedIn, Naukri and Indeed searches. Or check
`curl -s localhost:8080/api/platform/status`.

## Daily search links (LinkedIn, Naukri, Indeed)

LinkedIn, Naukri and Indeed are searched by hand: the app never sends them a request. Each IST day, the first view of
the page creates that day's checklist from the candidate profile: per site, one remote link plus one on-site
or hybrid link per `locations.onsite_hybrid` entry, each filtered to the last 24 hours and OR-combining every
`search_terms` entry. LinkedIn remote links search Worldwide; Naukri remote links carry no location. Indeed links search
`in.indeed.com` for the last 24 hours, newest first; Indeed has no stable on-site/hybrid filter, so its city links
cover every work mode in that city.

LinkedIn reads a bare city name loosely (`location=Kochi` alone shows Bangalore jobs), so a place listed in the
optional `locations.linkedin_geo_ids` map (place, exactly as in `onsite_hybrid`, to LinkedIn's numeric `geoId`) gets
`geoId=<id>&distance=50` added to its LinkedIn link. The radius is LinkedIn's 50 miles (about 80 km), so nearby towns
can still appear. A place without a geoId keeps the name-only link, and Naukri and Indeed links never change. To find
a geoId, search the city on LinkedIn Jobs in your browser and copy `geoId=` from the address bar. A key that is not an
`onsite_hybrid` entry, or a value that is not 1–12 digits with no leading zero, fails startup; so removing or renaming
an `onsite_hybrid` place needs its `linkedin_geo_ids` entry removed or renamed too. Like any profile edit, a new or
changed geoId shows up in the next IST day's checklist; today's links stay as they were created.

Links open in a new tab. Clicking a link (left or middle click) ticks it. A link opened another way, such as
through the context menu or by dragging it, is not ticked: use its checkbox, which ticks or unticks it. Ticks
are saved on the server, so they survive reloads and restarts. A day's links never change once created, even if the profile is
edited later that day: edits show up in the next IST day's checklist.

`curl -s localhost:8080/api/sourcing/checklist/today` returns the same list.

## Morning Run and run health

A **Run** collects Himalayas, Jobicy, Infopark Kochi, the company boards on the
[watch list](#watch-list-company-ats-boards) and, under `local`, your [job-alert emails](#job-alert-emails-gmail) into
the posting store, scores every new posting (see
[Scoring](#scoring-qualify-or-drop)), records the hiring contacts of every qualified one (see
[Hiring contacts](#hiring-contacts)), then drafts the application email of each (see
[Email drafts and Open in Gmail](#email-drafts-and-open-in-gmail)). Infopark also stores each posting's published HR email and phone. A source's first successful
collection is its baseline: everything it returns is stored as stale.

Under `local` (the daily instance) the app schedules Runs itself, in IST (`Asia/Kolkata`):

- **05:30** the morning cron starts a full Run.
- **Every 15 minutes**, and once about a minute after startup, a due-check catches up after the laptop slept
  through 05:30. It starts a full Run only when it is 05:00 or later, no full Run since 05:00 today ended
  `SUCCESS` or `PARTIAL`, fewer than 3 full Runs started since 05:00, and none is running. So a failed Run is
  retried at the next quarter hour, at most 3 times a day.
- **Daily** (2 minutes after startup, then every 24 hours) Runs older than 90 days are deleted, (3 minutes after
  startup, then every 24 hours) contact details 90 days after their last activity (see
  [Hiring contacts](#hiring-contacts)), and (4 minutes after startup, then every 24 hours) an application's hiring
  contact 90 days after its latest status change (see [Application tracker](#application-tracker)), and (5 minutes
  after startup, then every 24 hours) the edited text of drafts whose posting's contact details were purged (see
  [Email drafts and Open in Gmail](#email-drafts-and-open-in-gmail)).
- **Hourly** (2 minutes after startup, then every hour) applications with no progress for 21 days move to **No
  response** (see [Replies and No response](#replies-and-no-response)), so a laptop that slept catches up within an
  hour of waking.

`dev` and the tests schedule nothing (`jobhunt.scheduler.enabled: false`). In every profile, the Run health page's
**Run now** button, or `curl -s -X POST localhost:8080/api/runs`, starts a full Run now: `202` with the Run's id, or
`409` when a Run is already active.

At most one Run executes at a time, guarded by a Postgres advisory lock. A Run's status is `SUCCESS` when every
source succeeds, every new posting is scored and every qualified posting has its contacts recorded and its draft
made, `PARTIAL` when some sources fail, scoring is incomplete (a posting failed, the Claude call cap was reached, or no
API key is set), recording a posting's contacts failed, or drafting is incomplete (a draft failed its checks or was
rejected, or the call cap was reached), and `FAILED` when all sources fail or a step throws. A Run cut short by a crash
or shutdown shows as `FAILED` ("interrupted") after the next start, and the due-check may then start another.

The **Run health** page (`#/runs`, under Tools) shows the last Run: status, IST start and finish, Claude calls and
tokens, per-source fetched, new and eligible counts with each source's error, and whether a Run is executing. It flags
any source that fetched nothing on each of the last two finished full Runs, for example after a site changes its page.
Each source name opens [All jobs](#all-jobs) at that source's postings first stored during that Run (the ones behind
its **New** count); the **Job-alert emails** row covers the LinkedIn, Naukri and Indeed alert sources. Today's summary
strip shows the last Run's status (OK, Partial, Failed, Running… or No run yet) and links here.
`curl -s localhost:8080/api/run-health` returns the same.

## Scoring (qualify or drop)

Every Run's second step takes each `NEW` posting once, in its own transaction, and decides it:

1. **Prefilter**, with no scoring engine involved. A posting is `DROPPED(EXCLUDED)`, with the matching rule stored, when its company
   is in `exclude.company` (normalized: "Example Tech Pvt Ltd" matches), its title has an `exclude.title_terms`
   word ("SAP" drops "SAP Consultant", not "Sapient"), its stated maximum INR pay is below `pay_floor_lpa` (only
   "INR … per year" / "per month" text is read; anything else is kept), it is remote but restricted to regions that
   exclude India, or it is on-site/hybrid outside `locations.onsite_hybrid` (with the same place aliases as the email
   drafts, such as Bengaluru = Bangalore, Cochin/Ernakulam/Infopark = Kochi, Trivandrum/Technopark =
   Thiruvananthapuram, Bombay = Mumbai, Madras = Chennai, Hinjewadi = Pune).
2. **Score** the rest 0–100 with the engine in force (see [Scoring engines](#scoring-engines)): the free **keyword**
   engine, or **Claude**. With a description it is a full score; without one, a preliminary score from the title
   (keyword) or title, company and location (Claude).
3. **Decide**, in the same transaction as the score, the same way for both engines: full ≥ `thresholds.full` →
   `SCORED`, preliminary ≥ `thresholds.prelim` → `PRELIM_SCORED`, otherwise `DROPPED(BELOW_THRESHOLD)`; a disqualifier
   means `DROPPED(EXCLUDED)`. Dropped postings keep their score.

### Scoring engines

`jobhunt.scoring.engine` (`JOBHUNT_SCORING_ENGINE` in `.env`) picks the engine:

| Value | Engine |
| --- | --- |
| `auto` (default) | Claude when `ANTHROPIC_API_KEY` is set, otherwise keyword |
| `keyword` | Always keyword; Claude is never called, even with a key |
| `claude` | Always Claude; without a key, postings stay `NEW` and the Run is `PARTIAL` with "ANTHROPIC_API_KEY is not set" |

So **no key is needed**: without one, every posting is scored by the keyword engine and Runs are not `PARTIAL` for it.
Adding or removing a key later changes only how new postings are scored; nothing already decided is scored again.
Run health shows the engine the next Run uses: "Scoring: keyword (no API key)" (`auto` or `keyword`, no key),
"Scoring: keyword" (`keyword` with a key), "Scoring: Claude" (a key, `auto` or `claude`) or "Scoring: Claude (no API
key)" (`claude` without one; Runs end `PARTIAL`). Each Run's scoring step row also records the engine it used. A
keyword-scored posting shows "keyword score" next to its score. After changing `.env`, run `docker compose up -d app`.

Under `auto`, any key that is set means Claude: a wrong, revoked or out-of-credit key makes each posting's score fail,
and after three Runs those postings move to `NEEDS_ATTENTION`, where no Run scores them again (the app has no Retry
button yet). If the key is not working, remove it or set `JOBHUNT_SCORING_ENGINE=keyword` before that happens.

Postings already waiting as `NEW` when keyword scoring is first switched on are scored by the next Run. Those first
seen more than 24 hours earlier appear in **Last 7 days**, not Today, since the lists go by first-seen time.

**Keyword engine** (deterministic, no network, no tokens, not counted against the call cap). The score is the sum,
clamped to 0–100, of:

- **Title** (up to 40): 40 when it contains one of `search_terms` as a whole phrase (case-insensitive, punctuation
  ignored; the title "Software Engineer" does not contain the search term "Senior Software Engineer", so it gets no 40,
  while the title "Senior Software Engineer II" does); otherwise 30 when it has the word "Java"
  ("JavaScript" doesn't count); otherwise 15 for a generic engineering word (engineer, developer, SDE, programmer,
  backend, full stack / fullstack); otherwise 0.
- **Skills** (up to 40, with a description): 8 for each distinct `keyword_scoring.skills` entry found as a whole word or
  phrase in the description ("Spring" inside "Spring Boot" counts once, as Spring Boot). All-caps entries (REST, SQL,
  AWS…) and React, Spring, Oracle and Git match only in that case, so "the rest of the team" or "react quickly" don't
  count; other entries ignore case.
- **Experience** (up to 20, with a description): the first "N years", "N+ years", "N–M years" or "N to M years" in the
  description followed in the same phrase by an experience word (experience, exp, relevant, professional, minimum), or
  preceded by "experience of"; when none is, the first one at all ("over 25 years in business" is skipped for a later
  "3-5 years of experience"). 20 when N is within `experience_years`, 10 when none is stated or N is below it, 0 when N
  is above the maximum.
- **Without a description**: the title points × 2 (a search-term title scores 80, a "Java" title 60, a generic one 30),
  decided against `thresholds.prelim`. This is the title alone, so a generic title with no description ("Software
  Engineer", "Product Engineer") is dropped below the threshold; Restore it, or paste its description, if it looks
  worth a look.

A title with a `keyword_scoring.negative_title_terms` entry (QA, SDET, Selenium…), or a `negative_unless_java` entry
(JavaScript, Python…) when the title doesn't also have the word "Java", is `DROPPED(EXCLUDED)` with that entry as its
disqualifier: the keyword counterpart of Claude's `exclude.semantic`. The `keyword_scoring` section of
`config/candidate-profile.yaml` is optional; without it (or one of its lists) the built-in lists apply. The summary
names the match ("Title matches “Java Backend Developer”; 5 of your skills; asks 3–5 years.") and the insights give
each part's points.

**Claude engine** (Haiku, effort `low`; `jobhunt.llm.uses.scoring` in `application.yml`) scores through structured
output. With a description it is a full score with insights, experience fit and the `exclude.semantic` rules as hard
disqualifiers; without one, a preliminary score from title, company and location only. Only the profile's facts,
experience band and rules are sent, never contact details.

A Claude error, refusal or invalid output counts a failed attempt and leaves the posting `NEW` for the next Run; the
third failure moves it to `NEEDS_ATTENTION`. Each Run makes at most `jobhunt.scoring.max-llm-calls-per-run` (300, at
least 1) Claude calls; past it the prefilter still drops what it can, and the rest wait for the next Run.

**Cost:** the keyword engine is free. With Claude, one Haiku call per posting the prefilter keeps, usually a few thousand input tokens and a few hundred output
tokens each; run health shows each Run's calls and tokens. The cap bounds a Run at 300 calls.

### Golden-set eval (manual, real Claude)

`backend/src/test/resources/scoring/golden-set.yaml` holds about 20 example postings with the expected qualify or drop
for each. `GoldenSetTest` checks the prefilter and decision logic against it in every build, with a fake Claude, and
runs the real keyword engine over it too, printing each outcome (`expect_keyword` marks a posting where the keyword
engine is expected to decide differently from Claude). To check real Claude's scores against it (about 15 Haiku calls; never run by `verify` or CI):

```sh
cd backend
ANTHROPIC_API_KEY=... JAVA_HOME=~/.jdks/temurin-25 ./mvnw test -Dgolden.eval=true -Dtest=GoldenSetEvalTest
```

It prints each posting's score and outcome, and fails if any posting's outcome (`SCORED`, `PRELIM_SCORED`,
`DROPPED(EXCLUDED)` or `DROPPED(BELOW_THRESHOLD)`) differs from the golden set.

## Morning view

The app's pages are hash routes, so any of them can be bookmarked:

| Page | Route | Lists |
| --- | --- | --- |
| **Today** (home) | `#/` | a summary strip (new jobs, replies waiting, last Run, search links opened), then qualifying postings first seen in the last 24 hours |
| **Last 7 days** | `#/week` | qualifying postings first seen in the last 7 days |
| **Below threshold** | `#/below` | `DROPPED(BELOW_THRESHOLD)` postings first seen in the last 7 days, with the score that dropped them |
| **Dismissed** | `#/dismissed` | postings you dismissed, first seen in the last 7 days |
| **All jobs** | `#/all` | every stored posting, in any stage (see [All jobs](#all-jobs)) |
| **Search links** | `#/links` | today's LinkedIn, Naukri and Indeed searches (see [Daily search links](#daily-search-links-linkedin-naukri-indeed)) |
| **Run health** | `#/runs` | the last Run and the platform status (see [Morning Run and run health](#morning-run-and-run-health)) |
| Posting detail | `#/posting/<id>` | one posting, in any stage |
| **Add a posting** | `#/add` | paste a job you found by hand (see [Add a posting](#add-a-posting-paste-or-attach-a-description)) |
| **Tracker** | `#/tracker` | every application, newest applied first (see [Application tracker](#application-tracker)) |
| Application detail | `#/tracker/<id>` | one application, with its status history |

Qualifying means `SCORED`, `PRELIM_SCORED`, `CONTACTS_READY` or `DRAFTED`; Today and Last 7 days also list restored
postings still waiting to be scored ("Restored — waiting to be scored"). Every list is sorted by score (highest
first), then newest first seen, and shows the first 200 of that order. Each posting shows its title, company, location, work
mode (a location that only repeats the work mode, such as "Remote" on a remote role, is shown once), stated pay,
posted date and first-seen time (IST), its score badge, the one-line summary and one credit link per source that
listed it. The detail page adds the insights, experience fit, the description as plain text, the **Apply** link, the
stage and the drop reason and the posting's [hiring contacts](#hiring-contacts). Links open in a new tab. When Today is
empty it says when the last Run started.

**Score badge.** The score is a coloured badge, "82 · full score": green **strong** at the threshold + 20 or more,
amber **borderline** from the threshold to + 19, red **below** under it. The threshold is the profile's
`thresholds.full` for a full score and `thresholds.prelim` for a **preliminary** one (from title, company and location
only, labelled so, with a dashed border); with the default 60 / 40, a full 80 is strong, 79 and 60 borderline, 59
below. Scores top out at 100, so with either threshold (`full` or `prelim`) above 80, no score of that kind can be
strong. A score with a disqualifier is always below, since the posting is excluded. The server computes the band
(`scoreBand` on every posting), so every view agrees with the profile. The badge's tooltip names the band. A score
from the free engine keeps "· keyword score"; a posting with none says "No score".

**Quick actions.** Every card (Today, Last 7 days, Below threshold, Dismissed, All jobs) and the posting's page offer:

- **Open job** opens the posting's first http(s) source link in a new tab (absent when it has none, such as a paste of
  text only).
- **Track** (on a qualifying posting) marks it as applied in one click, with the latest resume version (see
  [Application tracker](#application-tracker)). For 5 seconds the card reads "Marking as applied… Undo": **Undo**
  cancels it and nothing is written. After that it is recorded, the card leaves Today and the Tracker count rises.
  A Track still waiting is recorded at once when you leave the view or close the page. Track is not offered once the
  posting has an application.

- **Dismiss** (on a qualifying posting) drops it as `DROPPED(USER_DISMISSED)`. It only applies if the posting is still
  in the stage you saw; if a Run moved it on meanwhile, you get a notice and the list refreshes.
- **Restore** (on any dropped posting, from Below threshold, Dismissed, All jobs or its detail page) moves it back to `NEW`, marks
  it restored and starts a targeted Run for it. In that Run the posting qualifies **whatever its score**: no prefilter
  and no threshold. If it already has a score of the kind it would get now, that score is reused, whichever engine made
  it (full → `SCORED`, preliminary → `PRELIM_SCORED`); otherwise the engine in force scores it first (keyword without a
  key), with the usual attempts rule.
  It then shows "Restored by you". The override lasts only for that one decision: once the posting leaves `NEW`, a later
  rescoring (say, after its full description arrives) applies the prefilter and threshold again. Its first-seen time
  never changes, so it reappears in Today only if first seen in the last 24 hours, otherwise in Last 7 days. Restore is
  exempt from the 24h rule. If the targeted Run cannot be queued, Restore still answers 202 (with no Run id) and the
  next full Run scores the posting.

After a saved Track, Dismiss or Restore the list reloads, and so do the sidebar counts, without leaving the page.

### All jobs

**All jobs** (`#/all`, under Jobs) lists every stored posting, whatever its stage or age, newest first seen first, at
most 200 ("Showing 200 of 1,832; narrow the search" when there are more). A search box matches the title, company or
location (case-insensitive); status chips pick **All**, **Qualified** (a qualifying stage, or restored and waiting to
be scored), **Below threshold**, **Too old** (`DROPPED(STALE)`), **Excluded**, **Dismissed**, **Applied** or
**Processing** (`NEW` or `NEEDS_ATTENTION`); **More filters** holds the source ("More filters (1)" when one is set). Each row shows its status, the
usual summary (its title opening the posting) and the quick actions above. The filters live in the hash (`#/all?q=kochi&status=qualified`), so
Back and reload keep them. Opened from a Run health source row (`#/all?source=alerts&run=<id>`), a banner names the
source and the Run's IST start; **Remove filter** clears the Run and the source, keeping the search and the status.

The API behind it: `GET /api/inbox/postings/all` with optional `q`, `source`, `status`
(`qualified|below|too-old|excluded|dismissed|applied|processing`) and `run` (with `source`); it returns the postings,
the total before the cut and the source names in use. An unknown `status`, or `run` without `source`, is 400; an
unknown `run` is 404.

### Morning view API

The API behind the lists: `GET /api/inbox/postings?view=today|week|below|dismissed`, `GET /api/inbox/postings/{id}`
(404 when unknown), `POST /api/postings/{id}/dismiss` with `{"seen": "<stage>"}` (204, or 409 when the stage moved on),
and `POST /api/postings/{id}/restore` (202 with the Run id, 409 when the posting is not dropped, 404 when unknown).

## Add a posting (paste or attach a description)

Jobs found through the LinkedIn, Naukri and Indeed checklist links (or anywhere else) enter the app through **Add a
posting** (`#/add`). The app **never fetches** the URL, whatever it is: everything comes from what you type or paste,
and there is no Claude extraction.

- **Fields:** title, company and the description are required (the description may be long, up to 50,000
  characters once any HTML is stripped); the URL (`http(s)` only, up to 2,000 characters), location, work mode
  (default "not stated") and salary text are optional (title, company and location up to 300 characters, salary up to
  200). The description is stored as plain text: HTML copied with it has its tags stripped, and spacing is normalized.
  A URL is taken as the browser copied it: a non-ASCII host is converted to its ASCII form, and spaces, `|`, `{}` and
  other characters a URL may not hold are percent-encoded; that encoded URL is the stored link.
- **Identity:** a paste is credited to source `paste`. Its id is the SHA-256 of its normalized URL (scheme and host
  lower-cased, no fragment, no trailing slash, the tracking parameters `utm_*`, `trk`, `refId`, `trackingId` and `src`
  removed). A LinkedIn job (`/jobs/view/<slug>-<digits>`, `/jobs/view/<digits>` or any page with
  `currentJobId=<digits>`) is identified as `https://www.linkedin.com/jobs/view/<digits>`, and an Indeed job (any page
  with `jk=<id>`) as `https://in.indeed.com/viewjob?jk=<id>`, so the same job copied from two pages is one posting;
  the link stored is still the URL you pasted. With no URL, the id is the SHA-256 of the company, title and
  description, each normalized (the description lower-cased with whitespace collapsed): re-pasting it with other line
  breaks is idempotent, and two roles sharing a recruiter's description stay apart.
- **What happens**, in this order:
  - **Already added** (same id): "You added this job before", with a link to it.
  - **A duplicate** of a stored posting (same normalized company, title and location, first seen in the last 30 days;
    a paste with no location matches on company and title, the newest first seen): the paste is credited to it, and it
    says **Seen earlier (reason)** with **Restore** when that posting was dropped, or **Already listed** otherwise
    ("This job is already in the app; your pasted details weren't used"). When that posting has no description yet
    (a preliminary score, or still waiting to be scored), the pasted description is added and it is scored now
    (**Updated**).
  - **New**: stored as `NEW` (a paste is exempt from the 24h rule, so an old job is still scored), first seen now.
- Whenever the paste left the posting `NEW`, a targeted Run (trigger `PASTE`) scores it, records its contacts (the
  description's emails and phones) and drafts its email right away, typically within seconds. When the browser tab
  that pasted it got the Run's id, the posting page says "Being processed…" and updates itself until the Run finishes
  (for at most 10 minutes). If the Run cannot be queued, the answer is still 202 (with no Run id) and the next full Run
  processes it. Two identical pastes at the same moment store one posting; in the rare case the second cannot be
  sorted out, it answers 409 "Try again".
- **Attach the full description:** a posting with only a preliminary score shows an "Attach the full description" box
  on its page. Paste the description from the posting's page: it moves back to `NEW` and a targeted Run (trigger
  `ATTACH`) scores it in full, so it qualifies or is dropped by the full score.
- **Credits:** a paste shows as **Added by you**, linked to the pasted URL, or **Added by you from LinkedIn** (Naukri,
  Indeed…) when the URL is on an assisted site. A text-only paste has no credit link and no Apply link, and its draft
  names no site.

The API: `POST /api/postings/intake` with `{"url", "title", "company", "location", "workMode", "salaryText",
"description"}` and `POST /api/postings/{id}/description` with `{"description"}`. Both answer 202 with `outcome`
(`CREATED`, `ALREADY_SEEN`, `ALREADY_LISTED`, `SEEN_EARLIER` or `UPDATED`), `postingId`, `runId` (null when no Run
started), `stage` and `dropReason`. A missing field or a bad URL is 400; attaching to a posting that has a description,
or is not `PRELIM_SCORED`, is 409; an unknown posting is 404.

## Watch list (company ATS boards)

Many companies publish jobs only on their own Greenhouse, Lever, Ashby or Workable board. The **Watch list** page
(`#/watchlist`) lists the boards every full Run reads (CAP-12). The list starts empty and grows from what you paste.

- **Fetching:** each full Run reads every active board through its public, keyless board endpoint, one request per
  board, at least 1 second apart, with the app's own User-Agent:
  - Greenhouse `https://boards-api.greenhouse.io/v1/boards/{token}/jobs?content=true` (`updated_at`: a last-updated
    time, so only the job's id makes it new)
  - Lever `https://api.lever.co/v0/postings/{token}?mode=json` (`createdAt`; the global host only, never the EU one)
  - Ashby `https://api.ashbyhq.com/posting-api/job-board/{token}` (`publishedAt`; unlisted jobs are left out)
  - Workable `https://www.workable.com/api/accounts/{token}?details=true` (`published_on`, a date only, read as the
    end of that IST day)

  No search or directory endpoint and no authenticated API is ever used. Postings are credited to `greenhouse`,
  `lever`, `ashby` or `workable` with id `{token}:{job id}`, under the company the watch list names; the description
  is stored as plain text, and the work mode comes from the ATS's remote or workplace field (Greenhouse has none:
  "not stated"). They then go through the same dedupe, credit and 24h rules as every source: a board job matching a
  pasted posting that lacks a description is credited to it and attaches its description.
- **Baselines:** a board's first fetch is its baseline (key `{ats}:{token}`): everything it returns is stored as stale,
  so only jobs that appear on later Runs count. Each board is fetched, stored and baselined on its own, so one failing
  board loses nothing of another. Run health has one row per ATS that has boards (counts summed); it fails only when
  every board of that ATS failed. The page shows each board's last fetch time, job count or error.
- **Boards join by themselves** when a job you paste has its link on a board: `boards.greenhouse.io/{token}`,
  `job-boards.greenhouse.io/{token}`, `jobs.lever.co/{token}`, `jobs.ashbyhq.com/{token}` or
  `apply.workable.com/{token}` (any page under it). The board becomes active at once and the next full Run reads it.
- **Guesses are only proposed:** a pasted company with no board link and no board on the list is queued. At the start
  of the next full Run, up to 10 queued companies are tried, each once, with two tokens (its normalized name without
  spaces, `acmelabs`, and with hyphens, `acme-labs`) on all four ATSs. A board that exists with at least one job shows
  under **Proposed boards** with its job count: **Confirm** makes it active (its first fetch is a baseline),
  **Reject** means it is never proposed again.
- **Add a board** by its link, or by its ATS and token, always with the company name its postings are credited to
  (it may be left out only when adding back a board already on the list, which keeps its name). The board is fetched
  once to check it exists; one that does not is refused and nothing is stored. **Remove** (after a confirmation) stops
  fetching a board, and a removed or rejected board is never added or proposed again by itself; adding it by hand
  makes it active again, with a new baseline.
- **Excluded companies** (`exclude.company` in the profile, compared normalized) are never added, proposed or
  probed; adding one by hand answers 409. Collected sources (Himalayas, Jobicy, Infopark) never add companies, and the
  watch list holds company names and board tokens only, no personal data.

The API: `GET /api/sourcing/watchlist` (`active`, `proposals`), `POST /api/sourcing/watchlist` with
`{"url", "company"}` or `{"company", "ats", "token"}` (201 added or made active again; 200 when already active; 400
for a bad request, no company for a board not on the list, or a board that does not exist; 409 for an excluded
company), `DELETE /api/sourcing/watchlist/{id}` (remove; 409 unless active), `POST /api/sourcing/watchlist/{id}/confirm`
and `.../reject` (409 unless proposed). Unknown ids are 404.

## Job-alert emails (Gmail)

LinkedIn, Indeed and Naukri jobs often reach you only as alert emails. Under `local`, every full Run reads them
from your personal Gmail as one more source, **alerts** (CAP-14). The app never opens a link in an email, never
sends a request to those sites, and never changes your mailbox.

- **Reading:** IMAP over TLS to `imap.gmail.com:993`, signed in with an app password. Only the label `JobAlerts` is
  opened, read-only (IMAP `EXAMINE`, bodies fetched with `BODY.PEEK`): no message is marked read, moved, deleted or
  answered. Only messages received in the last 3 days from `linkedin.com`, `indeed.com` or `naukri.com` (subdomains
  included) are read, and each only once: its `Message-ID` is stored with the postings found in it, in one
  transaction, so if storing fails it is read again next Run. Mail from any other sender in the label is ignored.
  The app keeps only the `Message-ID`, the site, the received time and the number of jobs found; never the email's
  body, subject or addresses.
- **Postings:** each job in an alert becomes a preliminary posting (no description) credited to the site, shown as
  **LinkedIn alert**, **Indeed alert** or **Naukri alert**, with the site's job link
  (`https://www.linkedin.com/jobs/view/{id}`, `https://in.indeed.com/viewjob?jk={jk}`, or the Naukri
  `job-listings-…-{id}` link without its tracking query). Title, company and location are as the email shows them;
  the work mode is hybrid or remote only when the location says so; the posting date is when the email arrived. It is
  scored on title, company and location; paste its description (**Attach description**) for a full score. A job you
  pasted earlier, or one in several alerts, stays one posting with one more credit. An email in which no job is
  recognized (for example Naukri's "Neo" early alerts, whose job is reached only through a tracking redirect) is
  counted as skipped and not read again. Each new posting's company goes to the watch list's name-guess probe.
- **Baseline:** the first successful read is a baseline, like every source: its jobs are stored as stale.
- **Indeed:** no real Indeed alert was available when this was built, so its parser follows Indeed's job-link format
  (`jk=`) and a synthetic sample. If Indeed alerts show up with 0 jobs in run health, save one and retune it.

**Set it up once:**

1. Use a personal Google account (work or school accounts, Advanced Protection and security-key-only 2-Step
   Verification cannot use app passwords). Turn on **2-Step Verification** (Google Account → Security).
2. Create an **app password** (Google Account → Security → 2-Step Verification → App passwords, or
   <https://myaccount.google.com/apppasswords>), named for example `job-hunt-autopilot`. Copy the 16 characters.
3. In Gmail, create the label **JobAlerts** and a filter that puts alerts there: Settings → Filters and Blocked
   Addresses → Create a new filter, **From** `jobalerts-noreply@linkedin.com OR naukrialerts@naukri.com OR
   donotreply@naukri.com OR alert@indeed.com` (add any other alert sender you get from those sites), then **Apply
   the label** `JobAlerts` (and, if you like, Skip the Inbox). Tick "Also apply filter to matching conversations" to
   label the alerts you already have. The alerts must reach this Gmail account. If some go to another Gmail address,
   forward them automatically from there (a filter on the same senders with **Forward it** to this address, after
   adding it under Forwarding and POP/IMAP): Gmail's auto-forwarding keeps the original sender. Forwarding an alert
   by hand does not work: the forwarded copy is from you, so the app ignores it.
4. In `.env` (kept `chmod 600`): `IMAP_USERNAME=you@gmail.com` and `IMAP_APP_PASSWORD=` the app password (spaces
   are fine), then `docker compose up -d app`.

Run health shows an **alerts** row: fetched, new and eligible jobs, or the error. With the credentials blank it fails
with "Gmail is not set up: set IMAP_USERNAME and IMAP_APP_PASSWORD"; a wrong password says "Gmail refused the login:
check IMAP_USERNAME and IMAP_APP_PASSWORD in .env"; a missing label names the label. The other sources are collected
either way. `dev` and the tests never read the mailbox (`jobhunt.mailbox.enabled: false`, no **alerts** row); the
settings are under `jobhunt.mailbox` in `application.yml`. To stop reading it, revoke the app password in your Google
Account.

## Hiring contacts

Every Run's third step takes each `SCORED` posting once (a targeted Run: only its own), in its own transaction, and
records who to write to. No Claude call and no request to any site is made.

1. **Published contacts** first: what the source published in a structured place, such as Infopark's HR email and
   phone, credited to that source ("Published by Infopark Kochi").
2. **Found in the description**: emails (`local@domain.tld`, lower-cased) and Indian phone numbers, a mobile (`6`–`9`
   then 9 digits) or a landline with its STD code, with an optional `+91`, `91` or `0` prefix and spaces, hyphens, dots
   or brackets inside. Phones are stored as digits with a leading `+` when written with one (`+91 98470 12345` →
   `+919847012345`). Dates, years, salaries, PIN codes and digits inside links are not taken, nor is a landline written
   as 10 bare digits with no prefix or separator.
   Numbers labelled as an identifier (`Job ID`, `Ref`, `Req`, `No.` or `#` just before them) are not phones, except a
   phone's own label such as `Mobile No.` or `Phone No:`.
3. A value the posting already has, in any origin, is not added again (`HR@Simelabs.com` = `hr@simelabs.com`, and
   `+91 98470 12345` = `09847012345`), and neither is a value you deleted (or edited away) from a published or found
   contact, so a Restore or Retry does not bring it back. Recording any contact clears "not found".

The posting then moves to `CONTACTS_READY`, also when nothing was found. A failure leaves it `SCORED` and counts an
attempt; the third failed attempt moves it to `NEEDS_ATTENTION`. Each step (scoring, contacts) gets its own 3
attempts.

On the posting detail page, a **Contacts** section shows each contact with its origin; emails and phones are plain
text to copy (never `mailto:`, `tel:` or WhatsApp links). It has two LinkedIn **People search** links for the company,
one for recruiters and HR and one for hiring and engineering managers, built when the page is read with the company
name quoted and its legal form left out (`"Nuvento" (recruiter OR …)` for "Nuvento Pvt. Ltd."); the app never opens
them itself. On a qualifying posting (preliminary ones included) you can **add** a contact (name, role, an `https://`
profile link, email and/or phone: at least one; the phone must be an Indian mobile, an Indian landline with its STD
code, or an international number starting with `+`), **edit** or **delete** (after a confirmation) any contact,
including published and found ones you judge wrong, and mark a posting with no contacts **Not found** (undo it from the
same section; adding a contact clears it). Lists show the contact count and "Contact not found".

**Retention (DPDP):** each posting's contact activity (a contact recorded, added, edited or deleted, or "not found"
set; undoing "not found" does not count) is timestamped. Under `local`, a daily job:

- deletes a posting's contacts, the values you removed, and the contacts its sources published, once its last activity
  is more than 90 days old, and replaces every email and phone in its description with `[contact removed]`. The detail
  page then says "Contact details were removed after 90 days". The posting is purged again only after new activity;
- deletes the published contacts of a posting with no activity in the last 90 days (a dropped or preliminary posting,
  say) once they were first seen more than 90 days ago, with the same redaction of its description;
- redacts, once, the description of every posting first seen more than 90 days ago with no contact activity in the
  last 90 days, so emails and phones that appear only in the text go too.

"Not found" and the posting itself are kept. A posting whose purge fails is logged and retried the next day.

The API: `POST /api/contacts/postings/{postingId}/contacts` (201) and `PUT /api/contacts/{contactId}` (200) answer 400
when no field is given, a field is too long, the email is invalid, the profile link is not `https://`, the phone is not
a number as above, or the email or phone is already recorded for the posting (on any contact); `DELETE
/api/contacts/{contactId}` answers 204, and `PUT` / `DELETE /api/contacts/postings/{postingId}/not-found` 204 (`PUT`
answers 409 when the posting has contacts). Each answers 409 when the posting is not qualifying and 404 when it is
unknown. The detail (`GET /api/inbox/postings/{id}`) carries `contacts`, `peopleSearchLinks` and `contactsRemoved`, and
every list item carries `contactCount` and `contactsNotFound`.

## Application tracker

Every application, whether found by the app or made elsewhere, is one record in the tracker (`#/tracker`). It keeps
its own copy of the job (company, role, job link, work mode, location), so later posting changes never alter it and an
application with no posting looks like any other. It also records the date applied (IST), the channel (email, portal
or both), the hiring contact (name, role, email, phone, or "not found"), the resume version sent (see
[Resume versions](#resume-versions)) and
its status: **Applied**, **Referral requested**, **Referred**, **Replied**, **Interviewing**, **Offer**, and the final
**Rejected**, **Withdrawn** and **No response**.

- **Track** on a qualifying posting's card or page (after its 5-second Undo window; see
  [Morning view](#morning-view)) adds an Applied application dated today, by portal, with the
  latest resume version (none if none is stored), the posting's company, title, apply link, work mode and location, and its first contact (or its "not found" mark), each
  kept to the tracker's field limits (a link too long to keep whole, or an email or phone the tracker would refuse, is
  left out). The posting moves to `APPLIED`, so it leaves Today, and its page then says "Applied 4 Nov 2026 · Applied"
  with a link to the application. Only a qualifying posting can be marked (409 otherwise).
- **Add an application** on the tracker takes a company, a role and a status (required), and optionally a job link
  (`http(s)://`), work mode, location, date applied (today by default, never in the future), channel (portal by
  default), resume version (the latest by default, or "None") and contact. It is linked to the posting whose normalized company, title and location match it, among
  postings first seen in the last 30 days (as dedupe matches duplicates), when that posting is qualifying and has no
  open application; otherwise it is added unlinked. A posting is never created.
- A posting has at most **one open application** (not final, not removed); a second one for the same posting (an
  explicit `postingId` through the API) is refused. Once the first is Rejected, Withdrawn or No response, a new one is
  added from the Tracker.
- Linking an application moves its posting to `APPLIED` from any stage that is not final; a posting that is already
  final is left as it is and the application is still added.

The list shows at most the 500 newest-applied applications that match. It searches company, role, location and
contact name (case-insensitive) and filters by status (several at once), company, work mode, referral state, "has
contact email" and "Got reply". The search box and the status chips (**All**, pressed when no status is, then one per
status; press several) stay shown, so the list starts near the top; the other filters sit under a collapsed **More
filters**, whose summary reads "More filters (N)" when N of them are set. **Clear filters** resets every filter, Got
reply included (it returns to `#/tracker`; see [Replies and No response](#replies-and-no-response)), and leaves More
filters open or closed as it was. Each row opens the application's page: every field, the **status
history** newest first (who changed it and when), a status changer (any status other than the current one, so No
response can be moved on), **Edit** for the other fields, and **Remove** after a confirmation. Remove is a soft delete:
the application is hidden from every view and frees its posting's slot, and its contact name, role, email and phone
are cleared at once (DPDP); the posting stays `APPLIED`. Emails and phones
are plain text, never `mailto:` or `tel:` links.

Every status change, including the first, adds a history row that is never edited: a database trigger refuses
`UPDATE` and `DELETE` on the history table. `TRUNCATE` is not covered (row triggers do not fire on it); the tests use
it to reset the table. Adding an application to a posting, or changing its status, counts as contact activity on the posting
(see [Hiring contacts](#hiring-contacts)).

**Retention (DPDP):** under `local`, a daily job clears an application's contact name, role, email and phone, and its
reply (date and who replied), once its latest status change by you, the last change to those contact fields (when
added, marked applied, or edited) and the last time you recorded or cleared a reply are all more than 90 days old; its
page then says "Contact details removed after 90 days" when it had a contact. Every other field is kept. The app's own
automatic No response is not activity: it never extends how long contact details are kept. Removing an application
clears its reply along with its contact.

The API: `GET /api/tracking/applications?q=&status=&company=&workMode=&hasContactEmail=&reply=&referral=` (repeat
`status` for several; `reply=true` is Got reply, see [Replies and No response](#replies-and-no-response)),
`POST /api/tracking/applications` (201), `POST /api/tracking/postings/{postingId}/applications` (Track, 201;
404 for an unknown posting, 409 for one that is not qualifying), `GET` / `PUT /api/tracking/applications/{id}` (the detail; an edit of the fields other
than the status), `PUT /api/tracking/applications/{id}/status` with `{"status": "INTERVIEWING"}`, and `DELETE
/api/tracking/applications/{id}` (204). Errors are `application/problem+json`: 400 for a missing company, role or
status, an invalid field, a future date, an unknown posting or the current status; 404 for an unknown or removed
application; 409 for a second open application on a posting given by `postingId`. An absent `appliedAt`, `channel` or
`workMode` in an edit keeps the current value, and so does an absent `resumeHash` (`null` clears it); a given
`resumeHash` must name a stored version (400 otherwise). The detail carries `resumeHash` and, when set, `resume`
(`hash`, `label`, `uploadedAt`). The posting detail (`GET /api/inbox/postings/{id}`)
carries `application` (`id`, `appliedAt`, `status`) when the posting has one.

### Replies and No response

- **Mark replied** on an application's page records when a reply came (an IST date, today by default, never in the
  future nor before the date applied) and who sent it (required, 1–200 characters). From Applied, Referral requested, Referred or No response, the
  application moves to **Replied** (a history row by you). From Replied, Interviewing, Offer, Rejected or Withdrawn,
  only the reply is recorded and the status is kept. Marking again replaces the reply and never adds a second Replied
  row. A reply counts as contact activity on the posting, and toward retention, whatever the status. The page then shows "Replied 5 Nov 2026 by Anu (TA)" with
  **Edit** and **Clear**; Clear removes the reply and leaves the status and history as they are.
- Choosing **Replied** in the status changer offers the reply's date and who replied inline; they are optional, and
  recorded only when who replied is given.
- **Got reply** in the nav (`#/tracker?reply=1`), or the tracker's "Got reply" filter, lists only applications with a
  reply recorded or in status Replied, newest reply first (Replied ones with no reply recorded last). Every list row with
  a reply carries a "Replied <date>" badge ("Replied" when none is recorded). An application opened from Got reply leads
  back there; "Clear filters" there turns Got reply off too (back to the Tracker), and the nav link opens it with no
  other filter.
- **No response**: under `local`, a job (2 minutes after startup, then hourly) moves every application not removed
  whose latest history row is Applied, Referral requested or Referred, and at least 21 days old, to No response, with a
  history row by the app noted "No progress for 21 days". The 21 days count from the latest status change as it was
  recorded, not from the date applied: an application added by hand with an earlier applied date counts from when it
  was entered. It is the only change the app makes by itself; Replied,
  Interviewing and Offer are never moved. Each application is its own transaction, which locks its row (skipping one
  being changed right then, for the next run) and checks the rule again, so a run never moves anything twice. The job
  holds its own Postgres advisory lock (not the pipeline's) and does nothing while another run holds it. Each run logs
  one line with how many it moved; one that fails is logged and retried at the next run. A No-response application
  sent from a draft frees the draft, as when you move it to a final status yourself. No response can still be moved on
  to any status, and `dev` and the tests schedule nothing.

The API: `PUT /api/tracking/applications/{id}/reply` with `{"replyReceivedAt": "2026-11-05", "repliedBy": "Anu (TA)"}`
(`replyReceivedAt` optional; 400 for no one named, a name over 200 characters, a future date or one before the date
applied; 404 for an unknown or
removed application; 409 when moving a No-response one back to Replied would give its posting a second open
application), `DELETE /api/tracking/applications/{id}/reply` (200, also when there was none), and
`GET /api/tracking/applications?reply=true` (a reply recorded, or status Replied). The list rows and the detail carry `replyReceivedAt` and `repliedBy`
(null when none).

## Email drafts and Open in Gmail

Every Run drafts an application email for each posting whose contacts are recorded (`CONTACTS_READY`), then moves it to
`DRAFTED` (CAP-5). The wording is the trusted template, `config/templates/application-email.txt` (your copy of
`application-email.example.txt`, the example in `message-templates.md` §1); only its placeholders are filled, and
nothing else in it is ever changed by code or by Claude. It is read once, at startup: edit it, then restart.

- `{role_title}`, `{company}`: the posting's title and company.
- `{first_name}`: the first word of the first contact with a name (honorifics such as "Dr." skipped), otherwise
  "Hiring Team" (also for a role-like name such as "HR Team"). It is stored unfilled and filled whenever the draft is
  shown or sent, from the contact as it is then, so the stored draft holds no name.
- `{posted_on_source}`: " (posted on Himalayas)" for the posting's first source, or nothing.
- `{match_point_1}`, `{match_point_2}`: each a bridge sentence, then one profile fact's text exactly as `facts` has it.
- `{location_line}`: "open to remote work" (remote), "happy to work hybrid from Bangalore" (hybrid in one of
  `locations.onsite_hybrid` or in your `locations.base_city`), "happy to work from the Kochi office" (on-site in your
  `locations.base_city`, here Kochi, named as the profile spells it and matched with the usual aliases, so Kochi also
  covers "Infopark, Kakkanad" and "Cochin", and Bengaluru covers "Bangalore"), "open to relocating to Pune" (on-site
  elsewhere), "open to remote, hybrid or on-site work" (work mode unknown).
- `{signature}`: the profile's optional `signature` lines (see [Candidate profile](#candidate-profile)); without
  them the email ends at the name in your template. The signature is inserted by code only and never sent to Claude.
- `{base_city}`: the profile's `locations.base_city`, as it spells it ("I'm based in Kochi").
- `{availability}`: the profile's `availability` phrase ("can join immediately"), in the subject and body. A template
  may spell the city and the phrase out instead; either way the body must say the phrase. Neither placeholder is
  filled in the referral note or message.

**Two engines.** With no API key (the default), the free engine ranks the profile's facts by how many of the posting's
matched skills (`keyword_scoring.skills` found in the description, by the keyword scorer's rules) each mentions, ties
in profile order, and uses the top two, bridged by "You're looking for Spring Boot and Kafka:"; a point it cannot fill
that way uses `java-spring`, then `rest-microservices`, bridged by "Relevant experience:". With `ANTHROPIC_API_KEY`
set, Claude Opus 5.5 (`jobhunt.llm.uses.drafting`) returns only two `{fact_id, requirement_text, bridge_sentence}`,
the first name and the location line; the code inserts the facts' text and rejects the answer when a fact id is
unknown, a bridge has a number or a skill the fact it cites does not, the first name is not a word of the contact's
name, or the location line is not an allowed one. Its calls count toward the per-Run cap
(`jobhunt.scoring.max-llm-calls-per-run`, shared with scoring), and its requests opt into the API's server-side
refusal fallbacks (`fallbacks: "default"`).

**Checks on every draft**, from either engine, on the template and the engine's values (not on the posting's own title,
company or source): the body contains the profile's `availability` phrase, ignoring case and how it is spaced or
wrapped (a failure quotes it: the body does not say "can join in 30 days"); nothing mentions salary, CTC, LPA or ₹;
no `{…}` is left unfilled. A failed check or a rejected answer is a failed attempt; the third moves the posting to
Needs attention (Retry starts it over). A posting that comes back to `CONTACTS_READY` keeps its draft.

**On the posting page** the Draft section has the subject and body to edit (**Save** keeps the generated text,
which never changes, beside your edit; **Reset** goes back to it), the resume to attach (the latest by default, with
**Open**), and **Open in Gmail**. That is disabled, with the reason, until the posting has a contact email and a
resume is stored. Clicking it records the application (Applied today, by email, with that resume, the posting's
details and the contact written to; the posting moves to `APPLIED`) and opens Gmail compose in a new tab with the
recipient, subject and body filled in. **The app never sends anything**: attach the resume in Gmail and click Send. A
body longer than 1,800 characters once URL-encoded does not fit the link: it is copied to the clipboard for you to
paste. The recipient is the posting's first contact email at the moment you click, so a contact edited after drafting
is the one written to. Clicking again returns the same application and link. Afterwards the section shows "Applied
<date>" with a link to the tracker and **Undo applied**, which (while the application is still Applied) appends a
Withdrawn row noted "Undo applied"; the draft can then be sent again, and the posting stays Applied. While a draft
has an open application sent from it, its text cannot be edited or reset (409). Edits may name the contact, so they
are cleared once contacts retention has purged the posting's contact details.

The API: `PUT /api/drafting/drafts/{id}` (`subject`, `body`; 400 when blank or too long) and
`DELETE /api/drafting/drafts/{id}/edits`; `POST /api/tracking/applications/from-draft` (`draftId`, `resumeHash`;
returns `application`, `composeUrl`, `copyBody`, `to`, `subject`, `body`, `created`; 400 with no or an unknown resume,
404 for an unknown draft, 409 when the posting has no contact email or another open application); and
`POST /api/tracking/applications/{id}/undo-applied` (409 unless sent from a draft and still Applied). The posting
detail (`GET /api/inbox/postings/{id}`) carries `draft`, and its `application` says `fromDraft`.

## Referrals (LinkedIn note and message)

A qualifying or applied posting's detail page has a **Referrals** section (CAP-6) to find someone at the company who
could refer you and to write to them. **The app never requests LinkedIn and never sends anything**: you open the
searches, pick the person, and paste the texts into LinkedIn yourself.

- **Two LinkedIn People searches**, built when the page is read from the company name (quoted, legal form left out):
  **People you know there** (`keywords="ThoughtMinds System"`, `network=["F","S"]`, your 1st and 2nd degree
  connections) and **Engineers there** (`"ThoughtMinds System" ("software engineer" OR developer OR backend OR "full
  stack")`).
- **Add a person** you found: name (required), role, an `https://` `linkedin.com` profile link (optional) and your
  notes. Each person can be edited and deleted, and has a **state** you set yourself, any state from any state:
  Picked, Note sent, Connected, Message sent, Referred or Declined; each change records its time. The state never
  changes the application's status: set that in the tracker.
- **A connection note and a follow-up message** are drafted when you add the person (and again with **Draft again**,
  which drops your edits), each with a copy button; the note shows its character count. They are
  `config/templates/referral-note.txt` and `referral-message.txt` (your copies of the `.example.txt` files, the
  examples in `message-templates.md` §2 and §3), read once at startup; only placeholders are filled:
  - `{first_name}`: the first word of the person's name. It is stored unfilled and filled when read, so renaming
    "Rahul Menon" to "Rahul M." still greets "Hi Rahul,", and the stored draft holds no name.
  - `{role_title}`, `{company}`: the posting's. In the **note**, which must be at most **199 characters**, they are
    shortened as little as needed, in this order: the company's legal forms ("Pvt Ltd"), then anything after " - ",
    "|" or "(" in the company, then the same in the role title ("Senior Backend Engineer - Java | Immediate Joiner" →
    "Senior Backend Engineer"), then the role title's trailing whole words (a word is never cut), then the greeting
    becomes "Hi there". If it still does not fit, the note says "The note can't fit in 199 characters; edit it by
    hand". The message keeps the full names.
  - `{job_url}`: the posting's URL, else its apply URL; "the posting" for a job pasted as text only.
  - `{job_id}`: the first source's own id (Infopark's `26584`, say); "not listed" for a pasted job, whose id is only a
    hash.
  - `{match_point_1}`: one sentence. With no API key (the default) the free engine uses the best-matching profile fact
    ("You're looking for Spring Boot: <fact text>"); with `ANTHROPIC_API_KEY` set, Claude writes only the bridge into
    the fact it cites, under the same grounding checks as the email (otherwise, or when Claude fails, the free engine's
    point is used). Claude never sees the person's name.

  The template and engine text are checked: no salary, CTC, LPA or ₹, and no unfilled `{…}` (the `availability`
  phrase is not required: these templates do not have it). Edit the note and message and **Save** (the generated text is
  kept beside your edit), or **Reset** to it; a saved note over 199 characters is refused (400).
- **Tracker:** a **Referral state** filter (`requested`: the posting has someone in Note sent, Connected or Message
  sent; `referred`: someone in Referred) and a small referral badge on each row whose posting has people picked.

**Retention (DPDP):** the people you pick are personal data. Adding, editing, deleting one or setting a state counts
as contact activity on the posting, so the daily contacts retention job deletes them with the posting's other contact
details 90 days after its last activity; the page then says "Referral candidates were removed after 90 days". The
drafting retention job clears the edited note and message of every deleted person (by you or by retention); the
generated texts hold no name and are kept.

The API: `POST /api/contacts/postings/{postingId}/referrals` (201; 400 for no name, a field too long or a profile link
that is not `https://` on `linkedin.com`), `PUT` / `DELETE /api/contacts/referrals/{candidateId}` (200 / 204),
`PUT /api/contacts/referrals/{candidateId}/state` (`{"state": "NOTE_SENT"}`); `POST /api/drafting/referrals/{candidateId}/draft`
(draft again), `PUT /api/drafting/referrals/{candidateId}/draft` (`note`, `message`; 400 when blank or the note is over
199 characters) and `DELETE /api/drafting/referrals/{candidateId}/draft/edits` (reset). Each answers 409 when the
posting is neither qualifying nor applied, and 404 for an unknown candidate or posting. The posting detail carries
`referrals` (`searchLinks`, `candidates` with their `draft`, `editable`, `candidatesRemoved`), and
`GET /api/tracking/applications?referral=requested|referred` filters the tracker, whose rows carry `referral`
(`PICKED`, `REQUESTED`, `REFERRED` or `DECLINED`, the furthest of the posting's people; null when none).

## Resume versions

Every resume you send is kept, byte for byte, so each application opens exactly the file it went out with (CAP-8).
On **Resumes** (`#/resumes`), choose a PDF (at most 10 MB) and an optional label (at most 100 characters; the file
name without `.pdf` when blank), then **Upload**. The list shows every version newest first, with its label, file
name, size and upload time (IST); the label and **Open** show the PDF in a new tab.

- A stored version **never changes**: there is no edit, rename or delete in the UI or the API, and the code has none.
  To change a resume, upload the new file; it becomes the latest version. Uploading the very same bytes again (even
  under another name or label) returns the version already stored, its label and **original date** unchanged, so
  re-uploading an older file does **not** make it the latest: the page says so.
- Each file is stored once, named by the SHA-256 of its bytes, as `<dir>/<sha256>.pdf`, read-only. It is written to a
  temporary file in that directory, then moved into place with a single rename that refuses an existing name (the store
  also checks the name is free first), so a half-written file never has a version's name and a stored file is never
  overwritten. A database trigger refuses `UPDATE` and `DELETE` on `resumes_version` (`TRUNCATE` is not covered; the
  tests use it).
- Opening a version recomputes the SHA-256 as the file is read and checks it before any byte is sent: a file changed on
  disk, or anything other than a regular file under its name (a symlink is never followed), is refused (500); a missing
  one gives 404; both are logged as errors. A file that went missing can be restored by uploading the same PDF again.
- On an application (see [Application tracker](#application-tracker)), **Track** on a posting records the latest
  version; adding or editing one offers every version or "None". Its page shows "Resume: Java v3 (4 Nov 2026) · Open".
- Only PDFs are stored (the file must start with `%PDF-`); their text is read only for the
  [ATS match and scanner](#ats-match-and-scanner), and the app never sends a resume anywhere: you attach it yourself.

**Where the files live:** under `local` (Docker Compose), in the named volume `resumes`, mounted at `/app/data/resumes`
(`JOBHUNT_RESUMES_DIR`). On the host, `jobhunt.resumes.dir` defaults to `../data/resumes` from `backend/` (so
`data/resumes/` in the repository, git-ignored) and to `data/resumes-dev/` under `dev`.

> **Run on the host with `dev`.** A host run with no profile uses the **daily** `jobhunt` database but the host's
> `data/resumes/`, not the Compose volume: applications would then name resumes whose files are not there (Open gives
> 404), and uploads made there are missing from the daily instance. `dev` keeps both apart (`jobhunt_dev`,
> `data/resumes-dev/`).

**Back up the volume** with the database: `docker compose down -v` deletes both. Compose prefixes the volume with the
project name; find it with `docker volume ls --filter label=com.docker.compose.project=job-hunt-autopilot`
(`docker compose volumes` on newer Compose) — normally `job-hunt-autopilot_resumes`.

```sh
VOL=job-hunt-autopilot_resumes                     # as listed above
docker compose exec -T postgres pg_dump -U jobhunt jobhunt > jobhunt.sql
docker run --rm -v "$VOL":/data:ro -v "$PWD":/backup alpine tar czf /backup/resumes.tgz -C /data .

# Restore, into a fresh stack: create the volumes without starting the app, unpack, give the files back to the app
# user (uid 10001), then load the database and start.
docker compose up --no-start
docker run --rm -v "$VOL":/data -v "$PWD":/backup alpine \
  sh -c 'tar xzf /backup/resumes.tgz -C /data && chown -R 10001 /data'
docker compose start postgres
docker compose exec -T postgres psql -U jobhunt jobhunt < jobhunt.sql
docker compose up -d
```

The API: `GET /api/resumes` (`versions`, newest first), `POST /api/resumes` (`multipart/form-data` with `file` and an
optional `label`; 201 for a new version, 200 when the same bytes are already stored) and `GET /api/resumes/{hash}`
(the PDF, `application/pdf`, shown inline). Errors are `application/problem+json`: 400 for no file, an empty file, a
file over 10 MB, one that is not a PDF, a label over 100 characters, or a `{hash}` that is not 64 lowercase hex
characters; 404 for an unknown version or a missing file; 500 for a file that no longer matches its hash.

## ATS match and scanner

How a resume version reads to an applicant tracking system, scored as the resume-pipeline skill's ATS lens scores it:
deterministic, no API key, no network call, and the resume is never changed (CAP-18).

- **ATS match** sits on every posting's detail page: pick a resume version (the latest is selected) to see the
  posting's description scored against that version's PDF text.
- **ATS scanner** (Tools → ATS scanner, `#/ats`) does the same for any job description you paste, and adds the five
  format checks and an overall verdict.

**Vocabulary.** The keywords live under `ats.keywords` in `config/candidate-profile.yaml` (each a `term`, `aliases`
and a `weight`: 3 must-have, 2 strong, 1 nice to have). Fill them from the keywords of the job descriptions you
target; to change them, edit them in the profile and restart.
A keyword is *mentioned* when its term or an alias appears in the description as a whole term, ignoring case
("React" is not in "Reactive"), and *found* when one appears in the resume's extracted text. The score is the weight
found ÷ the weight mentioned, in percent; **80%** passes. A description naming no known keyword shows "No known
keywords", never 0%. Missing keywords come first: add one only where the skill is real.

**Other skills this job names** (CAP-20). Your vocabulary only knows the terms you listed, so a job asking for something
you never added (Terraform, Golang, RabbitMQ…) would show no gap at all. Beside the keyword match, both the ATS match
and the scanner list the skills from a built-in dictionary of about 170 common tech skills and job-ad terms (languages,
frameworks, databases, messaging, cloud, DevOps, testing, frontend, REST, CI/CD, Agile…) that the description names and
the resume's text lacks, most mentioned first. They are shown even when the description names no known keyword, and
hidden when there are none. They **do not affect the score**, the pass mark, the verdict or the keyword list. If you
have the skill, add it to your resume; to score it, add it to `ats.keywords`, or, if it is already there under another
spelling, add this spelling as an alias. Never add a skill you don't have. The dictionary ships in the code
(`SkillDictionary.java`), is the same for everyone, and learns nothing. The rules:

- In the description: the same whole-term match as the vocabulary, ignoring case, except for skills that are also
  English words (Swift, Rust, Spring, React, Angular, Maven, REST, Agile…), which match only in that exact spelling,
  so "a swift hire" or "react quickly" names nothing. Go, R and C are not matched as bare words: the dictionary finds
  them only through spellings such as Golang, "Go language", "R language" and "C language".
- The longer name wins across both lists: where a vocabulary match and a dictionary match overlap, the longer one
  counts (equal length: your vocabulary's) and hides the shorter. So "React Native" is listed here even when your
  vocabulary has React, and "Spring Boot" is not also counted as "Spring".
- A skill is left out when your vocabulary matched one of its names in this description: it is then in Missing or
  Found keywords, never both. A spelling your vocabulary lacks still shows: with "PostgreSQL" listed but no
  "Postgres" alias, a description saying "Postgres" lists PostgreSQL here.
- The resume check is lenient: a skill is in the resume when any of its names appears, in any case, also with a
  version right after it ("bash", "K8s", "C++17", "Python3", "Vue3"); Golang also counts when the resume says "Go",
  but not in "Go-live" or "Go/No-Go".

**Tailor this resume** (CAP-21). After the other skills, both the ATS match and the scanner suggest what to do about
the gaps, using the `facts` in your profile, `config/candidate-profile.yaml`. Suggestions only: no resume is generated
or changed, nothing is stored, no API key is needed, and the same description, resume and profile always give the same
suggestions. Each list is hidden when empty, and the whole section when all are; it shows for a scored match and for
"No known keywords" (then with nothing to lead with), never for the other states. It does not change the score,
keywords, other skills or verdict.

- **Add — your profile backs these**: missing keywords, then other skills, that one of your facts names. A fact's
  names are found as in a description: vocabulary names in any case, dictionary names in exact spelling for skills
  that are also English words (a vocabulary name such as REST or Spring follows that spelling too, so "the rest of the
  rota" backs nothing), any case otherwise, also with a version right after the name ("Python3"), and never the
  resume-only "Go", so "Services in Go" or "Go-live" does not back Golang (write "Golang" in the fact). The longer name
  wins where names overlap, so "REST Assured" does not back REST and "Spring Boot" does not back Spring. The first
  such fact in the profile is quoted; when it names the skill only by another name, that name is shown ("your profile
  mentions “Azure”, which your ATS keywords count as AWS"), so you can judge backing that came through one of your
  aliases. Missing keywords are marked "raises the ATS score"; other skills do not affect it. Each says where to put
  the skill: when the fact, once the names found in it and the words "and", "or", "with", "plus", "in" and "using"
  (any case) are taken out, has at most two words left, it is a list of skills ("add it to your Skills section");
  otherwise it describes work ("add it to Skills, and mention it in the experience this fact describes").
- **Real gaps — learn or leave out**: missing keywords, then other skills, that no fact names. They are never
  suggested for the resume. Missing keywords here are marked "an ATS keyword: lowers the score"; they repeat the
  Missing keywords list above.
- **Lead with these in your summary**: up to five keywords the resume already has, highest weight first, then by term.

Both lists of missing skills put missing keywords first (highest weight first, then by term), then other skills in
their own order.

**Format checks** (scanner only), on the resume's extracted text, where the header is its first 6 lines:
a heading for each of summary, skills, experience and education (see below); a `search_terms` title in the header;
an email; a phone number; a `locations.onsite_hybrid` place in the header (an entry such as "Kochi / Ernakulam,
Kerala" counts for each of its places). The verdict is **Pass** only when the keyword score is 80% or more **and**
all five checks pass; otherwise **Needs work**. With no known keywords the checks are still shown, with no verdict.
A PDF with no readable text (a scan or image) gets neither: an ATS would read nothing from it.

**Headings.** Each section passes on any common heading for it, in any case, alone on its own line (surrounding
spaces and one trailing colon are ignored; a heading word inside a sentence does not count). A failed check names the
missing sections, e.g. "Missing: Experience".

- *Summary:* Summary, Professional Summary, Profile, Professional Profile, Career Summary, Career Profile, About Me,
  Objective, Career Objective
- *Skills:* Skills, Technical Skills, Core Skills, Key Skills, Skills & Tools, Technologies, Tech Stack,
  Core Competencies
- *Experience:* Experience, Professional Experience, Work Experience, Employment, Employment History, Work History,
  Career History
- *Education:* Education, Academic Background, Educational Qualifications, Qualifications

This is looser than the resume-pipeline skill's lens, which accepts only `SUMMARY`, `SKILLS`,
`PROFESSIONAL EXPERIENCE` and `EDUCATION` exactly, in upper case, anywhere in the text. So the two can disagree on
this check, and so can their verdicts: a resume headed "Experience" passes here and fails the lens, and one whose
skills sit on the heading's line ("SKILLS: Java, Spring") passes the lens and fails here. The other four checks and
the verdict rule are the lens's.

The API (errors are `application/problem+json`):

- `GET /api/ats/postings/{id}?resume={hash}` — `resume` omitted means the latest version. 404 for an unknown posting
  or version.
- `POST /api/ats/scan` with `{"description": "…", "resume": null}` (`application/json`; `resume` omitted or null
  means the latest). 400 for a blank description, one over 50,000 characters, a `resume` that is not 64 lowercase hex
  characters, or a body that is not that JSON; 404 for an unknown version; 415 for a body that is not
  `application/json`.

Both answers carry `skillGaps`, the other skills this job names (an empty list when there are none, no description,
no resume or no readable text). Both are read-only. **A pasted description is never stored, logged or sent
anywhere**: it is scored in memory and dropped, and no error message quotes it.

## Candidate profile

`config/candidate-profile.yaml` is the single source of truth for search terms, exclusions, locations, the pay
floor and score thresholds. It is git-ignored: create it from `config/candidate-profile.example.yaml` (see
[First-time setup](#first-time-setup)); without it the app refuses to start.
It is read once, at startup. To change a setting, **edit the file, then restart**:

```sh
$EDITOR config/candidate-profile.yaml
docker compose restart app
docker compose logs app | grep -i "candidate profile"   # "Loaded candidate profile ..." or the error
```

Startup fails on an invalid file, with a message naming the key: unknown or missing keys, empty `search_terms`,
thresholds outside 0–100, `experience_years.min` above `max`, "senior" in `exclude.title_terms`, or pay/CTC
figures in `facts` (facts are quoted in drafts). The optional `signature` (at most 5 non-blank lines, such as a
phone number and a LinkedIn URL, with no pay wording) ends every application email after your name (the
`{signature}` placeholder in the template); it is commented out in the file until you fill it in. Compose mounts
`./config` read-only at `/app/config`; on the host the app reads `../config/candidate-profile.yaml` and
`../config/templates/` from `backend/` (override with `JOBHUNT_PROFILE_PATH` and `JOBHUNT_TEMPLATES_DIR`). Tests read
their own copies in `backend/src/test/resources/`, never yours.

Two required keys shape the application email drafts (see [Email drafts](#email-drafts-and-open-in-gmail)):

- `locations.base_city`: the city you live in, such as `Kochi`. An on-site posting there gets "happy to work from
  the Kochi office", a hybrid one "happy to work hybrid from Kochi"; one elsewhere gets "open to relocating to
  <city>", and the template's `{base_city}` names it. It is compared as whole words with the usual aliases (Kochi =
  Cochin, Ernakulam, Infopark, Kakkanad; Bengaluru = Bangalore, Whitefield; Mumbai = Bombay; Chennai = Madras; Pune =
  Poona, Hinjewadi; Hyderabad = Gachibowli, Madhapur; Visakhapatnam = Vizag…) and named as you spell it. It must be
  one city: a country, region or state ("Kerala", "India"), several parts ("Kochi, Kerala", "India / Remote") or a
  work-mode word (remote, hybrid, on-site) fails startup. Also list it (or a place that covers it) in
  `locations.onsite_hybrid`, or on-site and hybrid postings there are dropped before drafting.
- `availability`: when you can join, such as `can join immediately` or `can join in 30 days`. Every application
  email must contain it (ignoring case and how it is spaced or wrapped), so keep
  `config/templates/application-email.txt` saying it, through the `{availability}` placeholder or word for word: the
  app refuses to start when the template's body does neither, naming both files. Non-blank, one line, at most 80
  characters, with no pay wording (salary, CTC, LPA, ₹) and no `{` or `}`.

Both published ports (8080 app, 5432 Postgres) are bound to `127.0.0.1` only.

The Postgres password is stored in the data volume the first time it starts. Changing `POSTGRES_PASSWORD`
later needs `ALTER ROLE jobhunt PASSWORD '...'` in Postgres, or (which deletes all data)
`docker compose down -v`.

## Develop

### Prerequisites

- Docker with Compose v2
- Node 24 and npm
- JDK 25. The build uses a user-level Eclipse Temurin 25 under `~/.jdks/temurin-25`, which leaves any
  system JDK alone:

  ```sh
  # from https://adoptium.net/temurin/releases/?version=25 (Linux x64 JDK .tar.gz); check its SHA-256
  mkdir -p ~/.jdks/temurin-25
  tar -xzf OpenJDK25U-jdk_x64_linux_hotspot_*.tar.gz -C ~/.jdks/temurin-25 --strip-components=1
  ```

  Run every `./mvnw` command with `JAVA_HOME=~/.jdks/temurin-25`, for example
  `export JAVA_HOME=~/.jdks/temurin-25` in the shell you build from.

### Backend (`dev` profile)

`dev` uses the separate `jobhunt_dev` database with the scheduler and mailbox off. It reuses the Compose
Postgres:

```sh
docker compose up -d postgres
cd backend
set -a; . ../.env; set +a      # POSTGRES_PASSWORD
JAVA_HOME=~/.jdks/temurin-25 SPRING_PROFILES_ACTIVE=dev ./mvnw spring-boot:run
```

When run on the host, the app listens on `127.0.0.1:8080` only.

`curl -s -X POST localhost:8080/api/runs` starts a full Run (see [Morning Run](#morning-run-and-run-health)) in
any profile; under `dev` it collects into the `jobhunt_dev` posting store. Infopark detail pages are fetched 1 second
apart, so a collection takes about a minute. An optional `HIMALAYAS_API_KEY` in `.env` is sent to Himalayas as a
bearer token.

### Frontend

```sh
cd frontend
npm ci
npm run dev                    # http://localhost:5173, proxies /api to 127.0.0.1:8080
```

### Tests

```sh
(cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify)     # needs Docker (Testcontainers Postgres 18.6)
(cd frontend && npm ci && npm test && npm run build && npx oxlint)   # npm test: Vitest component tests, no backend
```

## API types are generated, never hand-written

1. The backend publishes OpenAPI with springdoc (`/v3/api-docs`).
2. `OpenApiSnapshotTest` fails the build when that document differs from the committed
   `frontend/src/api/openapi.json`. After an intended API change, regenerate the snapshot and commit it:

   ```sh
   cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw test -Dtest=OpenApiSnapshotTest -Dopenapi.write=true
   ```

3. `npm run gen:api` (which runs automatically before `npm run build`) turns the snapshot into
   `frontend/src/api/schema.d.ts`, which is git-ignored. Use it through the typed `openapi-fetch` client in
   `frontend/src/api/client.ts`.

`openapi-typescript` needs the TypeScript 5 compiler API, which TypeScript 7 no longer has. The app builds
with TypeScript 7. Codegen runs on TypeScript 5.9 through the `typescript-5` npm alias and a small loader
hook (`frontend/scripts/use-typescript-5.mjs`).

## Guards enforced by the build

| Rule | Enforced by |
| --- | --- |
| Modules use each other only along the architecture graph; `platform` is shared | `ModularityTests` (Spring Modulith `verify()`) |
| Outside `platform`: no `Instant.now()` / `Clock.system*()`, no `java.net.http`, `RestClient`, `WebClient`, `Jsoup.connect`, `URL.openConnection`, or `jakarta.mail` | `ArchitectureRulesTest` |
| The intake classes (paste and attach) depend on no HTTP client directly; end to end, a paste makes no request | `PostingIntakeNoFetchTest` (their direct dependencies only), `PostingIntakeIT` |
| No SMTP `Transport` anywhere: the app never sends email (Open in Gmail only builds a compose link); only Angus Mail's IMAP provider is on the classpath, so no SMTP transport can be loaded | `ArchitectureRulesTest`, `NoSmtpProviderTest` |
| The mailbox is read-only and limited to the `JobAlerts` label, allowlisted senders and the lookback; alert emails' links are never followed | `ImapMailboxTest` (GreenMail), `AlertCollectionIT` |
| A draft's generated subject and body never change; only the user's edits do | the V12 trigger (`DraftingIT`) |
| The example templates (`config/templates/*.example.txt`) are `message-templates.md` §1–§3 verbatim and are the tests' templates; a missing template fails loading, naming its example | `DraftTemplateTest`, `ReferralTemplatesTest`, `TemplateFilesTest` |
| Only `AnthropicLlmAdapter` uses the Anthropic SDK; everything else reaches Claude through `LlmPort` | `ArchitectureRulesTest` |
| No test calls the real Claude API (`jobhunt.llm.api-key` is blank in tests; the golden eval is opt-in) | `src/test/resources/config/application.properties`, the `golden-eval` tag |
| No automated requests to assisted-only sites (LinkedIn, Naukri, Indeed, …), checked on every redirect hop, with at most 5 redirects | `JdkOutboundHttp` + `AssistedSiteDenylist`, tested by `JdkOutboundHttpTest` and `AssistedSiteDenylistTest` |
| `Host` must be `localhost`/`127.0.0.1`; non-GET/HEAD requests with a foreign `Origin` get 403; no CORS | `LocalOnlyRequestFilter`, tested by `LocalOnlyRequestFilterTest` and `StatusIT` |
| Frontend API types match the backend | `OpenApiSnapshotTest` + `gen:api` |
| Stored resumes never change: nothing in `resumes` deletes or renames a file or uses `REPLACE_EXISTING`, maps PUT/PATCH/DELETE, has an update/delete method or updates/deletes `resumes_version`; the database refuses row changes too. Overwrite protection itself is the no-replace move plus the existence check in `ResumeFiles` | `ArchitectureRulesTest`, `ResumesImmutabilityTest`, the V11 trigger (`ResumesIT`) |

## License

MIT. See [LICENSE](LICENSE).
