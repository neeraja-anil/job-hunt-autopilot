# Digest: job aggregator APIs and remote-job boards (round 1, agent 1)

Scope: automated daily collection by a single-user personal tool of Java backend / full-stack roles posted in the last 24h (remote worldwide, or Kochi / Bangalore / Kerala). All sources accessed 2026-11-03. Budget: 13 web reads/searches. WebFetch summarizes pages through a small model, so the quoted wording is close to the source but may not be verbatim.

## Claims

1. Adzuna search API authenticates with `app_id` + `app_key` query params, and keys come from free registration; the country is a URL path segment (example `/jobs/gb/`) | https://developer.adzuna.com/docs/search | Adzuna | undated | accessed 2026-11-03 | high | access-method
2. Adzuna results carry `created` (ISO 8601 UTC); descriptions are only a snippet; the example responses show no contact/email field | https://developer.adzuna.com/docs/search | Adzuna | undated | accessed 2026-11-03 | high (date field), medium (no contact) | date-field
3. Adzuna API terms explicitly permit "personal job search". Displayed listings must show the word "Adzuna" (min 116x23 px) linked to the local Adzuna domain. Commercial analysis, resale and lead generation need a licence | https://developer.adzuna.com/docs/terms_of_service | Adzuna | undated | accessed 2026-11-03 | high | terms
4. Adzuna free API keys are issued immediately with no payment details. The terms page gives no default call limits (they are shown per account), and higher volumes are paid | https://developer.adzuna.com/docs/terms_of_service | Adzuna | undated | accessed 2026-11-03 | medium | pricing
5. Remotive API: `GET https://remotive.com/api/remote-jobs` with no key in the example; params `category`, `search`, `company_name`, `limit`; fields include `publication_date` and `candidate_required_location` | https://github.com/remotive-com/remote-jobs-api | Remotive (GitHub) | undated | accessed 2026-11-03 | high | access-method
6. Remotive public API jobs are delayed 24 hours, so a "posted in last 24h" query returns jobs that are already 24-48h old on Remotive | https://remotive.com/remote-jobs/api | Remotive | undated | accessed 2026-11-03 | high | date-field
7. Remotive advises at most 4 fetches per day and blocks more than 2 requests per minute | https://github.com/remotive-com/remote-jobs-api | Remotive (GitHub) | undated | accessed 2026-11-03 | high | rate-limit
8. Remotive terms: link back to the Remotive job URL and credit Remotive, or access may be terminated. Do not submit the jobs to third-party boards (Jooble, Neuvoo, Google Jobs, LinkedIn). Do not use the jobs to collect signups or emails. A paid private API exists | https://remotive.com/remote-jobs/api | Remotive | undated | accessed 2026-11-03 | high | terms
9. RemoteOK `https://remoteok.com/api` returns a JSON array whose first element is a legal notice: link back (followed, not nofollow) and credit Remote OK, "If you do not we'll have to suspend API access"; no logo without permission | https://remoteok.com/api | Remote OK | live feed | accessed 2026-11-03 | high | terms
10. RemoteOK job objects carry `date` (ISO 8601 with offset) and `epoch`, plus `location` (often blank) and `apply_url` (a remoteok.com URL). No email field appeared in the part read (first 100k of 650k chars). Recent sample was mostly non-engineering roles | https://remoteok.com/api | Remote OK | live feed | accessed 2026-11-03 | high (fields), medium (no email) | date-field
11. Himalayas API: browse `himalayas.app/jobs/api` (cursor, max 20 per request) and search `/jobs/api/search` with `q`, `country`, `worldwide`, `exclude_worldwide`, `seniority`, `employment_type`, `timezone`, `sort`, `page`. The key is optional and free | https://himalayas.app/docs/remote-jobs-api | Himalayas | undated | accessed 2026-11-03 | high | access-method
12. Himalayas rate limit with a key: 60 requests/min and 10,000/UTC day. Without a key there is one public allowance shared by all unauthenticated callers. Cached responses don't count | https://himalayas.app/docs/remote-jobs-api | Himalayas | undated | accessed 2026-11-03 | high | rate-limit
13. Himalayas `pubDate` is the last-updated time (Unix seconds), not necessarily first-posted. API data is cached and refreshed every 24h | https://himalayas.app/docs/remote-jobs-api | Himalayas | undated | accessed 2026-11-03 | high | date-field
14. Himalayas terms: showing jobs in your own site or app is allowed without asking. Visible Himalayas credit is required, Apply must use the API `applicationLink`, and the jobs must not be passed to other boards, aggregators, Google Jobs or LinkedIn | https://himalayas.app/docs/remote-jobs-api | Himalayas | undated | accessed 2026-11-03 | high | terms
15. Himalayas `locationRestrictions` (array of `alpha2`/`name`/`slug`; empty means worldwide) supports filtering remote jobs open to India candidates | https://himalayas.app/docs/remote-jobs-api | Himalayas | undated | accessed 2026-11-03 | high | coverage
16. Jobicy API `GET https://jobicy.com/api/jobs` needs no key. Params are `count` (1-100), `cursor`, `geo`, `industry` and `tag` (title keyword). `pubDate` is the original publication date, and the feed covers only the last 7 days | https://jobicy.com/jobs-rss-feed | Jobicy | undated | accessed 2026-11-03 | high | access-method
17. Jobicy guidance: start a sync pass at most once per hour ("a few per day are usually enough"); RSS polling no more than once per hour. Rate limits apply (429), but no numbers are given | https://jobicy.com/jobs-rss-feed | Jobicy | undated | accessed 2026-11-03 | high | rate-limit
18. Jobicy terms: credit Jobicy as the source and keep apply links pointing at Jobicy pages; storing and redistributing is permitted. An optional commercial key returns direct ATS links at $0.01 per new direct-link job | https://jobicy.com/jobs-rss-feed | Jobicy | undated | accessed 2026-11-03 | high | terms
19. Jobicy docs list no `india` geo slug (the APAC examples omit India); current slugs come from `?get=locations` | https://jobicy.com/jobs-rss-feed | Jobicy | undated | accessed 2026-11-03 | medium | coverage
20. Jooble API access: fill in a form (name, position, email, website, phone) to get a key. The stated purpose is for portal or search-engine webmasters to show Jooble results on their own site | https://jooble.org/api/about | Jooble | undated | accessed 2026-11-03 | high | access-method
21. Careerjet API needs a per-publisher-website key from a Publisher account (HTTP Basic auth). `user_ip` and `user_agent` are mandatory (403 otherwise). Params include `locale_code` (for example en_IN), `keywords`, `location`, `sort=date` and `page_size` up to 100. Each job has a `date` field (GMT) | https://www.careerjet.com/partners/api | Careerjet | undated | accessed 2026-11-03 | high | access-method
22. Careerjet's API is aimed at publisher websites ("each publisher website requires a unique API key"), and the page states no rate limits or cost | https://www.careerjet.com/partners/api | Careerjet | undated | accessed 2026-11-03 | medium | terms
23. Arbeitnow API `https://www.arbeitnow.com/api/job-board-api` is free with no key. It covers "latest jobs in Europe" (plus a UK version), sourced mainly from ATSs (Greenhouse, SmartRecruiters, etc.), and the page states no terms or rate limits | https://www.arbeitnow.com/blog/job-board-api | Arbeitnow | undated | accessed 2026-11-03 | medium | coverage
24. JSearch `date_posted` accepts all / today / 3days / week / month | https://deepline.com/docs/providers/openwebninja/openwebninja-jsearch-search.md | Deepline (third-party docs) | undated | accessed 2026-11-03 | medium | date-field
25. JSearch is priced at about $25 per 10,000 requests, with roughly 200 requests/month on what appears to be a free tier; one request returns a page of up to 10 jobs (vendor marketing, not the pricing page) | https://www.openwebninja.com/blog/best-job-data-apis-2026 | OpenWeb Ninja (vendor blog) | 2026 | accessed 2026-11-03 | low | pricing
26. The HN Algolia API offers `search` and `search_by_date`, `tags` (`story`, `comment`, `author_`, `story_ID`) and `numericFilters` on `created_at_i`, and states a per-IP hourly rate limit (value not retrieved) | https://hn.algolia.com/api | Algolia | undated | accessed 2026-11-03 | medium | access-method

## Per-candidate summary

| Candidate | Access | ToS on automation | Date field / age filter | India coverage | Free tier / cost | Contact data |
| --- | --- | --- | --- | --- | --- | --- |
| Adzuna | REST, free app_id+app_key | Personal job search explicitly allowed; "Adzuna" link attribution when displaying | `created` (ISO UTC). Age query param not confirmed this run (likely `max_days_old`, unverified) | Country set in URL path; `in` not confirmed this run (unverified) | Free key on signup; limits per account; paid higher volume | None seen in docs (snippet description only) |
| Jooble | REST POST, key via form | Framed for webmasters showing results on their site; terms not read | Not verified | Not verified | Not verified | Not verified |
| Careerjet | REST, publisher key, user_ip+user_agent required | Publisher/website model; personal tool fit unclear | `date` (GMT); `sort=date`, no age filter seen | `locale_code` en_IN format exists; supported list not read | Not stated | Not stated |
| Remotive | REST JSON, no key | Allowed with link-back + credit; max 4 fetches/day; no redistribution to boards | `publication_date`; **24h delay** on public API; no age param | `candidate_required_location` text | Free; paid private API (no price) | None listed |
| RemoteOK | JSON feed, no key | Allowed with followed link-back + credit, or suspension | `date` + `epoch`; no age param (filter client-side) | `location` free text, often blank | Free | No email field seen; `apply_url` goes to remoteok.com |
| Arbeitnow | REST JSON, no key | Not stated | Not confirmed (`created_at` unverified) | Europe/UK focus; India unlikely | Free; paid custom endpoint | Not stated |
| We Work Remotely RSS | Not checked (budget) | — | — | — | — | — |
| Himalayas | REST JSON, key optional (free) | Allowed in own app; credit + use `applicationLink`; no redistribution | `pubDate` = last-updated (Unix s); data refreshed every 24h | `country`/`worldwide` filters; `locationRestrictions` alpha2 | Free key: 60 req/min, 10k/day | hi@ for API support only; no posting contact seen |
| Working Nomads | Not checked (budget) | — | — | — | — | — |
| Jobicy | REST JSON + RSS, no key | Allowed with credit; at most hourly sync; redistribution permitted | `pubDate` (original publish); feed = last 7 days | No `india` geo slug in docs | Free; $0.01 per direct-ATS-link job (commercial key) | Apply links go to Jobicy pages |
| HN Who is Hiring | Algolia HN Search API (or Firebase) | Terms not retrieved | `created_at_i` numeric filter (comment timestamps) | Free text in comments | Free; per-IP hourly limit (value not retrieved) | Comments often include emails (unverified this run) |
| JSearch (RapidAPI / OpenWeb Ninja) | REST via RapidAPI key | Data-source provenance not verified from primary | `date_posted=today` etc. (third-party docs) | Not verified | ~200 req/mo free; ~$25/10k req (vendor blog, low confidence) | Not verified |

## Leads

- Adzuna activedocs (https://developer.adzuna.com/activedocs): confirm the `in` country and the age parameter (`max_days_old`?), and check the default per-key limits on an account page. Do a live India Java count on adzuna.in.
- Remotive's 24h delay is a big drawback for a "last 24h" goal. Consider Remotive's RSS or the paid private API, or drop it.
- Himalayas `pubDate` is last-updated, so deduplicate by job id/slug across days to find genuinely new posts. Test `country=IN` and the `sort` values on the live endpoint.
- Jobicy `?get=locations`: check whether an India/APAC slug exists.
- HN Algolia: read the full doc (rate-limit number) and test `tags=comment,story_<id>` with `numericFilters=created_at_i>X` on the monthly "Who is hiring?" thread (author `whoishiring`).
- JSearch: read the RapidAPI/OpenWeb Ninja pricing page directly and look for any statement on the Google for Jobs data source and its legality (Google ToS on scraping).
- Jooble: read https://jooble.org/info/terms and the API request docs (params, `updated` field, India via jooble.in?).
- Careerjet: read the full API docs for the supported locales list and for whether non-website (personal) use is permitted.
- We Work Remotely RSS and Working Nomads: not covered. Check the RSS feed URLs, their date fields, and any terms.

## Looked for, not found

- Adzuna: default rate limits, India support and age-filter param (not on the docs/search page read).
- Jooble: terms, request params, response date field, rate limits, pricing, India support (the about page lacks them).
- JSearch: primary-source pricing page and data-source provenance (RapidAPI page rendered empty; only vendor blog and third-party docs found).
- HN Algolia: rate-limit number, key requirement, terms (page rendered as a topic list only).
- Careerjet: rate limits, cost, locale list.
- Arbeitnow: terms, rate limits, date field name.
- No live India Java role counts were retrieved for any source.
- Recruiter contact/apply email: no confirmed email field in any API read; all apply links route through the source site.
