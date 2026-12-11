# Round 2 verification digest (r2-1): job sources for automated collection

Accessed 2026-11-03. 15 of 16 tool calls used. Every claim below comes from a page fetched during this run; claims with no retrieved evidence are marked unverified.

## Claims (Part A)

### A1. Adzuna

1. The public search docs page shows only the `gb` country code (`/v1/api/jobs/gb/search/1`) and only `sort_by=salary`. It mentions neither `max_days_old` nor `sort_by=date`, and it points to /activedocs for the full parameter list. | https://developer.adzuna.com/docs/search | Adzuna | undated | accessed 2026-11-03 | high (for what the page says) | coverage, date-field
2. The /activedocs page served only navigation and an intro without a login. I could not retrieve the endpoint reference (country list, `max_days_old`, `sort_by` values); it may need an account or JavaScript. | https://developer.adzuna.com/activedocs | Adzuna | undated | accessed 2026-11-03 | high (that it was not retrievable) | access-method
3. A community SDK README shows a `SortBy.Date` / `sortBy: 'date'` option. This is second-hand: it suggests a date sort exists in the raw API, but it does not prove the parameter name. | https://cdn.jsdelivr.net/npm/adzuna-sdk@0.1.2/README.md | third-party npm package | undated | accessed 2026-11-03 | low | date-field
4. India support (`in`), `max_days_old`, and the live adzuna.in count of "java developer" jobs remain **unverified** this run. Adzuna has a separate Terms of Service page (https://developer.adzuna.com/docs/terms_of_service), which I did not read. | n/a | n/a | n/a | accessed 2026-11-03 | unverified | coverage, terms

### A2. Infopark Kochi

5. robots.txt contains `User-agent: *` followed by an empty `Disallow:`, so it allows all paths to all crawlers. | https://infopark.in/robots.txt | Infopark Kochi | undated | accessed 2026-11-03 | high | terms
6. The job-search page has no separate terms link. Its only disclaimer: "Infopark acts solely as a facilitator and bears no responsibility for the recruitment process… Applicants are advised to verify job postings and communicate directly with the respective companies." | https://infopark.in/companies/job-search | Infopark Kochi | undated | accessed 2026-11-03 | high | terms
7. The list page shows a Posted date (dd-mm-yyyy, for example 03-11-2026) and a Last Date to Apply for each listing. Details URLs follow the pattern `/company-jobs/details/{companyId}/{jobId}` with sequential job ids (26537–26541 seen). Listings seen were posted on 02-11-2026 and 03-11-2026, so the board updates daily. | https://infopark.in/companies/job-search | Infopark Kochi | undated | accessed 2026-11-03 | high | date-field, access-method
8. The Details page I opened (job 26540, Backend Developer – Python) shows a company HR email (form `hr@<company-domain>`, linked as mailto) and a company phone number. It has no apply button (you apply by emailing a resume) and no posted date (the date is only on the list page). The footer has a copyright notice and no usage terms. | https://infopark.in/company-jobs/details/566/26540 | Infopark Kochi | undated | accessed 2026-11-03 | high (one listing sampled) | contact-data, date-field

### A3. Hacker News via Algolia

9. The Algolia HN API endpoint `/api/v1/search_by_date` answered without a key or authentication and returned November 2026 comments, ordered newest first (`tags=comment`, `query=...`). The response had no rate-limit headers or fields. | https://hn.algolia.com/api/v1/search_by_date?query=java%20remote&tags=comment&hitsPerPage=15 | Algolia (HN Search) | live | accessed 2026-11-03 | high | access-method, rate-limit
10. The docs page (hn.algolia.com/api) renders client-side, so the fetch returned only the title. **No rate-limit figure and no terms of use or permission statement were retrieved, so both are unverified.** | https://hn.algolia.com/api | Algolia | undated | accessed 2026-11-03 | unverified | rate-limit, terms
11. The sample of 15 comments all came from "Ask HN: Who **wants to be** hired? (November 2026)", posted 2026-11-02, which is the job seekers' thread. 14 of 15 included an email, plain or obfuscated (`[at]`, `{at}`, `<at>`). I saw no comments from "Who is hiring?", so whether employer posts include contact emails is **unverified**. The sample also shows that a collector must filter by `story_title` / story id, because a keyword search mixes the two thread types. Personal addresses are deliberately not reproduced here. | same as 9 | Algolia (HN Search) | 2026-11-02 | accessed 2026-11-03 | medium | contact-data, coverage

## Verification (Part B)

| id | status | evidence URL | note |
| --- | --- | --- | --- |
| B1 | verified | https://github.com/lever/postings-api | Direct read of the primary README: "Note that all job postings in the `published` state are publicly viewable." and "These jobs may be scraped by third parties." The README documents no date or timestamp field on posting objects, and its rate limit (2 POST/s) applies to application creates. |
| B2 | partly verified; scraping clause and XML-for-publishers unverified | https://www.indeed.com/legal | Direct read confirms "Last updated: September 29, 2026". In the first 200,000 of about 349,000 characters I did not find a general ban on bots, scrapers, spiders, or AI/agentic AI. Related clauses I did find: a ban on bots automating Indeed Apply (A 3.5), on scraping the resume database (Smart Sourcing 2.2), and on automated account creation (D 7.1). The API terms name Developers, API Users (employers, ATS), and the Sponsored Jobs API (spending advertisers only). They do not describe an XML API for publishers or affiliates. The remaining ~149,000 characters were not read, so the claimed clause may still be there. |
| B3 | verified | https://github.com/remotive-com/remote-jobs-api | Direct primary read: "Jobs displayed are delayed by 24 hours"; fetch "a couple of times a day", "max. 4 times a day"; "more than 2x per minute" gets blocked. You must link back and credit Remotive, and you may not pass jobs on to Jooble, Google Jobs, LinkedIn, etc. The date field is `publication_date`. The 24 h delay means Remotive cannot provide jobs posted in the last 24 hours. |
| B4 | verified | https://himalayas.app/docs/remote-jobs-api | Direct primary read: "You can show the jobs on your own job board, site or app without asking us first", with visible Himalayas credit and Apply via `applicationLink`. These terms apply to "commercial and personal integrations". `pubDate` = "When the job was last updated, as a Unix timestamp in seconds". Rate limits: 60/min and 10,000/day per account; keyless callers share one public allowance. Search filters by `country` (plus `worldwide`); there is no date filter, only an example `sort=recent`. |

## Looked for, not found

- Adzuna: the full parameter reference (country list including `in`, `max_days_old`, `sort_by` values). /activedocs was not retrievable without a login or JavaScript. I did not read the Adzuna ToS and have no live adzuna.in "java developer" count.
- HN Algolia API: a documented rate limit and any terms of use (the docs page is client-rendered). I have no sample of "Who is hiring?" employer comments, so I could not check whether they carry contact emails.
- Indeed: an explicit general clause banning automated systems, scrapers, or AI agents from accessing the Site in the first 200k characters of /legal. Any description of the XML/Publisher API being for publishers or affiliates.
- Infopark: a dedicated terms-of-use page. A posted date on the Details page (it appears only on the list page).
- Lever: a date field (e.g. `createdAt`) documented in the postings-api README.
