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
| 4 | Batch drafting with styles, grounding, live progress, credit commit on ready | Planned |
| 5 | Gmail connection (`gmail.send` only), throttled send queue | Planned |
| 6 | More sources and providers, each confirmed with the founder first | Planned |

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
- `JobLevel` reads the title's level word first, then employment type (internship), then the years asked. "Manager" is
  not a level. With nothing to go on, the level is left empty.
- Rows without a stored analysis are filled in by the existing backfill.

### Title aliases

`common/matching/TitleAliases` lets "SDE-2", "Software Development Engineer II", "Backend Developer" and "Software
Engineer" meet:

- Levels (SDE-1, II, Senior, Intern) and generic words (engineer, specialist, executive) are set aside.
- Common short forms are expanded: SDE/SWE/MTS → software engineer, SRE → DevOps, SDET → QA, UI/UX → design, ML/AI.
- Each title gets a family: software, backend, frontend, full stack, mobile, data analyst, data science, data
  engineering, QA, DevOps, security, embedded, design, product, marketing, sales, HR, finance, operations or support.
- Related families score partly, for example backend ↔ full stack, data science ↔ data engineering, marketing ↔ sales.

Fit is the better of word coverage and family: 0.8 for the same family, 0.6 for a related one. A listing whose family
is known and unrelated to every target title is **off target**: it gets no label and stays out of Matches. Changing
these rules needs a new `JobDescriptionAnalysisService.VERSION` so stored families are rebuilt.

### Scoring `match-v3`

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

Labels (`lumio.matching.labels.*`): **Strong** ≥ 75, **Good** ≥ 55, **Fair** ≥ 35. Below Fair, or off target, a
listing has no label and appears only in Search, Saved or Hidden.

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
- Opening the page also checks freshness, so a stale list is refreshed before it is shown.
- Only labelled matches are stored, at most 2,000 per candidate (lowest scores pruned). Closed, expired and
  unconfirmed listings are filtered when the list is read.
- A per-candidate advisory lock means two refreshes never run for the same person at once.

### Background tasks

`common/tasks` is a small queue in Postgres, used for match refreshes now and contact and drafting work later:

- `background_tasks` holds one waiting task per (kind, key); enqueueing the same key again is a no-op.
- Workers claim due tasks with `FOR UPDATE SKIP LOCKED`, and never run two tasks with the same key at once.
- Done tasks are deleted. A failure retries after 30 s × 2ⁿ (at most an hour); after the last attempt the task is
  kept as `FAILED` for 30 days. Only the exception's class name is stored, never its message.
- A worker that dies loses its lease, and the task runs again.
- A module adds work by implementing `TaskHandler` (kind, concurrency, lease); `common` never imports a module.

### API

`GET /api/v1/matches` with `tab` (`MATCHES`, `SAVED`, `HIDDEN`), filters `role`, `location`, `workMode`, `posted`
(1, 7 or 30 days), `level`, and `sort` (`BEST` or `RECENT`, Matches only). Pages use keyset cursors (`cursor`,
`limit` up to 50). The response carries tab counts under the current filters and a `status` saying whether the
candidate has skills and target titles, so the page can explain an empty list.

Saved and Hidden are scored when read, so they include closed listings and those below Fair, most recently saved or
hidden first. Saving a
hidden listing unhides it; hiding a saved one removes it from Saved.

Also: `POST /matches/refresh`, `PUT`/`DELETE /matches/{jobId}/hidden`, `POST /matches/saved` (up to 50 ids), and
`GET`/`PUT /profile/me/checklist` for the getting-started checklist.

### UI

- `/jobs` is **Apply Jobs** (`components/matches/`): Matches, Saved and Hidden tabs (`?tab=saved`), filters, infinite
  scroll, and cards with a match percentage and label, the three signals, skill chips (matched first, then "+N more"),
  source and freshness, Save, Hide (with undo) and Apply on the employer's page.
- **Select top N** (5, 10 or 20) selects the best unsaved matches; "Save N" saves them together. Drafting outreach for
  a selection comes in phase 4.
- **Get started** checklist: confirm your CV, connect Gmail (phase 5) and write your first three outreach drafts. It
  can be hidden; the choice is kept on the account.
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
published: phase 4 asks the candidate to add an address they found themselves).

Confidence is an estimate from the source and type, lowered for each flag. It is shown as a percentage, never as
"verified". Badges: **Published by employer** (with the link to where), **Checked by Lumio team**, and **Generic
inbox**.

Phase 4 queues the search through `common/tasks` (`CONTACT_DISCOVERY`, keyed by listing). Operators run it from Admin.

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
- **Bounces and complaints:** phase 5 ("Mark as bounced").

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
  right to object (opt-out) and erasure (delete what Lumio holds). Article 14 notice is planned with the email footer in
  phase 4.
- **CAN-SPAM (US):** these are one-to-one job applications from an individual, but every email will still carry a
  working opt-out link (phase 4) honoured across all users at once, well inside the 10-business-day limit.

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

## Credits

The `credits` module holds the ledger.

| Rule | Value |
| --- | --- |
| Free plan | 15 credits (`LUMIO_CREDITS_FREE_GRANT`), granted once per account the first time its balance is read, including existing accounts |
| Spent | 1 credit when an outreach draft reaches `ready` (phase 4) |
| Never spent | A draft that fails, times out or is removed before it is ready |
| Needs-you drafts | Still cost 1 credit when they become ready after the candidate adds an address |
| Rewrites | 3 free per draft, then 1 credit each (phase 4) |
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
| `LUMIO_TASK_WORKERS` | 4 | Background task threads; 0 runs nothing in the background (tests drain inline) |
| `LUMIO_TASK_POLL_MS` | 2000 | How often workers look for due tasks |
| `LUMIO_OPT_OUT_SECRET` | none | Signs opt-out links; at least 32 bytes. Required in production. Without it a dev run uses a random key and old links stop working on restart |
| `LUMIO_CONTACTS_SITE_PAGES` | 6 | Most pages of an employer's site read in one search |
| `LUMIO_CONTACTS_SITE_FRESH_DAYS` | 90 | Days before a site that gave an address is read again |
| `LUMIO_CONTACTS_SITE_EMPTY_DAYS` | 30 | Days before a site that gave none, or blocked reading, is read again |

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
    queues a refresh, saved and hidden, filters, owner isolation, fan-out, analysis hash skip, checklist.
  - `ContactDiscoveryIT` (fake site reader and DNS): early stop, one site read reused across listings and concurrent
    runs, the negative cache, mail checks and flags, opt-out with deletion, operator removal suppresses, private
    listings stay private, the task handler, admin-only access, opt-out link limits.
  - `IdentitySchemaMigrationIT`: V19, V20 and V21 constraints.
- Frontend: `tests/credits-api.test.ts`, `tests/match-profile.test.ts`, `tests/matches-api.test.ts` and
  `tests/contacts-api.test.ts`.
