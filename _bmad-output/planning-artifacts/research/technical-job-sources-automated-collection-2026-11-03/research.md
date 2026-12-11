---
title: 'technical research: job sources for automated collection'
type: 'technical'
topic: 'job sources for automated collection'
decision: 'Which job sources besides LinkedIn and Naukri the job-hunt-autopilot daily run (CAP-1) collects from automatically'
source: 'native run'
status: complete
preset: 'standard'
validation: 'normal'
created: '2026-11-03'
updated: '2026-11-03'
claims_verified: 4
claims_unverified: 14
---

# technical research: job sources for automated collection

**Decision this research serves:** which job sources, besides LinkedIn and Naukri, the job-hunt-autopilot daily run (CAP-1) collects from automatically.

## Executive summary

**Collect automatically from four sources: Infopark Kochi, company job boards on Greenhouse, Lever, Ashby and Workable, Himalayas, and Jobicy. Add Adzuna once its India support is confirmed at signup.** Use every Indian portal (Indeed, Wellfound, Cutshort, Instahyre, Foundit, Hirist, Technopark) in assisted mode only, the same way as LinkedIn and Naukri.

What drives this:

1. **Infopark Kochi is the strongest single source for this user.** Its robots.txt allows every crawler on every path [27]. Listings are dated and new ones appear daily [26]. Detail pages show the company HR email and phone, and applications go by email [28]. That covers both CAP-1 (postings) and CAP-4 (contacts) for Kochi.
2. **The sanctioned automated sources barely cover India.** Company job-board APIs are free and keyless, but each one serves a single company [1][2][4][5]. No vendor publishes a list of its customers [8]. Remote-job APIs cover remote work worldwide [14][15]. No Indian portal offers a sanctioned automated channel [21][22][23][24][25]. LinkedIn and Naukri, in assisted mode, therefore stay the main way to find Bangalore roles. This research supports the spec's choice of a mixed approach.
3. **No automated API provides recruiter emails.** Infopark is the exception [1][2][4][5][9][13][14].

**Biggest caveat:** Adzuna's India support, its age filter, and the number of Java postings on every source are all **unverified**. The Java-volume scores in the matrix are judgment calls, not counts. Re-check before building, and refresh this report by 2027-05 (a selection report goes stale after two quarters).

## Requirements frame

**Hard gates.** A source is cut if it fails any of these:
1. Its terms allow automated access.
2. Each posting shows when it was posted, which the 24-hour filter needs.
3. It lists Java backend or full-stack roles.
4. It is free or cheap for one user.

**Weighted preferences:**

| Preference | Weight |
| --- | --- |
| Kochi / Kerala / Bangalore coverage | 3 |
| Java volume | 3 |
| Remote worldwide | 2 |
| Integration effort | 1 |
| Recruiter contact data | 1 |
| Stability | 1 |

## Company job boards (ATS public APIs)

Four ATS vendors offer a documented JSON postings endpoint that needs no authentication: Greenhouse [1], Lever [2], Ashby [4] and Workable [5]. Lever's README alone addresses automation directly, saying published postings "may be scraped by third parties" [2] (verified). None of them documents a rate limit for reads, and none charges anything [1][2][4][5].

Each has a date field, but they mean different things:

| Vendor | Field | Caveat |
| --- | --- | --- |
| Ashby | `publishedAt` | Resets when a job is re-published [4] |
| Lever | `createdAt` | Seen in a live call, not documented [3] |
| Greenhouse | `updated_at` | Changes when the post is edited [1] (medium) |
| Workable | `published_on` | Date only, no time, so a filter works at day level [5] |

SmartRecruiters returned public JSON with `releasedDate`, but its documented API needs a key [6] (medium). None of these APIs exposes a recruiter or apply email [1][2][4][5].

The catch is the **watch list**. Every call covers one company, and vendors publish no customer lists. Company slugs have to be gathered from board URLs, and the only lists found were stale or paid [8] (low). India coverage is the weak spot: the ATS products Indian firms use (Zoho Recruit, Keka, Darwinbox) offer no sanctioned public feed. Keka has only an OAuth API and an embed widget [7]. Its JSON route is unofficial.

## Aggregators and remote boards

- **Adzuna.** Its terms explicitly allow "personal job search". Displayed jobs must carry an "Adzuna" link [10]. Keys are free, and results carry a `created` date [9]. Its public docs show only `gb` and `sort_by=salary`. The full parameter reference needs a login, so India (`in`) and an age filter remain **unverified** [9].
- **Himalayas.**
  - **Terms:** jobs can be shown in your own app with visible credit, and Apply must use its `applicationLink` [14] (verified).
  - **Limits:** a free key allows 60 requests/minute and 10,000/day, and results filter by `country` / `locationRestrictions` [14].
  - **Dates:** `pubDate` is the *last-updated* time, and data refreshes every 24h [14] (verified). A job only counts as new by its id.
- **Jobicy.** No key is needed. `pubDate` is the original publish date, the feed covers 7 days, and it asks for at most one sync per hour [15]. Its docs list no India geo slug [15] (medium).
- **RemoteOK.** The feed has `date` and `epoch` and requires a followed link-back. A recent sample was mostly non-engineering roles [13].
- **Remotive.** **Fails the date gate.** Its public API delays jobs by 24h and allows at most 4 fetches a day [11][12] (verified).
- **Jooble and Careerjet.** Keys are issued to publisher websites, and Careerjet also requires the end user's IP and user agent [16][17]. Personal use is not clearly covered, so both are cut.
- **Arbeitnow.** Europe and UK only [18]. Cut.
- **JSearch.** It has a `date_posted=today` filter, but pricing comes only from vendor marketing and its data source is unconfirmed [19] (low). Cut until provenance is clear.
- **HN "Who is hiring?".** The Algolia API answered without a key [20]. Its terms and rate limit were not retrievable, and it's a monthly thread. Wildcard only.

## Indian portals and Kerala boards

- **Infopark Kochi** passes every gate. Robots.txt allows all [27], and the only disclaimer says Infopark is a facilitator [26].
  - **Listings:** the list page shows the posted date and last date to apply. Job ids are sequential, and new listings appeared on 02-11 and 03-11 [26].
  - **Detail pages:** the one sampled showed an `hr@` mailto and a phone number [28] (one sample).
  - **Gaps:** there is no keyword or date filter and no API [26], so collection means parsing HTML. The first page had no Java roles, so volume is low or unknown [26].
- **Technopark Trivandrum** loads its listings with JavaScript, so nothing could be verified [29]. It needs a check for its JSON endpoint and terms.
- **Indeed's terms** (updated 2026-09-29) were quoted in round 1 as banning bots, scrapers and AI agents [21]. A second read confirmed the date but did not find that clause in the first 57% of the page. Status: **unverified**. Bot bans on Indeed Apply and resume scraping were confirmed [21]. In any case, Indeed has no sanctioned channel for job seekers, so it stays assisted.
- **Wellfound's terms** ban scraping and robots [22] (dated 2020).
- **Cutshort's robots.txt** disallows its job pages [23].
- **Instahyre and Foundit** returned 403 on their terms pages [24][25].
- **Hirist** may have a recency filter, but the only evidence is a third-party scraper [30] (low).
- **Assisted channel:** job-alert emails exist on these portals [21] and could be parsed from the user's own inbox. That would mean giving the system mailbox access, which the spec currently avoids.

## Decision matrix

Scores run 0–5, and weighted totals are out of 55. *Italic* cells are judgment calls or rest on unverified claims. Re-weight freely.

| Source | Kerala/BLR ×3 | Java vol ×3 | Remote ×2 | Effort ×1 | Contact ×1 | Stability ×1 | **Total** |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Infopark Kochi | 5 | *2* | 0 | 2 | 5 | 4 | **32** |
| ATS boards (GH/Lever/Ashby/Workable) | *2* | *3* | 4 | 3 | 0 | 5 | **31** |
| Adzuna (if `in` confirmed) | *3* | *3* | *1* | 5 | 0 | 4 | **29** |
| Himalayas | 0 | *2* | 5 | 5 | 0 | 3 | **24** |
| Jobicy | 0 | *2* | 4 | 5 | 0 | 3 | **22** |
| HN Who is hiring (terms unverified) | *1* | *1* | 3 | 3 | *3* | 4 | **22** |
| RemoteOK | 0 | 1 | 3 | 5 | 0 | 3 | **17** |

**Cut at the gates:**
- Remotive: posting dates are 24h behind [11].
- Jooble and Careerjet: keys are for publisher websites [16][17].
- Arbeitnow: Europe only [18].
- JSearch: data source unconfirmed [19].
- Indeed, Wellfound, Cutshort, Instahyre and Foundit: no sanctioned automated channel [21]–[25]. These go to assisted mode.

## Cross-dimension insights

- **"Posted in the last 24h" needs the system's own first-seen time.** Each source means something different by its date: published, updated, re-published, or date only [1][4][5][14]. Recording when the system first saw a posting, and applying the 24h rule to whichever is earlier (that time or the source's publish date), makes the filter behave the same across sources.
- **CAP-11 can grow the ATS watch list.** Every posting the user adds from LinkedIn or Naukri names a company. Looking up that company's Greenhouse, Lever, Ashby or Workable board, and adding it to the watch list, removes the need for a slug list [8] and makes the list grow from the user's real targets.
- **Contact data is the scarce resource.** Only Infopark supplies HR emails automatically [28]. Everywhere else, CAP-4 depends on emails found in the posting text and on the assisted LinkedIn People step.
- **Credit and link-back rules mean the UI must show each posting's source.** Adzuna [10], Himalayas [14], RemoteOK [13] and Jobicy [15] all require it.

## Recommendations

| # | Recommendation | Feeds | Confidence |
| --- | --- | --- | --- |
| 1 | Make Infopark Kochi a daily automated source. Fetch the list pages, then the detail pages of new job ids. Extract the HR email and phone into CAP-4. | spec CAP-1/CAP-4; architecture | High on access and contact (verified robots.txt, one detail sample) |
| 2 | Poll Greenhouse, Lever, Ashby and Workable boards for a user-maintained watch list. Seed it from known Bangalore and remote-first companies, and grow it from CAP-11 additions. | spec CAP-1; architecture (watch-list entity) | High on access; India volume unverified |
| 3 | Add Himalayas and Jobicy for remote roles worldwide, filtered to jobs open to India or worldwide. Treat Himalayas jobs as new by id, not by `pubDate`. | spec CAP-1 | High (verified terms) |
| 4 | Register for Adzuna and test whether `in` and an age filter work. If they do, Adzuna becomes the broad India source. If not, drop it. | spec open question | Unverified, conditional |
| 5 | Store a `first_seen_at` timestamp per posting, and apply the 24h rule to whichever is earlier: that time or the source's publish date. | architecture constraint | Medium (inferred from date-field differences) |
| 6 | Show source credit and a link-back on every posting. | UX / architecture constraint | High |
| 7 | Keep LinkedIn, Naukri, Indeed, Wellfound, Cutshort, Instahyre, Foundit, Hirist and Technopark in assisted mode. | spec constraint (already in place) | High for Wellfound and Cutshort; Indeed ban clause unverified |

## Open questions

- **Adzuna India support and age filter:** register a key and call `/jobs/in/search/1`. This takes 5 minutes.
- **Java volume per source:** run each source's search for a week and count the matching postings. Better done after building than by more research.
- **Technopark:** check the JSON endpoint behind its job search and its terms. A Deepen run could cover this.
- **Indian ATS feeds (Keka, Zoho Recruit, Darwinbox):** is any sanctioned public feed available? Sample the careers pages of Kochi and Bangalore companies.
- **HN Algolia terms and rate limit**, and whether employer posts include emails.
- **Indeed's general bot clause:** read the rest of indeed.com/legal. This doesn't change the decision.
- **Job-alert email parsing:** does the user want the system to read their inbox? That is a spec decision, not a research one.

## Source appendix

| # | Supports | Publisher | Pub date | Accessed | Confidence |
| --- | --- | --- | --- | --- | --- |
| [1] | Greenhouse keyless GET, `updated_at`, no contact | [Greenhouse](https://docs.greenhouse.io/job-board.html) | undated | 2026-11-03 | high |
| [2] | Lever keyless; "may be scraped by third parties" | [Lever](https://github.com/lever/postings-api) | undated | 2026-11-03 | high (verified) |
| [3] | Lever `createdAt` in a live response | [Lever live API](https://api.lever.co/v0/postings/leverdemo?mode=json&limit=1) | live | 2026-11-03 | medium |
| [4] | Ashby keyless, `publishedAt`, workplaceType | [Ashby](https://developers.ashbyhq.com/docs/public-job-posting-api) | undated | 2026-11-03 | high |
| [5] | Workable keyless, `published_on` date only | [Workable](https://workable.readme.io/reference/jobs-1) | undated | 2026-11-03 | high |
| [6] | SmartRecruiters public JSON, `releasedDate` | [SmartRecruiters](https://developers.smartrecruiters.com/docs/posting-api) | undated | 2026-11-03 | medium |
| [7] | Keka: OAuth API, embed widget only | [Keka](https://help.keka.com/hc/en-us/articles/39946571327505-How-to-integrate-Keka-Hire-with-organization-s-career-portal) | undated | 2026-11-03 | low |
| [8] | No vendor customer lists; slug discovery | [jobspipe](https://jobspipe.dev/companies-using/lever.md) | undated | 2026-11-03 | low |
| [9] | Adzuna keys, `created`; docs show only gb | [Adzuna](https://developer.adzuna.com/docs/search) | undated | 2026-11-03 | high |
| [10] | Adzuna terms allow personal job search; attribution | [Adzuna](https://developer.adzuna.com/docs/terms_of_service) | undated | 2026-11-03 | high |
| [11] | Remotive 24h delay, 4 fetches a day | [Remotive](https://github.com/remotive-com/remote-jobs-api) | undated | 2026-11-03 | high (verified) |
| [12] | Remotive terms, link-back, no redistribution | [Remotive](https://remotive.com/remote-jobs/api) | undated | 2026-11-03 | high |
| [13] | RemoteOK date/epoch, link-back required | [Remote OK](https://remoteok.com/api) | live | 2026-11-03 | high |
| [14] | Himalayas terms, limits, `pubDate` = updated | [Himalayas](https://himalayas.app/docs/remote-jobs-api) | undated | 2026-11-03 | high (verified) |
| [15] | Jobicy keyless, real `pubDate`, hourly sync, credit | [Jobicy](https://jobicy.com/jobs-rss-feed) | undated | 2026-11-03 | high |
| [16] | Jooble keys for webmasters | [Jooble](https://jooble.org/api/about) | undated | 2026-11-03 | high |
| [17] | Careerjet publisher keys, user_ip required | [Careerjet](https://www.careerjet.com/partners/api) | undated | 2026-11-03 | high |
| [18] | Arbeitnow Europe-only | [Arbeitnow](https://www.arbeitnow.com/blog/job-board-api) | undated | 2026-11-03 | medium |
| [19] | JSearch pricing, vendor marketing only | [OpenWeb Ninja](https://www.openwebninja.com/blog/best-job-data-apis-2026) | 2026 | 2026-11-03 | low |
| [20] | HN Algolia keyless search_by_date | [Algolia HN](https://hn.algolia.com/api/v1/search_by_date?query=java%20remote&tags=comment&hitsPerPage=15) | live | 2026-11-03 | high |
| [21] | Indeed terms 2026-09-29; general bot clause unverified | [Indeed](https://www.indeed.com/legal) | 2026-09-29 | 2026-11-03 | medium (partly verified) |
| [22] | Wellfound bans scraping and robots | [Wellfound](https://wellfound.com/terms) | 2020-06-05 | 2026-11-03 | high (stale) |
| [23] | Cutshort robots disallows job pages | [Cutshort](https://cutshort.io/robots.txt) | undated | 2026-11-03 | high |
| [24] | Instahyre terms 403 | [Instahyre](https://www.instahyre.com/terms/) | n/a | 2026-11-03 | high (for the 403) |
| [25] | Foundit terms 403 | [Foundit](https://www.foundit.in/info/terms-and-conditions) | n/a | 2026-11-03 | high (for the 403) |
| [26] | Infopark dated listings, daily updates, disclaimer, no filter | [Infopark Kochi](https://infopark.in/companies/job-search) | live | 2026-11-03 | high |
| [27] | Infopark robots.txt allows all | [Infopark Kochi](https://infopark.in/robots.txt) | undated | 2026-11-03 | high |
| [28] | Infopark detail page shows HR email and phone | [Infopark Kochi](https://infopark.in/company-jobs/details/566/26540) | live | 2026-11-03 | high (one sample) |
| [29] | Technopark listings rendered by JavaScript | [Technopark](http://technopark.in/job-search) | live | 2026-11-03 | medium |
| [30] | Hirist recency filter (third party) | [Apify](https://apify.com/data_daemon/hirist-jobs-scraper) | undated | 2026-11-03 | low |

## Staleness map

Computed with `recon_kit.py staleness`, using these windows: terms, access method, date fields and contact data 6 months; coverage 12 months; pricing 3 months.

| Claim | Class | Re-check by |
| --- | --- | --- |
| [22] Wellfound bans scraping (terms dated 2020-06) | terms | **already stale**, re-read before relying on it |
| [19] JSearch pricing | pricing | 2027-02-03 |
| [21] Indeed bot clause | terms | 2027-03-29 |
| [2] [10] [14] [27] Lever, Adzuna, Himalayas, Infopark terms | terms | 2027-05-03 |
| [1] [4] [5] [11] [28] ATS endpoints and date fields, Remotive delay, Infopark contacts | access / date / contact | 2027-05-03 |
| [9] Adzuna India coverage | coverage | 2027-11-03 |

Apart from Wellfound, the earliest re-check is **2027-02-03** (JSearch pricing, a cut source). The whole report needs a Refresh by **2027-05-03**.
