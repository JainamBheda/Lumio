# Apply Jobs and outreach

Lumio turns a confirmed resume into a matching profile, ranks jobs against it, finds a published hiring contact
for each job, writes a grounded email in a style the candidate picks, and sends it from the candidate's own Gmail
when they click Send. Credits meter the drafting.

This document grows with each phase. It records how the feature works, what it stores and why, and the decisions
behind it.

| Phase | Scope | Status |
| --- | --- | --- |
| 1 | Matching profile, credit ledger | Built |
| 2 | Enrichment stored per job, title aliases, scoring `match-v3`, precomputed matches, Apply Jobs page | Planned |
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

`CandidateJobsService` scores job cards with `MatchProfileService.candidateFacts`. `CandidateFacts` now carries
experience months, months per skill, seniority and preferred locations for phase 2's scorer. The current scorer
(`match-v2`) does not read them yet.

`common/skills/SkillCatalog` grew from 58 to 161 skills (plus aliases). The additions cover data, analytics, ML, DevOps, testing, mobile, design, product and fields common in Indian listings. Short words that are also ordinary English (Spark, Snowflake, Helm, Tally, Unity, Looker, Bootstrap) match only with their exact capitalisation. Job analysis moved to `job-analysis-v3`, so stored requirements are re-indexed on the next backfill.

UI: `/resume` → "Your matching profile" (`components/profile/match-profile-editor.tsx`), shown once the resume is confirmed.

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

All of these rows are deleted with the account (foreign-key cascade) and included in `GET /api/v1/account/export`.
The transaction reasons are short fixed labels, never draft text.

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `LUMIO_CREDITS_FREE_GRANT` | 15 | Credits granted once to each free account |
| `LUMIO_CREDITS_HOLD_MINUTES` | 30 | How long a held credit waits before it is handed back |
| `LUMIO_CREDITS_SWEEP_DELAY_MS` | 60000 | How often expired holds are released |

## Tests

- Backend unit tests: `ExperienceCalculatorTest`, `AchievementExtractorTest`, `CreditRulesTest`.
- Backend integration tests (Testcontainers):
  - `CreditLedgerIT`: concurrency, idempotency, expiry, deletion, endpoints.
  - `MatchProfileApiIT`: derivation, saving only changes, validation, use in matching.
  - `IdentitySchemaMigrationIT`: V19 constraints.
- Frontend: `tests/credits-api.test.ts` and `tests/match-profile.test.ts`.
