# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Lumio is a privacy-conscious job discovery and application workspace for Indian students and fresh graduates: a modular monolith with Java 21 / Spring Boot 4 in `backend/`, Next.js 16 / TypeScript in `frontend/`, and PostgreSQL as the only system of record. Product and engineering rules are imported below.

@.cursor/rules/Lumio.mdc

@frontend/AGENTS.md

## Product principles

- Lumio is built primarily for Indian students, fresh graduates,
  and early-career job seekers.
- Prioritize relevant, verified, recent opportunities over listing volume.
- Clearly distinguish verified jobs, imported jobs, and user-submitted links.
- Never fabricate job listings, company information, recruiter details,
  salaries, or application statuses.
- Keep job discovery free from manipulative engagement patterns.
- Users remain in control of applications and outreach.
- Email drafts can be generated, but emails must never be sent
  automatically without explicit user action.
- Minimize personal data collection and provide account export
  and deletion capabilities.
- Prioritize accessibility, responsive design, and understandable UX.

## UI/UX guidelines

- Maintain a consistent design system across all pages.
- Prefer reusable components over duplicated page-specific implementations.
- Use responsive layouts for mobile, tablet, and desktop.
- Maintain consistent typography, spacing, colors, borders, and interactions.
- Include loading, empty, error, success, and disabled states.
- Use skeleton loaders where appropriate.
- Ensure forms have validation and clear error messages.
- Avoid unnecessary animations and excessive visual effects.
- Follow accessible semantic HTML and keyboard navigation practices.
- Never expose admin-only navigation or functionality to unauthorized users.
- Preserve the existing visual identity when implementing new features.

## Commands

Local services (PostgreSQL on 5432, Mailpit SMTP on 1025 with its UI on 8025), from the repo root:

```bash
docker compose up -d
```

Backend, from `backend/` (`mvnw.cmd` on Windows):

```bash
./mvnw spring-boot:run                      # API on :8080, applies Flyway migrations on startup
./mvnw test                                 # *Test only, including ArchUnit; no Docker
./mvnw verify                               # also runs *IT tests (Testcontainers, needs Docker); what CI runs
./mvnw test -Dtest=MatchServiceTest         # one unit test class (Class#method for one method)
./mvnw verify -Dit.test=CareerJourneyIT -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false   # one IT, skipping unit tests
./mvnw flyway:info                          # also flyway:validate, flyway:migrate
```

Swagger UI is at `/api/v1/docs`.

Frontend, from `frontend/` (Node 26):

```bash
npm ci
npm run dev                                 # :3000
npm test
npm run lint
npm run build
npx tsc --noEmit                            # after a build: some types are generated
node --experimental-strip-types --test tests
/auth.test.ts      # one file; add --test-name-pattern="..." for one test
```

CI runs `./mvnw -B verify`, then `npm ci && npm test && npm run lint && npm run build`.

## Backend architecture

Modules are packages under `com.lumio`, normally split into `api/` (controllers, DTOs, and the services other modules call), `domain/` (rules, no adapters) and `infrastructure/` (JPA, external clients). `ModuleArchitectureTest` enforces:

- No module reads another module's `domain` or `infrastructure`; cross-module calls go through its `api` package.
- No cycles between modules, `domain` never depends on `api`/`infrastructure`/`common.web`, and `common` never depends on a product module.
- A class with `@Transactional` methods must not be `final`.
- A new module must be added to the `MODULES` set in that test, or its boundaries go unchecked.

The package tree does not fully match the module list:

- `reminders` holds only `package-info.java`; reminders live in `applications/reminders`. Operator-checked public hiring contacts live in `company` (`PublicHiringContactService`); the published-contacts search, suppression list and opt-out live in `contacts`.
- Eligibility and scoring rules are in `matching/domain`, called through `matching/api/MatchService`. Their input and output types are in `common/matching`, and skill names come from `common/skills/SkillCatalog`.
- Preferences (employment type, work mode, location) must never affect eligibility.
- `admin`, `feedback`, `metrics`, `applications/reminders` and `jobs/analysis` keep classes outside the three-layer split.
Request conventions:

- Sessions are server-side `HttpSession` for password, Google and LinkedIn sign-in. LinkedIn (`openid email` only) never proves an address or links to a registered email by itself; its departures from the standard (no PKCE, no nonce) are handled in `auth/infrastructure/OidcClientConfig`. Controllers take `@AuthenticationPrincipal UserDetails`, whose username is the email, and pass it to the service. The service resolves the owner UUID (`AccountIdentityService.requireUserId`) and scopes repository queries to it.
- Everything not explicitly permitted in `auth/infrastructure/SecurityConfig` requires authentication. State-changing requests need `X-CSRF-TOKEN`. CORS allows only GET, POST, PUT, DELETE and OPTIONS.
- An administrator is an allowlisted (`LUMIO_ADMIN_EMAILS`) account whose address is proven. `SecurityConfig.ADMIN_PATHS` (`/api/v1/admin/**`, `/api/v1/contacts/admin/**`) are refused in the security chain to everyone else, unknown paths included; controllers also call `AdminAuthorizationService.requireAdmin`. Put new admin endpoints under those paths. The frontend shows `/admin` and its nav link only when `/api/v1/auth/me` says `admin: true` (`components/admin/admin-gate.tsx`).
- Expected failures throw `common.error.ApiException` with a code from `ErrorCodes` and a fixed client-safe detail; responses are RFC 9457 problem JSON.
- Add a `PiiRedactor` rule and test for any new class of sensitive data.
- JSON is Jackson 3 (`tools.jackson.*`), not `com.fasterxml.jackson.databind`.

Cross-file flows:

- **Search**: `JobSearchRepository` filters and pages in SQL; eligibility and best match are computed in `CandidateJobsService` from each listing's stored analysis (`jobs.analysis`, trusted only when `requirements_version` is the current version; otherwise analysed again), loading whole rows only for the page returned. Stored requirement columns come from `JobRequirementsIndexer`, so bump `JobDescriptionAnalysisService.VERSION` when extraction changes. Search scores are kept in memory per candidate (`SearchScores`). The dashboard's best matches come from the precomputed `/matches` list, never from scoring every listing on request.
- **Jobs**: at startup `JobSourceStartup` imports missing registry boards and approves pending sources of providers listed in `LUMIO_JOB_APPROVED_PROVIDERS` (the operator's decision, audited; never overrides a person's review). `IngestionRunService` polls every minute and syncs due sources on a small worker pool (history, database lock leases renewed by a heartbeat; tests set `lumio.jobs.sync-concurrency=0` to run inline) → `JobIngestionService` fetches through a `JobSourceAdapter` (company boards Greenhouse, Lever, Ashby, SmartRecruiters, Workable, Recruitee, Personio and the unofficial Workday, Keka, Zoho Recruit and Oracle readers, which skip sites marked `noindex`; multi-employer feeds Jobicy, Remote OK and the keyed Adzuna and Jooble searches, which must be credited with a link back) only for sources whose policy review is approved → `JobNormalizationService` → `JobDeduplicationService`. Never mark a source approved on the founder's behalf; see `docs/job-sources.md`. The board search (`BoardCrawlService`, Common Crawl index) only adds pending sources, boards with software roles for freshers first; an administrator starts it, and `BoardCrawlSchedule` starts it daily for the platforms in `LUMIO_JOB_APPROVED_PROVIDERS` only (`LUMIO_BOARD_CRAWL_SCHEDULE_DAYS`, 0 turns it off). `CompanyInfoTask` caches an employer's logo from its own site and Wikidata facts matched by its official website (`company/api/CompanyInfoService`); nothing is guessed. Job pages without `JobPosting` data are read by `CareersPageReader` through `AiGateway.generateForPlatform` (public page text only, title and place kept only when the page shows them, each page asked once). One canonical job row can have several source references. User-imported links are private to their owner and are never fetched. Job cards are scored at read time by `CandidateJobsService` calling `MatchService`.
- **Apply Jobs** (`/api/v1/matches`): `MatchRefreshService` precomputes labelled matches into `job_matches` (full when facts or settings change or daily, incremental for listings analysed since the last refresh) through `common/tasks` (`TaskQueue`, `TaskWorker`; modules implement `TaskHandler`, with `interactive()` for work someone is waiting for on a page; a queued task starts when its transaction commits; tests set `lumio.tasks.workers=0` and call `drain()`). A profile save (`CandidateFactsChanged`) and a sync that changed listings enqueue refreshes. `MatchListService` shows the stored list at once (`readyToShow`; `status.updating` while new listings are scored behind it), reads Matches from the table and scores Saved and Hidden on read. With no level chosen it shows students and freshers only fresher-friendly Matches, always saying how many were left out; that is a view and never affects scores or eligibility. Changing `TitleAliases` needs a new `JobDescriptionAnalysisService.VERSION`. See `docs/job-outreach.md`.
- **Contacts** (published only): `ContactDiscoveryService` finds an address for one listing from the listing itself, the employer's own site (`PublicPageReader` over `WebPageFetcher`, a few pages, cached per employer) and operator records, never by guessing, mail-server probing or name searches, and never from job boards. An `EmailFinder` provider (none is built; each needs the founder's approval) may only point at a page on the employer's own site, and an address is kept only if Lumio reads that page and finds it there. The UI never calls an address verified. `suppression_list` holds SHA-256 hashes only; a suppressed address is never returned or stored. `/api/v1/opt-out` is public (signed tokens, `LUMIO_OPT_OUT_SECRET`). `company` reaches `contacts` only through the `ContactAddressRemoved` event. After a match refresh (`MatchesRefreshed`), `ContactPrefetchService` runs the same search ahead of time for each candidate's best `LUMIO_CONTACTS_PREFETCH_TOP` matches, and every ten minutes for up to `LUMIO_CONTACTS_PREFETCH_EMPLOYERS` employers with open listings, reading an unknown website from the employer's own board page (`EmployerBoardPage`); Apply Jobs reads the `company_contact_presence` view (owned by `contacts`) to offer Draft email only where an address is known. See `docs/job-outreach.md`.
- **Resume**: file validation → private object storage (local or S3) with upload intents and a cleanup outbox → deterministic extraction → candidate review → explicit confirmation promotes facts to the profile. Matching uses only confirmed facts. The `/resume` page edits one section at a time, suggests fixed-rule wording fixes (`CvPolisher`, no AI, never a new fact) and prints the confirmed CV in a design (`CvLook`: looks only, never words). See `docs/resume-extraction.md`.
- **Outreach AI**: only through `ai/api/AiGateway`, with one configured provider (Groq or Gemini), `LUMIO_AI_ENABLED`, that provider's review flags and per-request consent. Output passes `outreach/domain/DraftGuard` (drafts written on request) or `outreach/domain/Grounding` (styled emails and referral requests, `ReferralRequestWriter`), or a template is used. Emails say why to hire the candidate and why the role fits, from confirmed facts and the listing's duties; a quoted duty never counts as a skill the candidate has. The recipient is never sent to the model. Never set review flags for the founder.
- **Outreach drafting**: `DraftBatchService.batch` holds one credit per listing and queues an `OUTREACH_DRAFT` task; the task writes the email (`StyledDraftWriter`, `StyledTemplates`; a template is shown before the contact search, the model writes after it), runs the contact search, and either marks it `READY` and spends the credit or leaves it `NEEDS_USER` and hands the credit back. `POST /outreach/prepare` starts that search while the candidate chooses a style, so the draft finds the employer's site already read. The browser keeps the emails in `lib/outreach-store.ts`, shared by Apply Jobs and Outreach and reset on sign-in. `EmailDraftService` covers addresses, rewrites, retry, mark sent and close. Changes reach the browser after commit over `OutreachStream` (server-sent events, single instance). `contacts` reaches `outreach` only through the `AddressSuppressed` event. See `docs/job-outreach.md`.
- **Sending** (Gmail, send-only): the `gmail` module connects a candidate's Gmail with its own OAuth flow (`GmailConnections`: state + PKCE in the session, scopes `openid email gmail.send` only, any other granted scope is refused and revoked; tokens sealed with AES-GCM under `LUMIO_TOKEN_ENCRYPTION_KEY`, old keys in `LUMIO_TOKEN_ENCRYPTION_OLD_KEYS`). `outreach/api/EmailSendService` queues only the drafts the candidate clicked Send for (`email_sends`, `email_send_queues`) and a `GMAIL_SEND` task sends one at a time with random spacing, a daily limit and a cross-user per-recipient cap, rechecking suppression just before each send. Any Gmail problem pauses the candidate's queue; an outcome Lumio can't confirm is never retried on its own. The candidate's CV (`resume/api/CvFileService`) goes with an email unless they turn it off (`attach_cv`); if it is missing, over 2.5 MB, replaced since the click or unreadable, the email is held back, never sent without it. A sent application email tracks the job as applied (`ApplicationTracking` → `ApplicationService.recordEmailSent`, never moving a later stage back). `FollowUpService` writes at most two follow-ups to a sent email, only when the candidate asks and after a wait; each is a draft with `follow_up_to` set, sent with the first email's Gmail `threadId`, and excluded from "one email per listing" queries. Every email carries RFC 8058 one-click unsubscribe (`/api/v1/opt-out/one-click`, CSRF-exempt, token-gated). Never send without the candidate's click and never add a Gmail read scope without the founder's approval. Account deletion revokes the grant at Google (`AccountDeleting` event). See `docs/gmail-sending.md`.
- **Job alerts** (`alerts`, `LUMIO_ALERTS_ENABLED`): new Strong and Good matches by email, daily or weekly. Off until the candidate turns them on, only to a proven address, only when something is new, never the same listing twice. `JobAlertService.send` records what goes out before sending, so a crash never repeats an email. No tracking; every email has a one-click stop (`/api/v1/job-alerts/one-click`, CSRF-exempt, token-gated; a GET changes nothing). See `docs/job-alerts.md`.
- **CV for one job**: `resume/api/TailoredCvService` orders confirmed facts for a listing (`resume/domain/CvTailor`) and prints them (`CvPdfWriter`, `CvDocxWriter`). It only moves things: never add, reword or drop a fact, and name missing skills beside the CV, not in it. Nothing is stored. See `docs/tailored-cv.md`.
- **Application forms**: `profile/api/ApplicationAnswersService` keeps the answers candidates type or choose to keep (`application_answers`, `saved_answers`); personal, health, identity-document and consent questions are refused (`FormQuestion.isPrivate`, mirrored in `extension/src/match.js`: change both). The browser extension in `extension/` (Manifest V3, no build step for development) reads a Greenhouse, Lever or Ashby form only when its icon is clicked, fills what the candidate leaves ticked and never submits. It signs in with `extension_keys` through its own security chain (`SecurityConfig.extensionFilterChain`), which accepts only that key and only under `/api/v1/extension/**` (the `autofill` module). Never add LinkedIn, an always-on content script, or a submit. See `docs/autofill.md`.
- **Account data**: a new table holding candidate data must be added to `auth/api/AccountDataService` (export and deletion).
- Frontend API clients must send the CSRF token on every non-GET request, body or not.
- `npm run e2e` (Playwright) needs the running stack; see `docs/runbook.md`.

Schema changes are new `V<n>__snake_case.sql` files in `backend/src/main/resources/db/migration`; never edit an applied one. Hibernate only validates. Add or update a migration test under `backend/src/test/java/com/lumio/db`.

Spring imports the root `.env` when run from `backend/`. New settings go in `application.yml` and `.env.example`.

## Frontend architecture

- Signed-in pages are under `app/(app)/` and share one layout; auth pages sit directly under `app/`.
- Pages show their last copy at once on return (`lib/page-cache.ts`, memory only, cleared on sign-in). Long pages are split with `components/common/section-tabs.tsx`; keep new admin tools inside its five sections.
- All backend calls go through `lib/*-api.ts`, which send `credentials: "include"` and the cached CSRF token from `lib/auth-api.ts`. The API origin is `NEXT_PUBLIC_API_BASE_URL` (default `http://localhost:8080`).
- Tests run on Node's built-in runner with type stripping, against `lib/` logic with a stubbed `fetch`. Modules they import must use relative paths with `.ts` extensions (not `@/`).
- `npm test` lists test files explicitly in `package.json`; add new test files there or they will not run.
- `next.config.ts` enables `cacheComponents` and `partialPrefetching`. With `LUMIO_API_PROXY_ORIGIN` set at build time it passes `/api`, `/oauth2` and `/login/oauth2` on to the API, so both share one address (`lib/api-proxy.ts`).
- `/privacy` and `/terms` state what the code does with people's data (retention, AI, Gmail, hosting companies). Change them, and the date in `lib/legal.ts`, with any feature that makes a statement untrue.

## Browser extension

`extension/src` is loaded as it is for development (`chrome://extensions`, Load unpacked) with `LUMIO_EXTENSION_ENABLED=true`. `cd extension && npm test` runs its rules; `npx playwright test e2e/extension.spec.ts` from `frontend/` runs the real extension against copies of the three forms and needs no stack. `npm run build -- --api <origin> --app <origin>` writes a release to `extension/dist`.

## Page renderer

`crawler/` is an optional Python 3.12 worker (Playwright, FastAPI, Scrapy). It renders JavaScript careers pages for `jobs/infrastructure/PageRenderer`; rendering only renders, and robots.txt, address checks and spacing for it stay in `WebPageFetcher`. It also crawls one careers site per request with Scrapy (`lumio_crawler/site_crawl.py`) for `jobs/infrastructure/SiteCrawler`, which `CareersPageAdapter` uses when a careers page links more than 25 openings or yields none directly. The crawl enforces robots.txt itself (`StrictRobotsTxt`: a robots.txt the site can't serve allows nothing), stays on the site, refuses non-public addresses and waits at least the crawl delay the backend passes; `WebPageFetcher.crawl` checks the start page before and every returned page after. Never add stealth, fingerprinting or CAPTCHA handling to it. Tests: `cd crawler && pytest` (needs `python -m playwright install chromium` for the browser tests). Start it with `docker compose --profile crawler up -d crawler`.

## Further docs

`docs/architecture/` (API contract, data, modules, logging, frontend), `docs/deployment.md`, `docs/test-hosting.md` (Vercel and Render), `docs/google-oidc.md`, `docs/linkedin-oidc.md`. Record major dependency upgrades in `docs/dependencies.md`.
