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
| 3 | Published contacts only, suppression list, recipient opt-out page | Planned |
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

Changing a weight or label threshold triggers a full refresh for each candidate the next time they are scored.

## Tests

- Backend unit tests: `ExperienceCalculatorTest`, `AchievementExtractorTest`, `CreditRulesTest`, `TitleAliasesTest`,
  `CompatibilityScorerV3Test`, `JobLevelTest`.
- Backend integration tests (Testcontainers):
  - `CreditLedgerIT`: concurrency, idempotency, expiry, deletion, endpoints.
  - `MatchProfileApiIT`: derivation, saving only changes, validation, use in matching.
  - `TaskQueueIT`: dedupe, retries and backoff, final failure, lapsed leases, one task per key at a time.
  - `MatchPrecomputeIT`: ranking and off-target exclusion, cursors, full vs incremental vs current, profile change
    queues a refresh, saved and hidden, filters, owner isolation, fan-out, analysis hash skip, checklist.
  - `IdentitySchemaMigrationIT`: V19 and V20 constraints.
- Frontend: `tests/credits-api.test.ts`, `tests/match-profile.test.ts` and `tests/matches-api.test.ts`.
