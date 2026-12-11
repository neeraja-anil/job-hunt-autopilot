# Digest: Indian job portals and Kerala job boards (round 1, agent 1)

Scope: Instahyre, Cutshort, Wellfound, Foundit, Hirist, Indeed India, iimjobs/Updazz, Glassdoor India, Infopark, Technopark, Cyberpark, KSUM. Budget: 15 tool calls (13 research). Several candidates could not be checked inside the budget; they are listed under "Looked for, not found" and marked unverified in the table.

## Claims

1. Indeed Terms (Site Rules, s.21) prohibit "Use [of] any automated system (bots, scrapers, spiders, AI or Agentic AI) to access, data-mine, or submit content to the Site", and "You may not crawl, scrape, extract data from, reproduce, duplicate, copy...". Crawling is only "conditionally grant[ed]... solely as outlined in our robots.txt file". | https://www.indeed.com/legal | Indeed | last updated 2026-09-29 | accessed 2026-11-03 | high | terms
2. Indeed Terms s.21 also forbid accessing the Site "through any means other than the public interfaces provided by Indeed" and accessing data "by automated means or otherwise, without permission". It also says Indeed may use technical measures to detect unauthorized automated access. | https://www.indeed.com/legal | Indeed | 2026-09-29 | accessed 2026-11-03 | high | terms
3. Indeed's Affiliate Acceptable Use Policy is about its XML API. Use must follow that policy (s.3), and s.4 forbids "the use of robots or other automated query tools", redistributing results, and storing job search content (s.4(f),(h),(i)). The API is for affiliates/publishers, not a personal job seeker. | https://www.indeed.com/legal | Indeed | 2026-09-29 | accessed 2026-11-03 | medium (s.6 "Job Search Content" truncated, not read) | access-method
4. Indeed Terms mention "job alert emails that you have subscribed to" (s.E.1) only in passing. This confirms that job alert emails exist as a user-facing channel. No RSS/feed clause was found in the parts read. | https://www.indeed.com/legal | Indeed | 2026-09-29 | accessed 2026-11-03 | medium | alert-channel
5. Indeed Terms s.22(4), on third-party automations, say rules "against scraping, bots, and other automated activity, remain in full effect." | https://www.indeed.com/legal | Indeed | 2026-09-29 | accessed 2026-11-03 | high | terms
6. Wellfound General Terms s.III forbid copying content "through the use of automated or non-automated harvesting, collection or 'scraping'" and forbid "use [of] any automated system (including a spider, robot, or offline reader) to access the Site or Services". The only exception is a revocable permission for public search engines. No API is mentioned. | https://wellfound.com/terms | Wellfound | last updated 2020-06-05 (older than 12 months; flag) | accessed 2026-11-03 | high | terms
7. Cutshort robots.txt (User-agent: *) disallows the job view paths `/view/j/`, `/vj/`, `/*?job_listing`, `/*?free_text`, `/apply/` and `/profile/`, and lists `sitemap_jobs.xml`, `sitemap_listings.xml` and an `llms.txt`. Cutshort's ToS was not read. | https://cutshort.io/robots.txt | Cutshort | undated | accessed 2026-11-03 | high (for robots content); low (for implication) | terms
8. The Infopark Kochi job listing page shows, per listing, a posting date, job title, company and last date to apply, plus a Details link. Example: GALTech "AI, Data Science & Full Stack Trainer Cum Developer", posted 02-11-2026, apply by 15 Nov 2026. | https://infopark.in/companies/job-search | Infopark (Govt. of Kerala) | live page | accessed 2026-11-03 | high | date-field
9. The Infopark job page has location tabs (Kochi Phase 1/2, Cherthala, Thrissur, Ernakulam South Metro) but no visible date filter, keyword search, RSS or API. | https://infopark.in/companies/job-search | Infopark | live | accessed 2026-11-03 | medium (rendered-text view only) | access-method
10. Infopark coverage: 20 listings per page, with at least 18 pages (about 360 listings, estimate). On page 1, no listing mentioned Java. One was full-stack, and there was a React frontend role (Gapblue, 02-11-2026). | https://infopark.in/companies/job-search | Infopark | live | accessed 2026-11-03 | medium | coverage
11. Infopark listings show no recruiter email or phone on the list page. The only contacts shown are Infopark's general ones (+91-484-2415217, info@infopark.in). Detail pages were not checked. | https://infopark.in/companies/job-search | Infopark | live | accessed 2026-11-03 | medium | contact-data
12. technopark.org/job-search 301-redirects to technopark.in/job-search. The listings load dynamically (no listings in static HTML). Filters visible: Type (Job Posting / Walk-In Drive) and a search box. No date filter, RSS or API is visible. | http://technopark.in/job-search | Technopark | live | accessed 2026-11-03 | medium | access-method
13. No evidence of an official Kerala Startup Mission jobs portal was found. KSUM's Wellfound company page shows no jobs. | https://wellfound.com/company/kerala-startup-mission (via search) | Wellfound / web search | undated | accessed 2026-11-03 | low (absence of evidence from one search) | coverage
14. A third-party Apify "Hirist Jobs Scraper" passes `postedWithinDays` and location/experience filters through to Hirist's own search, and claims to return recruiter details. This suggests Hirist search supports a recency filter. It is inferred from a scraper's documentation, not Hirist's own pages, and Hirist's ToS was not read. | https://apify.com/data_daemon/hirist-jobs-scraper | Apify (third party) | undated | accessed 2026-11-03 | low | date-field
15. instahyre.com/terms/ and foundit.in/info/terms-and-conditions returned HTTP 403 to the fetcher. Their terms are unverified this run. The block itself shows that bot-style access is actively refused. | https://www.instahyre.com/terms/ ; https://www.foundit.in/info/terms-and-conditions | Instahyre; Foundit | n/a | accessed 2026-11-03 | high (for the 403); n/a for terms | access-method

## Per-candidate summary

| Candidate | Sanctioned automated channel | ToS on automation | Posted date / 24h filter | Kerala/Bangalore coverage | Contact data | Assisted-mode option |
| --- | --- | --- | --- | --- | --- | --- |
| Indeed India | None for job seekers. XML API is affiliate-only and forbids storing results (claim 3) | Explicitly prohibits bots, scrapers, AI/agentic access and crawling outside robots.txt (claims 1, 2, 5) | Unverified this run | Unverified this run | Unverified | Job alert emails exist (claim 4). Parse from the user's own inbox |
| Wellfound | None found; no API in terms | Prohibits scraping and any spider/robot access (claim 6; terms dated 2020) | Unverified | Unverified | Unverified | Unverified (job alert emails likely, not evidenced) |
| Cutshort | None found | robots.txt disallows job view, listing-query and free-text search paths for all agents (claim 7). ToS not read | Unverified | Unverified | Unverified | Unverified |
| Instahyre | None found | Terms page 403 to bots; content unverified (claim 15) | Unverified | Unverified | Unverified | Unverified |
| Foundit | None found | Terms page 403 to bots; content unverified (claim 15) | Unverified | Unverified | Unverified | Unverified |
| Hirist | None found | Not read | Recency filter likely (inferred from third-party scraper, claim 14) | Unverified | Third party claims recruiter info is exposed (low) | Unverified |
| iimjobs / Updazz | Not checked | Not checked | Not checked | Not checked | Not checked | Not checked |
| Glassdoor India | Not checked | Not checked | Not checked | Not checked | Not checked | Not checked |
| Infopark Kochi | None (no RSS/API seen) | ToS/robots not read | Yes: "date of posting" and "last date to apply" on every listing. No date filter, but listings appear newest first (unverified ordering) (claims 8, 9) | About 360 listings total (estimate). Few or no Java roles on page 1 (claim 10) | Not on list page; detail pages unchecked (claim 11) | Daily manual check of page 1. A polite single-page fetch is possible if ToS/robots allow (unverified) |
| Technopark Trivandrum | None seen | Not read | Unverified (JS-rendered) | Unverified | Unverified | Manual browse; type filter for walk-ins (claim 12) |
| Cyberpark Kozhikode | Not checked | Not checked | Not checked | Not checked | Not checked | Not checked |
| KSUM | No jobs portal found (claim 13) | n/a | n/a | n/a | n/a | n/a |

## Leads

- Infopark: fetch `https://infopark.in/robots.txt` and the site's terms/disclaimer, and open one listing's Details page to check for a recruiter email. Infopark is the most promising Kochi source: it is government-run, has dated listings, and no login.
- Technopark: inspect the XHR/JSON endpoint behind `technopark.in/job-search`, and read technopark.in robots.txt and terms.
- Indeed: read the remaining section 6 ("Job Search Content") of the Affiliate AAUP (offset 300000 of /legal), and check `in.indeed.com/robots.txt`. The practical route is Indeed job alert emails (daily) parsed from the user's inbox, plus the `fromage=1` saved-search URL (the URL parameter is unverified this run).
- Cutshort: read the ToS. Also check whether `sitemap_jobs.xml` carries `<lastmod>`, since robots.txt lists it publicly. Reading a sitemap is not the same as permission to fetch the disallowed `/vj/` pages.
- Instahyre and Foundit: retry the terms pages from a normal browser (403 to the fetcher). Check whether email job alerts exist.
- Hirist: read hirist.tech terms and robots.txt, and confirm the native "posted within" filter and email alerts.
- Glassdoor, iimjobs/Updazz, Cyberpark (cyberparkkerala.org): not reached in this run. Glassdoor job alert emails are a probable assisted channel (unverified).

## Looked for, not found

- Any official job-seeker API or RSS feed for any candidate. None found in the material read. Indeed's API is affiliate-only.
- A date or "last 24 hours" filter on Infopark or Technopark.
- Java backend listing counts for Bangalore or Kochi on any portal. No search-page counts were retrieved.
- An official KSUM jobs portal.
- Instahyre and Foundit terms content (HTTP 403).
- Hirist's own documentation of filters or alerts.
