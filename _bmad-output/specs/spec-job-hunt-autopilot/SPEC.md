---
id: SPEC-job-hunt-autopilot
companions:
  - application-record.md
  - candidate-profile.md
  - message-templates.md
  - ../../planning-artifacts/research/technical-job-sources-automated-collection-2026-11-03/research.md
  - ../../planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md
sources: []
---

> **Canonical contract.** This SPEC and the files in `companions:` are the complete, preservation-validated contract for what to build, test, and validate. Source documents listed in frontmatter are for traceability — consult them only if you need narrative rationale or prose color this contract intentionally omits.

# Job Hunt Autopilot

## Why

Pain to solve. The user is applying for Java backend and full-stack roles. Applying to each posting by hand takes too long, and LinkedIn postings collect 1000+ applicants. Three things help a candidate stand out from that pile: applying within 24 hours of posting, emailing the hiring party directly, and getting a referral. The system does the daily searching and drafting, and keeps a record of every application. It is also the user's "AI Job Aggregator" portfolio project, so it has to deliver the features that resume entry describes.

## Capabilities

- **CAP-1**
  - **intent:** The system collects postings from the last 24 hours from the automated sources listed under Constraints, converts them to one common format, and merges duplicates. For LinkedIn, Naukri and Indeed, it gives the user a daily checklist of search links, already filtered to the last 24 hours and to the search terms, work modes and locations in `candidate-profile.md`.
  - **success:** A run produces collected postings that all share the same fields (source, URL, company, title, work mode, location, publish time), with a posting found on two sources appearing once. The checklist has working LinkedIn, Naukri and Indeed links, and the user's "opened" ticks are kept for the day. The system makes no automated requests to LinkedIn, Naukri or Indeed.
- **CAP-2**
  - **intent:** The system scores each posting against the user's profile and drops the ones that don't qualify. Postings with a full description get a full score and written insights. Postings without one (such as alert-email postings) get a preliminary score from the title, company and location.
  - **success:** On a fixed set of example postings, every posting gets a score from 0 to 100. Java backend and full-stack roles clear the threshold (full 60, preliminary 40), and unrelated roles are dropped.
- **CAP-3**
  - **intent:** The system runs every day in the early morning without anyone starting it, so postings, contacts and drafts are ready before postings get crowded.
  - **success:** For 5 days in a row, with the laptop awake, the scheduled run finishes by 07:00 IST (08:00 IST at the latest) with no manual action.
- **CAP-4**
  - **intent:** The system automatically picks up any recruiter email or phone in the posting text, or on the source's posting page (e.g. the HR email and phone on Infopark detail pages). For each posting it also provides links to the company's LinkedIn People section, filtered to recruiters and hiring managers. The user picks the contact there and enters whatever contact details are visible.
  - **success:** A posting whose text or source page contains an email or phone has it recorded as the contact with no user action. Every other kept posting has its People-section links, plus either a contact the user entered (name, role, profile link, email and/or phone) or an explicit "not found".
- **CAP-5**
  - **intent:** For each fully scored posting, the system drafts an application email from `message-templates.md`. The user sends it from Gmail through a pre-filled compose link, choosing which resume version to attach.
  - **success:** Every fully scored posting with a contact email has a draft the user can edit. Clicking "Open in Gmail" opens a compose window with the recipient, subject and body filled in, and records the application as Applied, with the time and the chosen resume version. Clicking twice creates no duplicate. The app never sends anything itself.
- **CAP-6**
  - **intent:** The system provides LinkedIn search links for employees at the hiring company who could refer the user. When the user picks a person, the system drafts a referral connection note and a follow-up message from `message-templates.md`.
  - **success:** Each posting lists the referral candidates the user picked (name, role, profile link), each with a ready-to-send note of 200 characters or fewer and a follow-up message.
- **CAP-7**
  - **intent:** The user can track every application and its history, with the fields in `application-record.md`, in a web interface with search and filtering.
  - **success:** The user can search applications by text and filter them by status, company, work mode, referral state, "has contact email" and "got reply". Each application shows its history of status changes.
- **CAP-8**
  - **intent:** The user can open the exact resume version recorded for any application.
  - **success:** From any application record, the resume version chosen at send time opens, byte-identical to the stored file.
- **CAP-9**
  - **intent:** The user can see which applications got a reply and what each one's current status is.
  - **success:** When the user marks an application as replied (date, who replied), its status updates and the "got reply" view lists it. Applications with no progress for 21 days move to "No response" on their own.
- **CAP-11**
  - **intent:** The user can add a posting found through the LinkedIn or Naukri links, or paste the full description of a preliminary posting. Either one is processed right away.
  - **success:** A posting added by URL or pasted text, or a preliminary posting given its description, is converted to the common format, fully scored, given contact and referral links, and given an email draft. This happens within minutes, not at the next morning run.
- **CAP-12**
  - **intent:** The user keeps a watch list of companies whose public job boards (Greenhouse, Lever, Ashby, Workable) are checked on every run. A company from a pasted posting or an alert email joins automatically when its apply link is on one of those boards. A board guessed from the company name needs the user's confirmation.
  - **success:** The user can add and remove watch-list companies. After a posting arrives whose apply link is on a company's Greenhouse board, that company is on the watch list, and the next run collects its new postings.
- **CAP-14**
  - **intent:** The system reads job-alert emails (from LinkedIn, Indeed, Naukri and similar) in the user's inbox and adds their postings to the same pipeline.
  - **success:** A job-alert email received before the morning run puts its postings in that run's results, each credited to the originating site, preliminary-scored, and fully scored once a description is pasted or the watch list fetches it.
- **CAP-15**
  - **intent:** The user can add and remove application records by hand, including applications made outside the system.
  - **success:** The user can add an application with company, role, link and status, which then appears in the tracker like any other. A removed application disappears from every view.
- **CAP-16**
  - **intent:** The user moves around the app through a grouped left sidebar with live counts, and opens it to a summary of the day above today's jobs.
  - **success:** The sidebar groups JOBS (Today, Last 7 days, Below threshold, Dismissed, All jobs, Search links), APPLICATIONS (Tracker, Got reply) and TOOLS (Resumes, ATS scanner, Watch list, Run health), plus an Add job button, and each count matches its view. Today starts with a strip showing new jobs today, replies waiting, the last Run's status and checklist progress, each linking to its page.
- **CAP-17**
  - **intent:** Each posting card shows how strong a match it is at a glance and lets the user act on it without opening the detail page.
  - **success:** Every card shows its score as a coloured badge (strong, borderline or below; preliminary scores marked) and offers Open job, Track and Dismiss. Track marks the posting Applied in one click and offers Undo for a few seconds. A location equal to the work mode is shown once.
- **CAP-18**
  - **intent:** The user sees how well a resume version matches a job description, as an ATS reads it, and which important keywords the resume is missing.
  - **success:** For a posting with a full description, picking a resume version shows a 0–100 weighted match over the known keywords that description mentions, found in the resume PDF's extracted text, with the missing ones listed by weight. The ATS scanner page does the same for any pasted description and adds the format checks. The same inputs always give the same result, with no API key.
- **CAP-19**
  - **intent:** The user can reach every posting the app has stored, whatever its stage, and see where a Run's counts came from.
  - **success:** A Jobs → All jobs view lists every stored posting with text search and filters by source and stage (qualified, below threshold, too old, dismissed, applied), each opening its detail page. Each source row on the Run health page opens All jobs filtered to that source's postings from that Run.

- **CAP-20**
  - **intent:** The user sees which skills a job asks for that the resume does not show, including skills the user never listed in the profile.
  - **success:** Beside the ATS match (posting detail and ATS scanner), a list of skills from a built-in tech-skill dictionary that the description names and the chosen resume lacks, excluding terms already in the profile's ATS vocabulary (those stay in the missing-keywords list). The ATS score is unchanged. The same inputs always give the same result, with no API key.
- **CAP-21**
  - **intent:** For a chosen job and resume version, the user gets honest suggestions for tailoring the resume by hand.
  - **success:** A Tailor section groups the job's missing skills (CAP-18 keywords and CAP-20 skills) into "add — your profile backs it", naming the profile fact that mentions it and where to put it (Skills, summary or that experience), and "real gaps — learn or leave out", which are never suggested for the resume; it also lists the matched keywords the job weights most as ones to lead with in the summary. No resume file is generated and no API key is needed.

Retired: CAP-10 (bookmarks) and CAP-13 (tailored resumes). These IDs are never reused.

## Constraints

- **Automated sources:** Infopark Kochi, the watch-listed Greenhouse/Lever/Ashby/Workable boards, Himalayas and Jobicy. Adzuna is added only if it supports India.
- **Assisted only:** LinkedIn, Naukri, Indeed, Wellfound, Cutshort, Instahyre, Foundit, Hirist and Technopark. The reasons are in the adopted `research.md`.
- **No automated access to assisted-only sites:** no scraping, no logged-in bots, no automated messages. The app never holds a LinkedIn login.
- **No sending from the app.** The user sends every application from Gmail.
- **Mailbox:** access is read-only and limited to job-alert emails in the user's job-application Gmail. Alerts arriving at another personal account are auto-forwarded there.
- **Outreach channels:** LinkedIn (sent by the user) and email when an address is available. Phone numbers are stored but never used for outreach.
- **Locations:** remote roles in any country, hybrid or onsite roles in Kochi, Bangalore, or elsewhere in Kerala.
- **Pay floor:** drop a posting only when its stated maximum pay is below 6 LPA.
- **24-hour window:** only postings from the last 24h qualify. It is measured from whichever is earlier, the source's publish date or the time the system first saw the posting. For sources whose date means "last updated", only the first-seen time counts.
- **Source credit:** every posting shows its source credit and a link back to the source, as source terms require.
- **Resumes:** a resume file linked to an application never changes. Editing a resume creates a new version.
- **Stack:** Java/Spring Boot, React + TypeScript, PostgreSQL. Versions and structure are in the adopted architecture spine.
- **Claude is optional (no paid key):** without `ANTHROPIC_API_KEY`, a free keyword scorer gives the 0–100 score, simple insights and the same qualify-or-drop decision, and drafts fill the templates with profile facts chosen by matching. With a key, Claude Haiku scores and Claude Opus tailors drafts and referral messages.
- **Contact retention (DPDP):** a recruiter's or referrer's details are purged 90 days after the last activity on their posting or application.
- **List screens put the list first:** text search and status chips stay visible; every other filter is collapsed.
- **Hash routes and deep links keep working** through any UI redesign.
- **ATS scoring is deterministic and needs no API key:** whole-term, case-insensitive matching (aliases included) on the resume PDF's extracted text, as the resume-pipeline lens does. Pass mark 80%. The keyword vocabulary (term, aliases, weight 3 must-have / 2 strong / 1 nice) lives in `candidate-profile.yaml`, copied once from resume-pipeline's `target.json` (base list plus the backend and full-stack lists).
- **ATS work never edits the resume.** A missing keyword is shown with the note to add it only where the skill is real.
- **Frontend changes ship with component tests** (Vitest + Testing Library, set up in story 17).
- **Hosting:** the app runs on the user's laptop with Docker Compose, reachable only from that machine.

## Non-goals

- Serving other job seekers. This is a single-user tool.
- Applying to roles that don't match the profile.
- Filling in company or portal application forms. The system only stores the apply link.
- Generating tailored resume files, and bookmarks (CAP-13 and CAP-10 are retired). Tailoring is suggestions only (CAP-21); the user edits the resume.
- Dark mode, in the current UI round.
- Editing the resume inside the app.
- A browser extension for capturing postings in v1. Pasting (CAP-11) and alert emails (CAP-14) cover it.
- Phone, WhatsApp or SMS outreach.

## Success signal

- On a weekday morning, the user opens the app to that day's qualifying postings (all under 24h old) and a checklist of LinkedIn and Naukri search links.
- Postings the user pastes from those links are processed within minutes.
- Each fully scored posting with a contact has an email draft ready to open in Gmail, with referral drafts for any people the user picked.
- Every application sent, plus any added by hand, sits in the tracker with its resume version and status history. Replies show up in the "got reply" view.
- Every view is one click away in the sidebar, and the day's state (new jobs, replies, last Run, checklist) is visible on Today without scrolling.

## Assumptions

- Single user, personal use (the input says "my profile" and "my resume").
- Referral messages are drafts only. The user sends them by hand.
- At most one open application per posting. Reposts on other sources merge into the original posting.
- Target seniority is SDE I/II, with an experience band of 2–6 years, based on the 3+ years on the resume.
- Timezone is IST, based on the Kochi location on the resume.
- Postings with no stated pay are kept and scored as normal.
- Drafts state only facts from the resume and `candidate-profile.md`.
- The user's job-application Gmail is where alerts are read and every application is sent from.
- Settings such as thresholds change by editing `candidate-profile.yaml` and restarting.
- The CAP-3 timing holds when the laptop is awake between 05:30 and 08:00 IST. Otherwise the run starts as soon as it wakes.
- Sidebar counts: Today = qualifying postings today, Last 7 days = qualifying in 7 days, Tracker = open applications, Got reply = replied applications. Other items show no count.
- Score badge bands: strong = threshold +20 or more, borderline = threshold to +19, below = under the threshold (full 60, preliminary 40).
- A job's relevant keywords are the vocabulary terms whose term or an alias its description mentions. Score = weight found in the resume ÷ weight the job mentions. A description naming no known keyword shows "no known keywords", not 0%.
- ATS vocabulary = the union of the base and variant lists, one entry per term with its highest weight and all aliases.
- A scan defaults to the latest uploaded resume version; any version can be picked.
- ATS format checks are resume-pipeline's five: standard section headings, a target title in the header, email, phone, and a target city in the header. The headings check is looser than the lens (user, 2026-11-23): each of Summary, Skills, Experience and Education passes on any common heading for it, in any case, alone on its line (story 19b).
- A skill counts as backed when a profile `facts` entry mentions its term or an alias, by the same whole-term matching as the ATS scan.
- The built-in skill dictionary is a curated, versioned list of common software skills (languages, frameworks, databases, cloud, tools) with aliases, shipped in the code; profile vocabulary entries win over dictionary entries for the same term.
- No UI component library: styling stays plain CSS, laptop width first, with the sidebar collapsing to a top menu below 768px.

## Open Questions

None.
