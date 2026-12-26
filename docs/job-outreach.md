# Apply Jobs and outreach

Lumio turns a confirmed resume into a matching profile, ranks jobs against it, finds a published hiring contact
for each job, writes a grounded email in a style the candidate picks, and sends it from the candidate's own Gmail
when they click Send. Credits meter the drafting.

This document grows with each phase. It records how the feature works, what it stores and why, and the decisions
behind it.

| Phase | Scope | Status |
| --- | --- | --- |
| 1 | Matching profile, credit ledger | Built |
| 2 | Enrichment stored per job, title aliases, scoring `match-v3`, precomputed matches, Apply Jobs page | Built |
| 3 | Published contacts only, suppression list, recipient opt-out page | Built |
| 4 | Batch drafting with styles, grounding, live progress, credit commit on ready | Built |
| 5 | Gmail connection (`gmail.send` only), throttled send queue | Built |
| 6 | More job sources and board search, employer logos and Wikidata facts, an address-finder interface (no provider), the Outreach operations panel, a load smoke check | Built |

## Founder decisions

- **Contacts are published only.** Lumio uses only addresses an employer publishes itself (in the job post or on its
  own site) and addresses checked by the Lumio team. No pattern guessing, SMTP probing or search-API name hunting.
  The UI never calls an address "verified".
- **Sending is Gmail, send-only.** The `gmail.send` scope only, every send is an explicit click, and sending is
  throttled. Any read scope needs the founder's approval first.
- **No scrapers** for LinkedIn, Naukri, Indeed or Glassdoor.
- **Our own names, copy and design** throughout; nothing is copied from another product.

## Matching profile (phase 1)

`profile/api/MatchProfileService` builds the profile that matching and outreach read. It uses only facts the
candidate confirmed in resume review (`candidate_profiles.verified_resume_facts`) plus the onboarding profile. Unconfirmed
parser output is never used.

Derived on every read, so a new confirmation shows at once:

- **Years of experience** (`profile/domain/ExperienceCalculator`): dated roles are merged so overlapping roles count once.
  - Accepted dates: `YYYY-MM`, `Mon YYYY` or `Month YYYY`, `YYYY`, and `Present` (or "current", "till date").
  - Both end months count, so Jan–Dec is 12 months.
  - Year-only dates undercount rather than overcount: 2021–2023 is 24 months.
  - Internships (by employment type or title) are counted separately and never added to the total.
  - Roles without usable dates are reported as undated and left out. If every role is undated, the total is "not known", not zero.
- **Months per skill:** from each dated role's technologies, keyed by `SkillCatalog` names.
- **Seniority** (`profile/domain/Seniority`), by months outside internships:
  - under 12: Student if graduation is in the future, otherwise Entry
  - under 36: Junior
  - under 72: Mid
  - 72 and over: Senior
- **Achievements** (`profile/domain/AchievementExtractor`):
  - Every listed achievement and every accomplishment in a role is kept. A responsibility or project line is kept only if it states a measurable result: %, ×, ₹/$/lakh/crore/LPA, counts with units, top N, ranks, AIR.
  - Measurable lines come first. At most 20 are kept.
  - Each has a stable 12-character id, so the candidate can hide it.

Stored, in `candidate_profiles.match_overrides`: only the candidate's changes. These are:
- skills added and removed
- years, when they differ from the resume
- level, when it differs from the suggestion
- hidden achievement ids and added achievements

Target titles, locations and work modes are profile columns, and onboarding edits the same values. A save publishes
`common/events/CandidateFactsChanged`. Phase 2 uses it to recompute that candidate's matches.

`CandidateJobsService` scores job cards with `MatchProfileService.candidateFacts`. `CandidateFacts` carries
experience months, months per skill, seniority and preferred locations, which the `match-v3` scorer reads.

`common/skills/SkillCatalog` grew from 58 to 161 skills (plus aliases). The additions cover data, analytics, ML, DevOps, testing, mobile, design, product and fields common in Indian listings. Short words that are also ordinary English (Spark, Snowflake, Helm, Tally, Unity, Looker, Bootstrap) match only with their exact capitalisation. Job analysis moved to `job-analysis-v3`, so stored requirements are re-indexed on the next backfill.

UI: `/resume` → "Your matching profile" (`components/profile/match-profile-editor.tsx`), shown once the resume is confirmed.

## Apply Jobs (phase 2)

### Each listing is analysed once

`JobRequirementsIndexer` stores the full analysis on the job row and reuses it for every candidate:

- `jobs.analysis` (jsonb) and `analysis_hash`: SHA-256 of the analyser version, title, location, work mode, employment
  type and description. A sync that brings the same text skips the analysis and leaves `analyzed_at` alone.
- `analyzed_at` moves only when the analysis changes. Incremental match refreshes read it.
- Filter columns: `max_experience_years`, `seniority` (`INTERN`, `ENTRY`, `JUNIOR`, `MID`, `SENIOR`, from
  `jobs/domain/JobLevel`) and `role_family`.
- `JobLevel` reads the title's level first, then employment type (internship), then the years asked (from the
  description or, when it states none, the title: "Exp: 5-8 yrs"). "Sr" and "Jr" count, as do numbered levels: II or 2
  is mid, III or higher is senior. Titles that lead people or a function (head, director, chief, VP, team leader,
  engineering or general manager, area to national manager, solutions or software architect) count as senior; "Executive Assistant to Director",
  "Lead Generation Executive" and "Staff Nurse" don't. "Manager" is not a level. With nothing to go on, the level is
  left empty.
- Rows without a stored analysis are filled in by the existing backfill.

### Title aliases

`common/matching/TitleAliases` lets "SDE-2", "Software Development Engineer II", "Backend Developer" and "Software
Engineer" meet:

- Levels (SDE-1, II, Senior, Intern) and generic words (engineer, specialist, executive) are set aside.
- Common short forms are expanded: SDE/SWE/MTS → software engineer, SRE → DevOps, SDET → QA, UI/UX → design, ML/AI.
- Titles typed as one word are split ("SoftwareEngineer"), and "SW", "S/W" and "SFW" read as software. In a
  candidate's own titles only, one slip in a common role word is corrected ("Software Enginer"); listings are compared
  as the employer wrote them. Before 2026-12-18 such a title matched nothing and Matches was empty without saying why.
- A title no family fits is returned in `status.unknownTitles`, and an empty Matches page names it and links to the
  matching profile. The title field suggests common titles while typing.
- Each title gets a family: software, backend, frontend, full stack, mobile, data analyst, data science, data
  engineering, QA, DevOps, security, embedded, design, product, marketing, sales, HR, finance, operations or support.
- "Platform", "cloud" and "infrastructure" mean DevOps except for an analyst, manager or director, and "frontend" or
  "backend" in a loan collections title is a collection stage, not engineering.
- Related families score partly, for example backend ↔ full stack, data science ↔ data engineering, marketing ↔ sales.

Fit is the better of word coverage and family: 0.8 for the same family, 0.6 for a related one. A listing whose family
is known and unrelated to every target title is **off target**: it gets no label and stays out of Matches. Since
`match-v4` (2026-12-17), an unrelated family is off target even when it shares a word with the target, unless it also
names the target's role (its last word): "Business Development Executive – Software Sales" is off target for
"Software Engineer", "Marketing Analyst" stays in range for "Data Analyst". It earns nothing for the shared word.
Changing these rules needs a new `JobDescriptionAnalysisService.VERSION` so stored families are rebuilt.

### Scoring `match-v4`

`match-v4` is `match-v3` with one change: when the candidate has target titles, only a **strong or partial** title
fit earns a label. A weak one (a title whose kind of work the rules can't tell, sharing too little with every target,
such as "Graduate Trainee" or "Sales Engineer" for "Software Engineer") stays out of Matches, so skills alone never
bring an unrelated role in. Without target titles, titles aren't compared and skills decide as before.

`matching/domain/CompatibilityScorer` keeps the explainable breakdown and the rule that missing information is left
out (its weight is spread over what is known), not counted against the candidate.

| Dimension | Weight | How |
| --- | --- | --- |
| Skills | 35 | Required skills count 1, preferred and mentioned 0.5. Listed skills outside the catalog are matched as words in the listing |
| Experience | 20 | Meeting the minimum is full marks (0.6 if far above the maximum). Below it, the gap counts against `max(2, minimum)` years |
| Job title | 25 | Title aliases, above |
| Education | 10 | The listing's degree requirement, when it states one |
| Location and work mode | 7 | Preferred locations (with city aliases such as Bengaluru/Bangalore), remote counts as a match |
| Other preferences | 3 | Employment type |

The score is shown only when skills or title can be compared. Each card also carries three signals:

- **Title:** strong, partial, weak or off target, naming the closest target title.
- **Experience:** meets, above, close (within a year), below, or not stated, e.g. "Asks for 2–4 years; you have 3
  years."
- **Skills:** "X of Y skills the listing names", with matched and missing skills.

Labels (`lumio.matching.labels.*`): **Strong** ≥ 75, **Good** ≥ 55, **Fair** ≥ 35. Below Fair, off target or a weak
title fit, a listing has no label and appears only in Search, Saved or Hidden.

Eligibility stays separate. With a known number of years, the experience rule now passes when they meet the minimum,
is unknown within a year of it, and fails otherwise. A failed rule shows as a note on the card and never changes the
score.

### Precomputed matches

Matches are scored ahead of time and read from `job_matches`, so the page doesn't score thousands of listings per
request.

- **Full refresh** of one candidate: when their facts, the scorer version or the weights and labels change, or once a
  day. A matching profile save enqueues it at once (`CandidateFactsChanged`).
- **Incremental refresh:** listings analysed since the last refresh are scored and labelled ones upserted;
  listings that dropped below Fair are removed. After a sync the window reaches 10 minutes further back, so a listing
  committed late is not missed.
- **After each sync** that created or updated listings, one fan-out task (coalesced over 30 seconds) enqueues a
  refresh for every candidate active in the last 30 days.
- Opening the page waits for scoring only when there is no list yet, or the facts or scorer changed. When listings were
  merely added, the stored list is shown at once and refreshed in the background (`MatchRefreshService.readyToShow`);
  `status.updating` tells the page to read it again quietly.
- **Search all jobs** keeps each candidate's scores in memory (`SearchScores`, `LUMIO_MATCH_SEARCH_CACHE_CANDIDATES`
  candidates), so only the first search scores every listing; later ones score what is new.
- Only labelled matches are stored, at most 2,000 per candidate (lowest scores pruned). Closed, expired and
  unconfirmed listings are filtered when the list is read.
- A per-candidate advisory lock means two refreshes never run for the same person at once.

### Background tasks

`common/tasks` is a small queue in Postgres, used for match refreshes, contact searches, drafting and sending:

- `background_tasks` holds one waiting task per (kind, key); enqueueing the same key again is a no-op.
- Workers claim due tasks with `FOR UPDATE SKIP LOCKED`, and never run two tasks with the same key at once.
- A task queued in this process starts as soon as its transaction commits (`TaskQueued`), and a finished task makes
  room for the next of its kind at once. The poll is for delayed tasks, retries and tasks queued by other processes.
- Kinds someone is waiting for on a page (`TaskHandler.interactive()`, drafting today) have threads of their own, so
  slow background work never holds them up. Each kind still runs at most `concurrency()` tasks at a time.
- Done tasks are deleted. A failure retries after 30 s × 2ⁿ (at most an hour); after the last attempt the task is
  kept as `FAILED` for 30 days. Only the exception's class name is stored, never its message.
- A worker that dies loses its lease, and the task runs again.
- A module adds work by implementing `TaskHandler` (kind, concurrency, lease); `common` never imports a module.

### Fresher-friendly by default

A failed experience rule never hides a listing or changes its score, so senior roles with the right title and skills
rank high for a student. Matches therefore starts on **fresher-friendly** listings for a student or fresher: not mid or
senior level, and asking for at most one year (`JobMatchRepository.FRESHER_FRIENDLY`). A listing that states neither a
level nor years stays in, and so does one the candidate added privately.

- A fresher is `CandidateFacts.fresher()`: level Student or Entry. Without dated roles on the CV the level is only a
  guess, so an onboarding answer of early career or above counts first. Everyone else sees every level.
- It is a view, not a rule: scores, labels, eligibility and the stored matches are unchanged. `level=ANY` shows every
  level, `level=FRESHER` asks for the same view explicitly, and any single level works as before.
- It is never silent. `status.defaultLevel` says which view is used when no level is chosen, `status.aboveLevel` counts
  the matches left out, and the page shows both with a button to see every level.
- Saved and Hidden are not narrowed by it, only by a level the candidate picks. A card there with `aboveLevel` is one
  Matches is leaving out.
- The dashboard's best matches and "apply to your top matches" read the same list, and the contact search run ahead of
  time takes fresher-friendly listings first. `/jobs/search` still shows every listing.

### API

`GET /api/v1/matches` with `tab` (`MATCHES`, `SAVED`, `HIDDEN`), filters `role`, `location`, `workMode`, `posted`
(1, 7 or 30 days), `level` and `withEmail`, and `sort` (`BEST` or `RECENT`, Matches only). Pages use keyset cursors
(`cursor`, `limit` up to 50). The response carries tab counts under the current filters and a `status` saying whether
the candidate has skills and target titles and which levels Matches is showing, so the page can explain a short or
empty list.

Each card's `hasContact` says whether the employer has an address the contact search would use: published in a
listing or on its own site, or checked by the Lumio team, and not opted out. The rule lives in the contacts module's
`company_contact_presence` view; an address from another candidate's private listing never counts. `withEmail=true`
keeps only those listings.

Saved and Hidden are scored when read, so they include closed listings and those below Fair, most recently saved or
hidden first. Saving a
hidden listing unhides it; hiding a saved one removes it from Saved.

Also: `POST /matches/refresh`, `PUT`/`DELETE /matches/{jobId}/hidden`, `POST /matches/saved` (up to 50 ids), and
`GET`/`PUT /profile/me/checklist` for the getting-started checklist.

### UI

- `/jobs` is **Apply Jobs** (`components/matches/`): Matches, Saved and Hidden tabs (`?tab=saved`), filters, infinite
  scroll, and cards with a match percentage and label, the three signals, skill chips (matched first, then "+N more"),
  source and freshness, Save, Hide (with undo) and Apply on the employer's page.
- **Draft email** sits beside Apply on cards whose listing is open and whose employer has an address (`hasContact`).
  It opens the style picker, queues that one email and goes to `/outreach?draft=<id>`, where the email is scrolled to,
  outlined and written live. A job that already has an email shows **Open email** instead (from
  `GET /outreach/drafted-jobs`); a failed one can be drafted again. Every match stays listed; the **Hiring email**
  filter ("Has a hiring email") keeps only those with an address. Lumio looks for addresses for the best matches in
  the background (see "Searching ahead of time").
- **Get started** checklist: confirm your CV, connect Gmail (links to Settings; done once connected, and shown as not
  switched on while sending is off) and write your first three outreach drafts. It can be hidden; the choice is kept
  on the account.
- The full search moved to `/jobs/search`. `/jobs/saved` redirects to the Saved tab.

## Published contacts (phase 3)

The `contacts` module finds an address a candidate could write to about one listing. It uses only addresses the
employer published for hiring, plus records the Lumio team checked. It never guesses (no `first.last@` patterns), never
probes mail servers, and never searches for people by name. It never reads LinkedIn, Naukri, Indeed, Glassdoor or any
job board page.

### Where addresses come from

| Source | What is read | Left out |
| --- | --- | --- |
| The job post (`JobPostContactExtractor`) | Addresses in the listing text and a `mailto:` apply link. Spelled-out addresses ("careers [at] acme [dot] com") are read here, because the posting asks applicants to use them | Addresses for other purposes (privacy, accommodations, fraud warnings, no-reply) and placeholders |
| The employer's own site (`SiteContactExtractor`, `SiteWalk`) | `mailto:` links, addresses in the visible text and `contactPoint` in structured data. The home page first, then the contact, careers, about and team pages it links to (or `/contact` and `/careers`), at most `LUMIO_CONTACTS_SITE_PAGES` pages | Spelled-out addresses (on a website they ask not to be collected); addresses hidden from automated readers (counted, never decoded); links to job boards |
| The Lumio team | `public_hiring_contacts` records with an evidence URL, mirrored into `company_contacts` | |

Site pages are fetched by `jobs/api/PublicPageReader`, which wraps `WebPageFetcher`: robots.txt, address checks
(no private networks) and request spacing apply.

The words around an address set its type (`AddressContext`): **recruiter** (talent, HR, recruiting), **hiring
manager**, **employee** (a person with no hiring context), **hiring inbox** (careers@, jobs@, hr@, talent@) or
**general inbox** (info@, contact@). A name is kept only when it sits right next to the address ("Asha Rao, Talent
Partner, at asha@…").

### The employer's domain

`CompanyDomains.infer` works the domain out from what is already known, best evidence first:

1. set by an operator in Admin (never overwritten)
2. the website on the employer's source record
3. its careers-page source
4. the most common host of its public apply and listing links
5. the most common domain of addresses in its public postings

Steps 4 and 5 count only when the domain carries the employer's name, so an agency's or job board's domain is never
taken for the employer's. About 70 job boards, applicant tracking systems, shorteners and form builders are excluded,
as are free and disposable mail domains. The domain and how it was learned are stored on `companies` (`domain`,
`domain_source`).

### The search, step by step

`ContactDiscoveryService.discover(jobId)` runs in one transaction under an advisory lock per employer, so two
listings from the same employer never read its site at the same time. Each run records its steps:

1. **Domain:** as above.
2. **Already known:** contacts stored for the employer, and operator records mirrored in.
3. **The listing:** its text and apply link. Addresses found earlier in this listing but gone now are removed.
4. **Employer's site:** skipped when a hiring inbox or a named recruiter or hiring manager is already known, when the
   domain is unknown, or when the site was read recently:
   - 90 days after it gave an address (`LUMIO_CONTACTS_SITE_FRESH_DAYS`)
   - 30 days after it gave none or blocked reading (`LUMIO_CONTACTS_SITE_EMPTY_DAYS`)
   - 1 day after it failed

   Otherwise the site is read and the result stored in `contact_site_checks`.
5. **Checks:**
   - Syntax.
   - Whether the mail domain receives mail (`DnsMailDomainChecker`: MX, or an address record without MX; a null MX
     means no). Cached for 7 days in `email_domains`.
   - Disposable domains, which are dropped.
   - Suppressed addresses, which are dropped.
   - Flags: personal mailbox (gmail.com and the like), different domain from the employer, mail server not checked.
6. **Suggestion:** best first:
   1. an address from this listing (unless it is a general inbox)
   2. an operator-checked record, or a recruiter or hiring manager
   3. a hiring inbox
   4. an employee
   5. a general inbox

   Ties go to confidence, then a name.

The outcome is **found** (a person or hiring address), **an inbox only**, or **needs the candidate** (nothing
published: the draft waits under "Needs you" for the candidate to add an address they found themselves).

Confidence is an estimate from the source and type, lowered for each flag. It is shown as a percentage, never as
"verified". Badges: **Published by employer** (with the link to where), **Checked by Lumio team**, and **Generic
inbox**.

Drafting runs the search as the first step of each draft's `OUTREACH_DRAFT` task (see below); the per-employer site
cache means listings at the same employer share one site read. Operators run it from Admin.

### Searching ahead of time

Apply Jobs offers Draft email only where an address is known, so the same search also runs before anyone drafts.
When a candidate's matches are stored or change (`MatchesRefreshed`, published inside the refresh's transaction),
`ContactPrefetchService` queues one `CONTACT_PREFETCH` task per candidate. That task queues a search
(`CONTACT_DISCOVERY`, recorded with trigger `PREFETCH`) for each of the candidate's best open, unhidden matches
(fresher-friendly ones first for a student or fresher),
`LUMIO_CONTACTS_PREFETCH_TOP` of them (default 50, at most 200, 0 turns it off), skipping:

- listings whose employer already has a usable address, and
- listings searched in the last 14 days, whatever started that search.

The rules are the drafting search's: nothing is guessed, sites are read politely and their results cached per
employer, so most candidates add few site reads. Tests turn it off by default (`application-default.yml` under
`src/test/resources`).

Every ten minutes `ContactPrefetchService.searchEmployers` also searches up to `LUMIO_CONTACTS_PREFETCH_EMPLOYERS`
employers with open public listings, whoever they match, so addresses are known before anyone asks. An employer without
an address is searched about once a month, and nothing is added while the queue isn't moving. When an
employer's website isn't known, the search first reads it from the job board page the employer itself runs
(`jobs/api/EmployerBoardPage`, `companies.website_checked_at`). A domain is only kept when it fits the employer's name.

The same search also starts when the style picker opens for listings without a known address
(`POST /api/v1/outreach/prepare`, `ContactPrefetchService.prepare`), since reading a site for the first time is the
slowest part of a draft. Only open listings the candidate may see are searched, with the skips above, and none when ten
or more searches are already waiting. It holds no credit and drafts nothing. The draft still runs its own search:
searches for one employer take turns, so it reuses a read that has finished and waits for one that is under way.

### Listings a candidate added privately

A listing a candidate imported is private to them. Its addresses are stored with `owner_user_id`, so only that
candidate sees them, and they are deleted with the account. A private listing never teaches Lumio the employer's
domain and never makes Lumio read the employer's site.

### Suppression and opt-out

`suppression_list` keeps a SHA-256 of the lower-cased address, never the address, with a reason: opted out, bounced,
complaint or removal. A suppressed address is never returned, never stored again, and can't be entered as an operator
record. Suppressing an address deletes every discovered contact with it.

Ways in:

- **Opt-out link.** `/opt-out?t=…` carries an HMAC-signed token (`o1.<hash>.<signature>`, key
  `LUMIO_OPT_OUT_SECRET`) that names the address's hash, not the address. Confirming suppresses the address for
  every Lumio user. "Also delete what Lumio holds" deletes the operator record as well. Tokens don't expire: an old
  email's link must still work.
- **No link at hand.** The same page takes an address and emails it a link, so only the owner can confirm. The reply
  is the same whether or not Lumio knows the address. At most 3 links per address per day, plus a per-IP limit.
- **Operator removal.** Removing a contact after a candidate's report publishes `ContactAddressRemoved`. The address
  is suppressed with reason removal.
- **One-click unsubscribe.** Every email Lumio sends carries RFC 8058 `List-Unsubscribe` and `List-Unsubscribe-Post`
  headers. A mail provider's unsubscribe button posts to `/api/v1/opt-out/one-click?t=…`, which suppresses the
  address at once (no cookies or CSRF token; the signed token is the proof). Opening that address in a browser
  redirects to the opt-out page.
- **Bounces.** "Mark as bounced" on a sent email stops that candidate's sends to the address. When enough different
  candidates report it (`LUMIO_SEND_BOUNCE_REPORTS_TO_SUPPRESS`, 2), it is suppressed with reason bounced.
- **Complaints:** with send-only access Lumio can't see them; a recipient uses the opt-out link or header.

The page is public, needs no account, sends the CSRF token, is kept out of search engines and sends no referrer.

### Data stored and why

| Data | Why | Kept until |
| --- | --- | --- |
| `company_contacts` | The address, name and role as published, with the source URL, a short quote of the surrounding text, type, confidence and flags | Site contacts: 180 days after last seen. Posting contacts: 90 days after the listing closed. Gone sooner when the listing or site no longer shows it, on opt-out, or on removal |
| `companies.domain`, `domain_source` | Where to look for published addresses | As long as the employer |
| `contact_site_checks` | When the site was last read and what that gave, so it isn't read again too soon | As long as the employer |
| `email_domains` | Whether a mail domain receives mail. Domains only | 30 days |
| `contact_discovery_runs` | Each run's steps, counts and timing for the admin trace and hit rates. No addresses | 90 days |
| `suppression_list` | Hashes of addresses that must never be emailed again | Kept, so the opt-out holds |
| `opt_out_requests` | Hashes of addresses that asked for a link, to limit how often | 1 day |

`ContactMaintenance` purges once a day. Private-listing contacts appear in the candidate's export
(`contactsFromYourListings`) and are deleted with the account. Logs redact addresses, spelled-out addresses and
opt-out tokens (`PiiRedactor`).

### Legal notes (not legal advice)

These notes record design intent. The founder needs legal review before public launch.

- **DPDP Act 2023 (India):** a recruiter's work address that an employer published for hiring is personal data. The
  Act excludes data made public by the person it relates to, or by someone legally obliged to publish it. Whether an
  employer publishing a staff address for hiring falls under that needs legal review.
  Lumio keeps only what the page shows, links to the source, keeps it for a limited time, and offers removal without
  an account.
- **GDPR (if EU recipients are written to):** legitimate interest needs a balancing test. Recipients get the
  right to object (opt-out) and erasure (delete what Lumio holds). Every styled email carries a short Article 14 notice
  in its footer: who is writing, through what, where Lumio found the address, and how to object or have it deleted.
- **CAN-SPAM (US):** these are one-to-one job applications from an individual, but every email still carries a
  working opt-out link honoured across all users at once, well inside the 10-business-day limit.

### Admin

Admin → **Contact finder**: search an employer's public listings, run the search for one, and see each step with its
timing, the suggestion with badges, flags, confidence, the quoted evidence and a link to the source. The employer's
domain can be set or cleared there. **Contact search, last 30 days** shows runs, outcomes, median and 95th-percentile
time, and the hit rate of each step.

API (admin only): `GET /api/v1/contacts/admin/jobs?company=`, `POST /api/v1/contacts/admin/discover {jobId}`,
`GET /api/v1/contacts/admin/stats?days=30`, `PUT`/`DELETE /api/v1/contacts/admin/companies/{id}/domain`.

Public: `GET /api/v1/opt-out?t=`, `POST /api/v1/opt-out {token, deleteData}`, `POST /api/v1/opt-out/request {email}`
(always 202).

### Adding a source of addresses

A new source must give, for each address, a public URL where the employer published it. Add a `ContactSource` value
and a migration that widens the `source` check. Extract into `FoundAddress` in `contacts/domain` with a fixture test,
and call it from `ContactDiscoveryService` between the listing and the site steps. Confirm it with the founder first:
paid finders and search APIs are phase 6 and must keep the published-only rule.

### Demo data

Run the backend with the `seed` profile (`SPRING_PROFILES_ACTIVE=seed`) to add three demo employers on `.example`
domains, with disabled careers-page sources. Their four listings cover each path: one names a recruiter, one gives a
spelled-out inbox, one leaves the address to the employer's site, and one employer has no website. A demo reader
serves the `.example` sites from memory and treats their mail domains as receiving mail. Nothing in the seed reaches
the internet, and every name in it is made up. Never enable the profile in production.

## Drafting (phase 4)

The candidate chooses **Draft email** on a job in Apply Jobs and picks a style. Lumio writes the email in the
background (the API takes up to 20 listings in one request). Each email finds a published address, is written from confirmed
facts only, is checked, and is shown live as it goes. Nothing is sent while drafting: the candidate sends each email
from their Gmail with a click (see Sending), opens it in their own mail app, or copies it.

### Styles

Our own five styles (`outreach/domain/EmailStyle`):

| Style | Shape | Words |
| --- | --- | --- |
| **Gap & proof** | A need the listing names, answered by a result, then more evidence, why the role fits, background | 140–260 |
| **Straight pitch** | Who the candidate is, why to hire them, the skills that fit and where they used them, why the role fits | 140–260 |
| **Field note** | Quotes one sentence the employer wrote about itself, then matching work and why they could help | 140–260 |
| **Three wins** | A short opening, three results as bullets, why they suit the role | 140–260 |
| **Four lines** | Four or five sentences | 60–110 |

Every style except Four lines says why to hire the candidate and why the role fits them. The evidence is their
results, then their own CV lines about each job and project (`OutreachFacts.Place`: name, role, confirmed skills used
there, lines). Results they hid stay out. The fit comes from a duty the listing states (`ListingReader.duties`, quoted as written,
lines naming one of their skills first) and from whether the title is one of their target roles. A quoted duty never
counts as something the candidate can do: `Grounding` doesn't take skills from it. With few facts the email is shorter
instead of padded.

The style chosen last is saved on the profile (`candidate_profiles.outreach_style`), offered first next time and can
be changed in Settings. Field note quotes a sentence from the listing only when it is about the employer ("We…",
"Our…", "At <employer>…") and is not boilerplate (`ListingReader`); otherwise it reads like Straight pitch.

### States

`QUEUED → FINDING_CONTACT → DRAFTING → READY | NEEDS_USER | FAILED`, then `READY → SENDING → SENT`,
`READY → SENT` (marked sent by hand) or `READY → CLOSED` (`outreach/domain/DraftStatus`). A `SENDING` draft goes back
to `READY` when cancelled or handed back, or to `NEEDS_USER` if its address opts out while it waits. The board groups
them: **In progress** (being written, or waiting to send), **Ready**, **Needs you** (no published address, or the work
stopped), **Sent** and **Closed**. A failed draft can be tried again in place. One styled email per listing per
candidate (a partial unique index), not counting follow-ups to it.

### How one draft is written

`DraftBatchService.batch` checks the style, consent, the batch size (`LUMIO_OUTREACH_BATCH_MAX`) and that the CV is
confirmed. Then, for each listing in its own transaction, it holds a credit and queues an `OUTREACH_DRAFT` task.
When credits run out, that listing and the rest are reported as skipped. Listings already drafted or no longer
visible are skipped too.

The task (`process`):

1. Extends the hold and moves to `FINDING_CONTACT`.
2. Reads the facts (`OutreachFactsReader`): the confirmed profile, results with their figures and where they happened, the jobs and projects of the CV,
   and the listing's title, employer, duties and the skills it asks for that the candidate has.
3. Writes the email (`StyledDraftWriter`) and runs the published-contacts search (phase 3). The order depends on who
   writes:
   - **A template** takes milliseconds, so it is written, stored and shown first, while the search runs; reading an
     employer's site for the first time can take many seconds. Only the greeting changes when a person is found.
   - **The model** writes after the search, in `DRAFTING`, and its text streams to the page.
4. A listing that has gone fails with `LISTING_GONE`.
5. With a usable, unsuppressed address: copies the recipient onto the draft, marks it `READY` and spends the
   credit. Without one: `NEEDS_USER`, and the credit is handed back.

A scheduled sweep fails drafts that stopped moving for `LUMIO_OUTREACH_STUCK_MINUTES` with no task left
(`STALLED`), and hands their credit back. The credit ledger's own sweep is the second safety net.

### Writing and checking

- **Without AI** (the default until the founder approves a provider), the style's template writes the email from
  the facts (`StyledTemplates`). It says less rather than invent anything: a sparse profile gets a shorter email.
- **With AI** (provider available, AI enabled, and the candidate's consent for this batch), the model streams the
  email through `AiGateway.stream`. The system prompt and the candidate block come first and stay the same across a
  batch, so providers that cache prompts reuse them; the listing comes last. Cached prompt tokens are recorded in
  `ai_usage.cached_input_tokens`. The recipient is never sent to the model: it writes `[[GREETING]]` and Lumio puts
  in "Hi Priya," or "Hello <employer> team,".
- **The check** (`Grounding`) runs on every email, AI or template. It rejects:
  - placeholders, links, contact details and claimed relationships;
  - a length far outside the style's range, or the wrong number of bullets for Three wins;
  - a figure that isn't in the facts, or that is used away from the result it belongs to;
  - an experience claim other than the confirmed one;
  - a skill the candidate hasn't confirmed;
  - an achievement verb that doesn't match a stated result or role;
  - an organisation name that isn't in the facts.
- A rejected AI email is written once more with the reasons. If that fails too, the template is used and the draft
  says why (`notice`). The model's rejected attempts are recorded as rejected in `ai_usage`.
- A second "list the unsupported claims" model call was **not** built: with the monthly AI quota per candidate
  (default 20), it would halve the emails a candidate can draft. The rules above catch the same classes of claim.

### Footer and the recipient's rights

Every styled email with a recipient shows, below the text, a footer the candidate can't edit. It says the email was
sent through Lumio at the applicant's request, where Lumio found the address (the listing, the employer's site, the
Lumio team, or the applicant), and links to the opt-out page. It is built when the draft is read, so an older draft
always carries a working link. Copy and "Open in mail app" include it.

When an address is opted out, `AddressSuppressed` takes it off every unsent draft: a ready draft goes back to
**Needs you** with a notice. With "also delete what Lumio holds", the copy on sent and closed drafts is removed too.

### Credits

| Event | Credit |
| --- | --- |
| Draft queued | 1 held (`LUMIO_OUTREACH_HOLD_MINUTES`, extended at each step) |
| Draft ready | The hold is spent |
| No published address | The hold is handed back; adding an address later spends 1 (once per draft) |
| Failed, stalled, listing gone, or removed before ready | The hold is handed back |
| Rewrite | Free for the first `LUMIO_OUTREACH_FREE_REWRITES`, then 1 each |
| Edit, change of address, send, mark as sent, close | Free |

### Live progress

`GET /api/v1/outreach/stream` is a server-sent event stream for the signed-in candidate (`OutreachStream`): a
`draft` event whenever a draft changes (sent after the transaction commits), `delta` events with the model's
text as it writes, and `queue` events when the send queue changes. A heartbeat keeps proxies from closing it. The client reconnects on its own and reloads the list
when it does. The stream keeps its connections in memory, so it assumes a single backend instance; more instances
would need Postgres `LISTEN/NOTIFY`.

### API

| Method and path | Does |
| --- | --- |
| `POST /api/v1/outreach/prepare {jobIds}` | Starts the address search for listings about to be drafted (above); `202`, no body |
| `POST /api/v1/outreach/batches {jobIds, style, useAi, consent}` | Queues up to 20 emails; `202` with queued and skipped (`ALREADY_DRAFTED`, `NO_CREDITS`, `UNAVAILABLE`); an `ALREADY_DRAFTED` skip names the existing email in `draftId` |
| `GET /api/v1/outreach/drafted-jobs` | Each listing the candidate has a styled email for: `jobId`, `draftId`, `status` |
| `GET /api/v1/outreach/drafts` | Every draft, styled and older ones |
| `PUT /api/v1/outreach/drafts/{id}` | Saves edits |
| `PUT /api/v1/outreach/drafts/{id}/recipient {email, name}` | Adds or changes the address; refuses bad syntax, no-reply addresses, disposable domains, domains that receive no mail, and suppressed addresses |
| `POST /api/v1/outreach/drafts/{id}/rewrite {style, useAi, consent}` | Writes it again |
| `POST /api/v1/outreach/drafts/{id}/retry` | Queues a failed draft again |
| `PUT /api/v1/outreach/drafts/{id}/cv {attach}` | Whether the candidate's CV goes with an unsent email |
| `POST /api/v1/outreach/drafts/{id}/sent`, `/close` | Marks a ready draft sent (after the candidate sent it themselves) or closes it |
| `POST /api/v1/outreach/drafts/{id}/follow-up` | Writes the next follow-up to a sent email, ready to check; `409` when it is too soon or none may be written |
| `PUT /api/v1/outreach/drafts/{id}/reply {replied}` | The candidate says the employer answered, or takes that back |
| `DELETE /api/v1/outreach/drafts/{id}` | Removes it and its follow-ups, handing back a held credit (not while one of them waits to send) |
| `GET`/`PUT /api/v1/outreach/style` | The styles and the candidate's choice |
| `GET /api/v1/outreach/stream` | Live progress (above) |

The older single-draft endpoints (`POST /outreach/drafts`, `/regenerate`) still write cover letters, referral
requests, LinkedIn notes and follow-ups.

### Referral requests

A referral request asks someone who works at the employer to refer the candidate. Lumio doesn't know who that is, so
the candidate copies the text, replaces `[Name]` and sends it themselves. It is free and has no recipient.

- `ReferralRequestWriter` writes it from the same confirmed facts as the styled emails (`OutreachFacts`), so it needs
  a confirmed CV.
- **The template** (`ReferralTemplates`) says who the candidate is, asks for the referral naming the role and the
  employer, and gives the reasons: the skills the listing asks for that the candidate has confirmed, then up to two
  results, the ones that name those skills first. It offers a CV and a short summary for a referral form, and makes it
  easy to say no. Missing facts make it shorter.
- **With AI** and consent for this draft, the model writes it once and `Grounding.referralProblems` checks it: the
  rules for styled emails, and no claim that the two people know each other or share a past. If it fails, the template
  is used and the notice says why.
- Lumio adds the greeting and the listing's address itself, after the check. The address is never sent to the model.

### UI

- **Apply Jobs:** "Draft email" on a card opens the style picker (a side sheet): the five styles with their word
  ranges and a sample line, "Write with AI" and its consent when AI is on, and what happens to credits. A refusal
  (no credit left, listing gone) is shown in the picker, which stays open; otherwise Outreach opens at the new email.
- **Outreach** (`/outreach`, `components/outreach/`): filter chips All / Ready / Needs you / In progress / Sent /
  Closed (kept in the address bar), skeletons while loading, live progress and the text as it is written. The list is
  kept in `lib/outreach-store.ts`, so emails queued on Apply Jobs are on screen before the server's list arrives and
  coming back shows the last list at once. While an email is written (`writing.tsx`, `lib/writing-progress.ts`) its two
  steps show what has really been done, its text types itself out (1.4 s at most), and after 2.5 s there is a tip to
  read; two or more emails also share a progress bar. None of this holds an email back: it can be edited the moment it
  is ready, and with reduced motion everything appears at once. Each email
  shows its address with where it was published and a confidence estimate (never "verified"), the editable subject and
  text with a word count against the style, the footer preview, and Copy, Open in mail app, Mark as sent, Rewrite,
  Close and Remove. "Needs you" emails take an address. Older draft types sit under **Write something else**. Sending
  controls are under Sending.
- **Settings:** an Email style card.

## Sending (phase 5)

The candidate connects their Gmail once in Settings, then sends the emails they choose. Lumio holds only the
permission to send (`gmail.send`); it can't read their mail. The full rules, Google Console setup, token handling and
pause codes are in [gmail-sending.md](gmail-sending.md).

### How an email goes out

1. **The click.** "Send from Gmail" on a ready email shows the recipient and the sending address and asks to confirm.
   "Send all ready (N)" opens a sheet listing every recipient, the sending address and the daily limit. Only then does
   `POST /api/v1/outreach/sends` run.
2. **Queued.** In one transaction per request, each chosen draft is checked (ready, has an address, not suppressed,
   not reported bounced by this candidate, under the per-address limit) and either queued (`email_sends` row
   `QUEUED`, draft `SENDING`) or reported as held back. A paused queue resumes.
3. **One at a time.** A `GMAIL_SEND` task keyed by the candidate takes the oldest queued email, checks the daily
   limit, locks the draft and rechecks it, the suppression list and the per-address limit, builds the MIME message and
   claims the send (`SENDING`, committed) before calling Gmail.
4. **After Gmail answers.** Accepted: the send is `SENT` with Gmail's message and thread ids, the draft is `SENT` via
   `GMAIL`, and the next run is scheduled after a random gap. Not accepted (nothing sent): the send goes back to the
   queue and the queue pauses. Unknown: the send is `UNKNOWN`, the draft goes back to Ready with a note to check the
   Sent folder, and the queue pauses. Lumio never resends on its own.
5. **Daily limit.** When 20 emails have gone in the last 24 hours, the queue waits until the oldest is a day old;
   a sweep restarts it.

A candidate can cancel a waiting email until it is claimed; a waiting email can't be edited, deleted or marked sent.
If its address opts out while it waits, it leaves the queue and the draft goes to Needs you (a follow-up closes
instead, since it only makes sense to the address first written to).

### The CV goes with the email

`outreach_drafts.attach_cv` is on for every new application email and off for follow-ups; the candidate can change it
on any unsent email. Both confirmation places name the file. Lumio never quietly sends without it:

- No CV on file, or one over 2.5 MB (Gmail takes about 5 MB in the request Lumio uses, and encoding makes the file
  about 1.8 times as large): the email is held back when the candidate clicks Send (`CV_MISSING`, `CV_TOO_LARGE`).
- The click records which stored file was approved (`email_sends.cv_object_key`). If the candidate replaces or deletes
  their CV before the email goes, it comes back to them (`CV_CHANGED`).
- The file is read after the send is claimed, outside any transaction (`resume/api/CvFileService`). If it can't be
  read, nothing is sent and the queue pauses (`CV_UNREADABLE`).

A link that opens a mail app can't carry a file, so Copy and Open in mail app say to attach it by hand. The text
itself never mentions an attachment, because the candidate can turn it off after the text is written.

### The tracker fills itself

When an application email goes out through Gmail, or the candidate marks one as sent, `outreach/api/ApplicationTracking`
asks `applications/api/ApplicationService.recordEmailSent` to track the job: a new application starts at Applied, and
one at Saved or Preparing moves to Applied with a line in its history (which Undo can reverse). Later stages are never
moved back. It runs after the send is recorded and can't fail it. Follow-ups don't change the tracker.

### Follow-ups

A sent application email can be followed up at most twice, each at least 5 days after the last email
(`outreach/domain/FollowUpPolicy`). Outreach says when some are due; **nothing is written or sent until the candidate
asks**, and the follow-up is then an ordinary ready email they can edit, send, copy or close.

- **Text:** `FollowUpTemplates`, no AI and no credit. The first says when they wrote and about which role, and adds a
  confirmed result the first email doesn't quote; the second says it is the last.
- **Same conversation:** sent with the first email's Gmail `threadId`, "Re:" and its subject, and `In-Reply-To` and
  `References` headers naming the earlier emails. That keeps it in one conversation in the candidate's Gmail. In the
  recipient's mailbox it depends on Gmail keeping the Message-ID Lumio sets, which Google doesn't document and which
  some developers report it replaces; the text stands on its own either way. If Gmail no longer has the thread (`404`,
  nothing sent), it goes as a new one.
- **Same rules:** the footer and one-click unsubscribe, suppression, bounce, daily and per-address limits all apply, and
  a follow-up always goes to the address first written to.
- **Kept together:** a sent follow-up can't be removed on its own, or the count and the wait would start again. Removing
  the first email removes its follow-ups.
- **When it stops:** the candidate says the employer answered (which closes an open follow-up), the email bounced, its
  address was deleted, or the tracker shows the application past Applied. Lumio can't read their mail, so it never
  claims to know whether there was an answer.

### Limits

| Limit | Default | Why |
| --- | --- | --- |
| Per candidate | 20 in any 24 hours | Gmail's own limits and the candidate's sender reputation |
| Spacing | 45–150 s, random | Never at machine speed |
| Per address, all candidates | 3 in 7 days | One employer inbox isn't flooded by many Lumio users |
| Bounce reports to suppress for everyone | 2 different candidates | One report blocks only the reporter's own sends |

### Sending UI

- **Settings → Connected inbox** (`#inbox`): what Lumio can and can't do with Gmail, Connect (or Reconnect) Gmail, the
  connected address and date, and Disconnect with a confirmation. The result of Google's consent page shows as a
  notice (`?gmail=`). With sending switched off the card says so and offers nothing.
- **Outreach:** an Attach my CV switch with the file's name on each unsent email, and a follow-up box on each sent one
  (when one may be written, Write a follow-up, They answered), with due ones listed first under Sent.
- **Outreach:** Send from Gmail on each ready email, Send all ready (N), a queue line (how many are waiting, when the
  next goes, the daily limit, or why sending paused, with Resume or Open Settings), Cancel sending on a waiting email,
  "Sent from Gmail" or "Marked as sent" on sent ones, and Mark as bounced with a confirmation. Without Gmail connected,
  a link to connect it; Open in mail app and Copy stay either way.
- The sidebar says "Emails go out only when you click Send."

### Evaluation

`OutreachEvalTest` runs ten made-up cases (`src/test/resources/outreach-eval/cases.json`) covering every style. The
templates must pass the check and the length range on every run. With `-Dlumio.eval=true` and a provider key in the
environment, each provider writes every case and the test prints the pass rate, tokens (cached included) and cost,
to pick the cheapest model that passes:

```bash
./mvnw test -Dtest=OutreachEvalTest -Dlumio.eval=true -Dlumio.eval.input-cost=0.15 -Dlumio.eval.output-cost=0.60
```

Referral requests have their own set of 64 cases in 28 fields (`ReferralEvalTest`); see
[referral-emails.md](referral-emails.md).

## Scale-up (phase 6)

Chosen by the founder on 2026-12-08: more applicant tracking systems and board search, the operations panel and
company details, the two keyed search feeds, Workday (unofficial), and the address-finder interface with no provider
switched on.

### More listings

- **Adapters** for SmartRecruiters, Workable, Recruitee, Personio, Workday (unofficial, approved by the founder),
  Adzuna and Jooble. Careerjet was not built: its terms forbid storing listings. Details, limits and the terms read
  are in [job-sources.md](job-sources.md). Every new provider starts with its sources pending review.
- **Board search** over the Common Crawl index finds boards of those platforms, checks a capped number and adds the
  ones with roles in India as pending, India-only sources, those with the most software roles for freshers first. An
  administrator starts it, and since 2026-12-18 it also runs by itself (daily since 2026-12-23) for platforms approved as a whole. See
  job-sources.md.
- SmartRecruiters' API robots.txt allowed only LinkedIn's crawler on 2026-12-08, so that adapter reads nothing for
  now. Adzuna and Jooble need the founder's keys and their terms accepted.
- Adzuna and Jooble listings are credited next to the listing ("Jobs by Adzuna", "via Jooble") with a link back,
  like Jobicy and Remote OK. Adzuna's salary figures can be its own estimates, so they are never shown.

### Employer logo and facts

`COMPANY_INFO` tasks (`jobs/infrastructure/CompanyInfoTask`) run when `LUMIO_COMPANY_INFO_ENABLED=true`. Every hour
(`LUMIO_COMPANY_INFO_SWEEP_DELAY_MS`) up to `LUMIO_COMPANY_INFO_BATCH` employers with open public listings and a known
domain, not looked up within `LUMIO_COMPANY_INFO_REFRESH_DAYS`, are queued, one at a time.

- **Logo.** Read from the employer's own site only: the icons its home page declares (apple-touch-icon first, then the
  largest), else `/favicon.ico`. Every hop must stay on that site and pass robots.txt and the usual address checks.
  Only PNG, JPEG, GIF, WebP and ICO up to 256 KB, recognised by their bytes, are kept; SVG never is. Lumio serves it
  from `company_logos` at `GET /api/v1/companies/{id}/logo` (signed-in users, ETag, one day private cache, `nosniff`,
  a sandboxing CSP), so a candidate's browser never contacts the employer's site.
- **Headquarters and size** from [Wikidata](https://www.wikidata.org) (CC0), matched only by the official website
  property (P856) equal to the employer's own domain. Several matching items, or none, store nothing. Size is the
  employee count (P1128) with the date Wikidata gives for it, else a count only when every undated value agrees.
  Wikidata asks automated clients for a contact, so lookups run only when `LUMIO_COMPANY_INFO_CONTACT` is set (a
  project page or project address, never a personal one); the User-Agent is `LumioCompanyInfo/1.0 (<contact>)`.
- **Never guessed.** A website on a job platform, social network or site builder (`CompanyInfoService.SHARED_HOSTS`)
  is not the employer's own, so it is never used for either. A failed lookup keeps the earlier facts; a lookup that
  no longer matches one item clears them.
- **UI.** Match cards and the job page show the logo, with initials when there is none. The job page's employer card
  shows the website, headquarters and size with "from Wikidata, matched by the employer's website" and a link to the
  item, and says when nothing is known.

### Address finder (interface only)

`contacts/domain/EmailFinder` is the hook for a paid address-finding service. **No provider is built or switched on**;
adding one needs the founder's approval of its terms and a bean implementing the interface. With
`LUMIO_CONTACTS_FINDER_ENABLED=true` and a provider present, the contact search runs a `FINDER` step after the
employer's site and before the checks:

- It runs only for public listings whose employer has a known domain and no hiring contact yet, and asks about one
  employer at most once a month (`email_finder_checks`). Each provider's monthly quota (`monthlyQuota()`) is counted
  atomically in `email_finder_usage`; at the quota it isn't called.
- A suggestion is kept only when it names a page on the employer's own site and Lumio reads that page itself and
  finds the address shown there. What the page shows is stored (as a `COMPANY_SITE` contact, "Published by
  employer"), never the provider's name or title for the address. At most `LUMIO_CONTACTS_FINDER_MAX_LEADS` (5)
  suggestions are looked at. The step's detail counts what was left out and why, without addresses.
- So the published-only rule holds: a finder can only point Lumio at a page, and nothing it can't confirm is used.
- A later site walk can drop a finder-confirmed address if the walk doesn't reach that page; it comes back the next
  month the finder is asked.

### Outreach operations panel

`GET /api/v1/admin/outreach/operations?days=7|30|90` (admin only) and the panel on `/admin` show, for the window:
contact-search runs and each step's hit rate (including `FINDER`); drafts by status, ready drafts by how they were
written, and request-to-ready time (median and 95th percentile, leaving out drafts that waited for the candidate);
why drafts stopped; AI calls, tokens (cached included), estimated cost, tokens per call and cost per ready draft;
credits spent, refunded, granted and held; sends by status, send problems and paused queues. Counts and codes only.

### Load smoke

`scripts/load-smoke.mjs` signs in with a test account and sends GET requests to the main read paths (search, Apply
Jobs tabs, applications, credits, drafts), then prints p50 and p95 per path. It now exits 1 when a path's p95 is over
`LUMIO_P95_TARGET_MS` (300) or more than `LUMIO_MAX_ERROR_RATE` (1%) of its requests fail. `--self-test` checks the
script against a local mock with no backend. Run it against a local or staging stack, never production.

## Credits

The `credits` module holds the ledger.

| Rule | Value |
| --- | --- |
| Free plan | 15 credits (`LUMIO_CREDITS_FREE_GRANT`), granted once per account the first time its balance is read, including existing accounts |
| Spent | 1 credit when an outreach draft reaches `ready` (see Drafting) |
| Never spent | A draft that fails, times out or is removed before it is ready |
| Needs-you drafts | Still cost 1 credit when they become ready after the candidate adds an address |
| Rewrites | 3 free per draft, then 1 credit each |
| Paid plans and top-ups | Not built. `CreditService.topUp` is the hook. Pricing is the founder's decision |

How it works (`credits/api/CreditService`):

1. **Reserve** before work starts. This locks the account row (`SELECT … FOR UPDATE`) and checks
   `available = balance − held`. It then inserts a `RESERVED` hold that expires after `LUMIO_CREDITS_HOLD_MINUTES`.
   With nothing available it fails with `402 INSUFFICIENT_CREDITS`. The same idempotency key returns the same hold,
   so a retried request never holds twice.
2. **Commit** when the draft is ready. This locks the account, then the hold. It writes a `SPEND −1` transaction
   keyed `spend:<reservation>` and lowers the balance. Committing again changes nothing. A released hold is never
   charged.
3. **Release** on failure, timeout or removal. Releasing a spent hold changes nothing.
4. **Sweep:** every `LUMIO_CREDITS_SWEEP_DELAY_MS`, holds past `expires_at` are released with reason `EXPIRED`, so
   a crashed worker can't keep credits. `extend` keeps a long-running hold alive.

The database also checks the rules:
- `balance >= 0`
- `idempotency_key` is unique on both transactions and holds
- a hold has `settled_at` exactly when it is no longer `RESERVED`

The ledger sum always equals the balance; `CreditLedgerIT` asserts it. That test also covers:
- 20 parallel reserves on 3 credits hold exactly 3
- racing first reads grant once
- concurrent commits charge once

Operators can grant credits with `POST /api/v1/admin/credits/grants`. It is admin-only and idempotent per account and reference.

UI:
- The balance shows in the sidebar, and as a chip in the top bar on small screens.
- Settings → "Plan and credits" shows the plan, what is held and recent changes. It also carries a placeholder for paid plans.

## Data stored and why

| Data | Why | Kept until |
| --- | --- | --- |
| `candidate_profiles.match_overrides`, `preferred_locations` | The candidate's corrections to what matching uses | The candidate changes them, or deletes the account |
| `credit_accounts` | Current balance and plan | Account deletion |
| `credit_transactions` | Audit trail of every credit change, linked to the draft it paid for | Account deletion |
| `credit_reservations` | Credits held for work in progress, with the release reason | Account deletion |
| `job_matches` | Precomputed score, label, eligibility and signals for each labelled listing | The next refresh that drops it, or account deletion |
| `job_match_state` | Hash of the facts and settings last scored, and when the candidate last opened the page (to pick who gets refreshed after a sync) | Account deletion |
| `hidden_jobs` | Listings the candidate hid | Unhidden, saved, or account deletion |
| `candidate_profiles.checklist_dismissed_at` | Whether the getting-started checklist is hidden | Shown again, or account deletion |
| `background_tasks` | Waiting refreshes, keyed by account id; no profile data | Done, or 30 days after a final failure. Waiting tasks are removed on account deletion |
| `jobs.analysis` and its columns | The listing's extracted requirements, shared by every candidate | As long as the listing |
| `outreach_drafts` (styled) | The email, its style and state, and a copy of the recipient (address, its hash, name, role, where it was published, confidence) so a later change to the contact doesn't alter it | The candidate removes it or deletes the account. The recipient copy goes when that person opts out (unsent drafts) or asks for deletion (all drafts) |
| `candidate_profiles.outreach_style` | The style offered first | Changed, or account deletion |
| `ai_usage.cached_input_tokens` | Prompt tokens the provider served from its cache, for cost | As `ai_usage` |
| `gmail_connections` | The connected Gmail address, granted scopes, and sealed refresh and access tokens, to send on the candidate's click | Disconnect (also revoked at Google) or account deletion (revoked too) |
| `email_sends` | Each email the candidate sent or queued: the recipient's hash (no address), status, times and Gmail's message and thread ids, for the queue, the daily and per-address limits and the candidate's record | Account deletion. Removing the draft keeps the row without the link |
| `email_send_queues` | Whether the candidate's queue is paused, why, and when the next email may go | Account deletion |
| `outreach_drafts.sent_via`, `bounced_at` | How a draft was sent, and whether the candidate reported a bounce (bounce reports from different candidates decide suppression) | As the draft |
| `email_sends.seq` | Keeps emails chosen in one click in the order they were chosen | As the send |
| `outreach_drafts.attach_cv`, `cv_filename`, `email_sends.cv_object_key` | Whether the CV goes with an email, the name of the file that did, and which stored file the candidate approved (its storage key, not a copy) | As the draft and the send |
| `outreach_drafts.follow_up_to`, `follow_up_number`, `replied_at`, `email_sends.message_id_header` | Which email a follow-up answers, when the candidate said there was an answer, and the header that ties a follow-up to the earlier email | As the draft and the send |
| `company_logos` | The employer's icon from its own site, its hash and where it was read; no candidate data | Replaced on the next lookup, or deleted with the employer |
| `companies.wikidata_id`, `hq_location`, `hq_country`, `employee_count`, `employee_count_as_of`, `info_checked_at` | Public employer facts from Wikidata and when they were looked up | Replaced or cleared on the next lookup |
| `email_finder_usage`, `email_finder_checks` | Calls per provider per month, and when each employer was last asked and the outcome; no addresses | Kept for the quota record |
| `board_crawl_runs`, `board_crawl_candidates` | Board searches (the administrator or schedule that started each, counts, notes) and each board checked, with counts only | Kept as an operations record |

All candidate rows are deleted with the account (foreign-key cascade, plus an explicit delete of waiting tasks) and
included in `GET /api/v1/account/export`. The transaction reasons are short fixed labels, never draft text.

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `LUMIO_CREDITS_FREE_GRANT` | 15 | Credits granted once to each free account |
| `LUMIO_CREDITS_HOLD_MINUTES` | 30 | How long a held credit waits before it is handed back |
| `LUMIO_CREDITS_SWEEP_DELAY_MS` | 60000 | How often expired holds are released |
| `LUMIO_MATCH_WEIGHT_*` | 35, 20, 10, 25, 7, 3 | Skills, experience, education, title, location, other |
| `LUMIO_MATCH_LABEL_STRONG`, `_GOOD`, `_FAIR` | 75, 55, 35 | Lowest score for each label |
| `LUMIO_MATCH_MAX_STORED` | 2000 | Precomputed matches kept per candidate |
| `LUMIO_MATCH_ACTIVE_DAYS` | 30 | Candidates who opened the page within this many days are refreshed after a sync |
| `LUMIO_TASK_WORKERS` | 4 | Background task threads, with 3 more kept for drafting; 0 runs nothing in the background (tests drain inline) |
| `LUMIO_TASK_POLL_MS` | 2000 | How often workers look for delayed tasks, retries and tasks queued by other processes |
| `LUMIO_DB_POOL_SIZE` | 13 | Most database connections one backend opens: 10, and one for each drafting thread |
| `LUMIO_OPT_OUT_SECRET` | none | Signs opt-out links; at least 32 bytes. Required in production. Without it a dev run uses a random key and old links stop working on restart |
| `LUMIO_CONTACTS_SITE_PAGES` | 6 | Most pages of an employer's site read in one search |
| `LUMIO_CONTACTS_SITE_FRESH_DAYS` | 90 | Days before a site that gave an address is read again |
| `LUMIO_CONTACTS_SITE_EMPTY_DAYS` | 30 | Days before a site that gave none, or blocked reading, is read again |
| `LUMIO_CONTACTS_PREFETCH_TOP` | 50 | Best matches per candidate searched for an address ahead of time (at most 200); 0 turns it off |
| `LUMIO_CONTACTS_PREFETCH_EMPLOYERS` | 20 | Employers with open listings searched every ten minutes, about once a month each; 0 turns it off |
| `LUMIO_MATCH_SEARCH_CACHE_CANDIDATES` | 40 | Candidates whose search scores are kept in memory |
| `LUMIO_OUTREACH_BATCH_MAX` | 20 | Most listings drafted in one request |
| `LUMIO_OUTREACH_FREE_REWRITES` | 3 | Free rewrites per draft |
| `LUMIO_OUTREACH_FOLLOW_UP_MAX` | 2 | Follow-ups to one sent email; 2 at most, 0 turns them off |
| `LUMIO_OUTREACH_FOLLOW_UP_WAIT_DAYS` | 5 | Days after the last email before the next follow-up may be written |
| `LUMIO_OUTREACH_HOLD_MINUTES` | 120 | How long a queued draft holds its credit; extended at each step |
| `LUMIO_OUTREACH_STUCK_MINUTES` | 15 | Minutes without progress before a draft fails and hands its credit back |
| `LUMIO_OUTREACH_SWEEP_DELAY_MS` | 60000 | How often stalled drafts are looked for |
| `LUMIO_OUTREACH_HEARTBEAT_MS` | 25000 | Live-progress heartbeat |
| `LUMIO_GMAIL_ENABLED` | false | Offer sending from Gmail |
| `LUMIO_GMAIL_REDIRECT_URI` | `http://localhost:8080/api/v1/gmail/callback` | Where Google returns after consent; registered on the Google client |
| `LUMIO_TOKEN_ENCRYPTION_KEY` | none | Base64 of 32 random bytes; seals stored Gmail tokens. Required when sending is on |
| `LUMIO_TOKEN_ENCRYPTION_OLD_KEYS` | none | Earlier keys, comma-separated, while rotating |
| `LUMIO_PUBLIC_API_URL` | `http://localhost:8080` | The backend's public address, for the one-click unsubscribe header |
| `LUMIO_SEND_DAILY_LIMIT` | 20 | Emails per candidate in any 24 hours |
| `LUMIO_SEND_MIN_SPACING_SECONDS`, `_MAX_` | 45, 150 | Random gap after each email |
| `LUMIO_SEND_RECIPIENT_LIMIT`, `LUMIO_SEND_RECIPIENT_WINDOW_DAYS` | 3, 7 | Emails to one address from all candidates per window |
| `LUMIO_SEND_BOUNCE_REPORTS_TO_SUPPRESS` | 2 | Different candidates reporting a bounce before the address is suppressed for all |
| `LUMIO_SEND_SWEEP_DELAY_MS` | 60000 | How often queues held by the daily limit are restarted |
| `LUMIO_ADZUNA_APP_ID`, `LUMIO_ADZUNA_APP_KEY`, `LUMIO_ADZUNA_COUNTRY` | none, none, `in` | Adzuna search keys (secrets) and country |
| `LUMIO_JOOBLE_API_KEY` | none | Jooble key (a secret) |
| `LUMIO_BOARD_CRAWL_INDEX_RECORDS`, `_MAX_CHECKS`, `_MAX_ADDED`, `_RECHECK_DAYS`, `_INDEX_INTERVAL_MS` | 3000, 40, 20, 30, 5000 | Board search caps; see job-sources.md |
| `LUMIO_BOARD_CRAWL_SCHEDULE_DAYS` | 7 | Days between board searches that start by themselves, for platforms in `LUMIO_JOB_APPROVED_PROVIDERS`; 0 for none |
| `LUMIO_COMPANY_INFO_ENABLED` | false | Look up employer logos and Wikidata facts |
| `LUMIO_COMPANY_INFO_CONTACT` | none | Contact sent to Wikidata in the User-Agent; Wikidata isn't asked without it |
| `LUMIO_COMPANY_INFO_REFRESH_DAYS`, `_BATCH`, `_SWEEP_DELAY_MS` | 30, 25, 3600000 | How often each employer is looked up again, how many are queued per sweep, and how often to sweep |
| `LUMIO_CONTACTS_FINDER_ENABLED` | false | Run the address-finder step when a provider exists (none is built) |
| `LUMIO_CONTACTS_FINDER_MAX_LEADS` | 5 | Most suggestions checked per employer |

Changing a weight or label threshold triggers a full refresh for each candidate the next time they are scored.

## Tests

- Backend unit tests: `ExperienceCalculatorTest`, `AchievementExtractorTest`, `CreditRulesTest`, `TitleAliasesTest`,
  `CompatibilityScorerV3Test`, `JobLevelTest`, and for contacts `JobPostContactExtractorTest` and
  `SiteContactExtractorTest` (recorded postings and pages under `src/test/resources/contacts/`), `CompanyDomainsTest`,
  `ContactRankingTest`, `SiteWalkTest`, `EmailRulesTest`, `OptOutTokensTest`, plus new `PiiRedactorTest` cases.
- Backend integration tests (Testcontainers):
  - `CreditLedgerIT`: concurrency, idempotency, expiry, deletion, endpoints.
  - `MatchProfileApiIT`: derivation, saving only changes, validation, use in matching.
  - `TaskQueueIT`: dedupe, retries and backoff, final failure, lapsed leases, one task per key at a time.
  - `MatchPrecomputeIT`: ranking and off-target exclusion, cursors, full vs incremental vs current, profile change
    queues a refresh, saved and hidden, filters, owner isolation, fan-out, analysis hash skip, checklist, and which
    cards can draft an email (`hasContact`, the `withEmail` filter, another candidate's private address not counted).
  - `ContactDiscoveryIT` (fake site reader and DNS): early stop, one site read reused across listings and concurrent
    runs, the negative cache, mail checks and flags, opt-out with deletion, operator removal suppresses, private
    listings stay private, the task handler, admin-only access, opt-out link limits, and the search ahead of time
    (only the best open, unhidden matches without an address or a recent search; one prefetch per candidate).
  - `OutreachBatchIT` (a stub AI server, fake site reader and DNS): one draft per listing until credits run out;
    one site read per employer and a credit spent only when each draft is ready; Needs you, then an address added
    and paid once, with the greeting following it; removal and stalls hand the credit back; free then paid
    rewrites; only a ready draft can be marked sent; opt-out and erasure take the address off drafts; an AI draft
    streamed live over the event stream, checked and recorded with cached tokens; an AI draft failing the check
    twice is replaced by the template; the API and styles; drafted listings and the existing email named on a repeat.
  - `GmailSendIT` (a local stub of Google's token, revocation and Gmail endpoints): connecting with PKCE and sealed
    tokens, single-use state, refusing extra or missing scopes (and revoking), sending only the chosen emails with
    the one-click headers, refresh and one retry on `401`, pause and resume on `429`, an unknown outcome never resent,
    a stale claim handed back, `invalid_grant` asking to reconnect, suppression while queued, the per-address limit,
    bounce reports, the daily limit, cancel, owner isolation, one-click unsubscribe without CSRF, and revocation on
    disconnect and account deletion; the CV attached or left off, and the email held back when the file is missing, too
    large, replaced or unreadable; a sent email tracked as applied without moving later stages; follow-ups in the same
    thread only after the wait and a click, two at most, ended by an answer, a bounce or an opt-out.
  - `OutreachBatchIT` also checks that with sending switched off nothing can be sent.
  - `ScaleUpIT` (one local stub for the Common Crawl index, a board and Wikidata): board search access, caps, outcomes,
    pending India-only sources and their audit, no second check of a known board; boards with software roles for freshers
    added first and the rest left for the next run; when the scheduled search starts; re-checking failing boards; logo and
    Wikidata facts on the job page with the right User-Agent; logo headers, ETag and sign-in; a job-platform website
    ignored; the operations panel's access, window and figures.
  - `ContactDiscoveryIT` also covers the address finder: only suggestions shown on the employer's own page are kept,
    one ask per employer per month, and the monthly quota.
  - `IdentitySchemaMigrationIT`: V19 to V27 constraints, and which sync intervals V26 shortens.
- Phase 6 unit tests: `AtsAdapterTest` (each new adapter against a local server, robots.txt honoured, paging and
  limits), `AtsLinksTest`, `CompanyInfoSourcesTest` (image type by bytes, icon choice, off-site redirects dropped, SVG
  refused, the Wikidata query and its readings, the Common Crawl index client).
- Outreach unit tests: `DraftLifecycleTest`, `DraftTextTest`, `ListingReaderTest`, `StyledTemplatesTest`,
  `GroundingTest`, `StyledDraftWriterTest`, `OutreachEvalTest`, `StreamingProviderTest` (Groq and Gemini
  streaming and cached tokens against a local server), `SendPolicyTest`, `FollowUpTemplatesTest` and
  `OutgoingEmailTest`.
- Gmail unit tests: `TokenCipherTest` (round trip, tampering, wrong account, key rotation) and `GmailGrantTest`
  (scope checks, ID token claims, PKCE per RFC 7636).
- Frontend: `tests/credits-api.test.ts`, `tests/match-profile.test.ts`, `tests/matches-api.test.ts`,
  `tests/contacts-api.test.ts`, `tests/outreach-api.test.ts`, `tests/gmail-api.test.ts` and
  `tests/operations.test.ts` (board search and operations figures, company facts, logo loading).
