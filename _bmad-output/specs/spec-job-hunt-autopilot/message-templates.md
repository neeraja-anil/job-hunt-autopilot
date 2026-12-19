# Message Templates

These are the base drafts for CAP-5 (application email) and CAP-6 (referral messages). For each posting, Claude fills in the `{placeholders}` and writes the match points from that posting's CAP-2 insights. The user reviews every draft before it goes out.

The texts below are the fictional examples shipped in `config/templates/*.example.txt` (candidate Asha Menon, a backend engineer at "Example Tech", Kochi). Each user copies them to `config/templates/*.txt` (git-ignored) and rewrites them in their own words; the app reads only those copies.

## Drafting rules

- Use only facts that appear in the resume or the candidate profile (`config/candidate-profile.example.yaml`; your copy at `config/candidate-profile.yaml`). Never invent skills, numbers or titles.
- Each match point connects a requirement from the posting to one resume fact. Use two match points at most.
- No buzzwords, no flattery, no "I'm passionate about". Keep it short enough to read on a phone.
- Mention availability every time (the profile's `availability`, such as "can join immediately"). Never mention salary in a first message.

## 1. Application email (to hiring contact)

**Subject:** `{role_title} at {company}: Java/Spring Boot engineer, 3+ yrs, {availability}`

```
Hi {first_name},

I came across the {role_title} opening at {company}{posted_on_source} and wanted to reach out to you directly. I'm a backend engineer at Example Tech with 3+ years building and running Java/Spring Boot services in production.

Why I think I'm a fit:
- {match_point_1}
- {match_point_2}

My resume is attached. I'm based in {base_city}, {location_line}, and {availability}. Would you be open to a short call this week?

Thanks,
Asha Menon
{signature}
```

Example match points, taken only from the resume:
- *"You need Kafka-based microservices experience: I build payment services that handle high daily volumes through REST APIs and Apache Kafka."*
- *"You mention integration-heavy work: I built a reusable integration layer that made onboarding a new partner a configuration change."*

`{location_line}`: "open to remote work" / "happy to work hybrid from {city}" / "open to relocating to {city}".

`{base_city}` and `{availability}`: the profile's `locations.base_city` (as it spells it) and `availability` phrase, filled by code, so the example suits a candidate in any city. A template may say both literally instead; either way the body must say the `availability` phrase. These two are for the application email only, not the referral note or message.

## 2. Referral connection note (LinkedIn, user sends)

Must stay under 200 characters after placeholders are filled. The base text is 184.

```
Hi {first_name}, I'm a Java/Spring Boot engineer (3+ yrs, fintech payments) applying for {role_title} at {company}. Would you be open to referring me? Happy to share my resume. Thanks!
```

## 3. Referral message (after they connect)

```
Hi {first_name},

Thanks for connecting. I'm applying for the {role_title} role at {company} ({job_url}) and would really appreciate a referral if you think I'm a fit.

Quick background: 3+ years as a backend engineer on Java 17, Spring Boot, Kafka and PostgreSQL, building payment services at Example Tech, plus React/TypeScript frontends. {match_point_1}

I can send my resume and anything else that helps. Job ID: {job_id}. No worries at all if it isn't possible.

Thanks,
Asha
```
