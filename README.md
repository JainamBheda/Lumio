# Lumio

Privacy-conscious job discovery and application workspace for Indian students and fresh graduates.

This repository includes identity (email/password and optional Google or LinkedIn OpenID Connect sign-in), candidate profile onboarding, private resume file management, permitted job discovery, application tracking, in-app reminders, published-only contact provenance with recipient opt-out, and outreach emails the candidate approves and sends from their own Gmail (send-only permission, one click per send, throttled).

## Layout

- `backend/` — Java 21, Spring Boot, Maven
- `frontend/` — Next.js, TypeScript
- `docs/architecture/` — architecture notes
- `.cursor/rules/Lumio.mdc` — product and engineering rules

## Prerequisites

- Java 21
- Node.js 26
- Docker, for PostgreSQL

Docker is required to boot the API and to run the backend integration test. Unit tests do not need it.

## Database

```bash
docker compose up -d
```

PostgreSQL 18 listens on port 5432. Database, user, and password default to `lumio`. Mailpit listens on SMTP 1025 and its UI on 8025 for local auth emails. Override both services with a root `.env` file. Copy `.env.example` and change the password before sharing a machine.

Flyway owns the schema and applies `backend/src/main/resources/db/migration` on application startup. Hibernate only validates it (`ddl-auto: validate`, including the `prod` profile). See [docs/architecture/data.md](docs/architecture/data.md) for migration naming and apply commands. `./mvnw verify` runs the Testcontainers migration tests and requires Docker.

## Backend

```bash
cd backend
./mvnw test
./mvnw spring-boot:run
```

On Windows, use `mvnw.cmd`. The API listens on port 8080.

- Health: `GET /api/v1/health`
- OpenAPI: `GET /api/v1/openapi`
- Swagger UI: `GET /api/v1/docs`
- Process health: `GET /actuator/health` (SMTP health is off by default; set `LUMIO_MAIL_HEALTH_ENABLED=true` to include it)
- Identity: register, login, logout, session details, and password reset under `/api/v1/auth`; Google and LinkedIn OIDC sign-in start at `/oauth2/authorization/google` and `/oauth2/authorization/linkedin`
- Candidate profile: `GET` and `PUT /api/v1/profile/me` save private onboarding details and progress
- Resume: authenticated `GET`, `POST`, `PUT`, `DELETE /api/v1/resume/me` and `GET /api/v1/resume/me/download`; accepts validated PDF/DOCX files only
- Jobs: authenticated search and detail under `/api/v1/jobs`; save and unsave jobs with `PUT` and `DELETE /api/v1/jobs/{id}/saved`; manually import a public link at `POST /api/v1/jobs/imports` (Lumio does not fetch the supplied URL)
- Job analysis: `GET /api/v1/jobs/{id}/analysis` returns conservative, versioned fields with evidence and confidence; unknown fields stay null
- Applications: candidate-owned tracking under `/api/v1/applications` with stage history, and private in-app reminders under `/api/v1/reminders`
- Resume readiness: `GET /api/v1/resume/me/readiness` returns a transparent completeness checklist, not a hiring prediction
- Contacts: operator-checked public hiring records with source URLs appear from `GET /api/v1/contacts?company=...`. Operators can also run a published-only search for a listing in Admin: addresses the employer published in the listing or on its own site, each with its source. Nothing is guessed, probed or looked up by name. Anyone can stop email to their address at `/opt-out` (set `LUMIO_OPT_OUT_SECRET` in production). See [docs/job-outreach.md](docs/job-outreach.md)
- Feedback and metrics: `POST /api/v1/feedback` records candidate match ratings; `/api/v1/metrics/me` returns account-only totals
- Outreach: choose Draft email on a job in Apply Jobs (offered where the employer published a hiring address; Lumio looks for one for each candidate's best matches in the background) and Lumio drafts the email in the background (`POST /api/v1/outreach/batches`) in one of five styles, to an address the employer published, from confirmed facts only (a template, or Groq or Gemini when switched on and consented, checked against those facts), with live progress. A credit is spent only when an email is ready. Cover letters and notes are still written on request under `/api/v1/outreach/drafts`. Nothing is sent while drafting: the candidate sends each email from their own Gmail with a click (send-only permission, throttled; see [docs/gmail-sending.md](docs/gmail-sending.md)), opens it in their own mail app, or copies it. See [docs/job-outreach.md](docs/job-outreach.md#drafting-phase-4)
- Job alerts: new matches by email, daily or weekly, for candidates who turn them on (`LUMIO_ALERTS_ENABLED`). See [docs/job-alerts.md](docs/job-alerts.md)
- CV for one job: `GET /api/v1/resume/me/tailored` orders the confirmed CV for a listing, as a preview, PDF or Word file. It never adds or rewords anything. See [docs/tailored-cv.md](docs/tailored-cv.md)
- Application forms: candidates keep the answers forms ask for under `/api/v1/application-answers`, and the browser extension in [extension/](extension) fills Greenhouse, Lever and Ashby forms with them when they click it. It never submits. See [docs/autofill.md](docs/autofill.md)
- Matching profile and credits: `/api/v1/profile/me/match-profile` (years, seniority and achievements derived from the confirmed resume, plus the candidate's changes) and `/api/v1/credits/me` (15 free credits; one is used when an outreach draft is ready). The Apply Jobs plan is in [docs/job-outreach.md](docs/job-outreach.md).
- Apply Jobs: precomputed, labelled matches under `/api/v1/matches` (Matches, Saved and Hidden tabs, filters, keyset paging); refreshed in the background after profile changes and syncs
- Admin: source health and aggregate beta metrics are available under `/api/v1/admin/**` only to emails in `LUMIO_ADMIN_EMAILS`; the workspace is at `/admin`

Operations are in [docs/runbook.md](docs/runbook.md), the [security review](docs/security-review.md) and [analytics](docs/analytics.md). Job boards are managed on `/admin`; the registry, policy review record and API limits are in [docs/job-sources.md](docs/job-sources.md). Optional public job sources can also be configured with `LUMIO_JOB_SOURCES` as semicolon-separated `PROVIDER|board-id|company-name|terms-reviewed` entries. Only configure boards after reviewing their terms; only `true` entries sync. Greenhouse, Lever, and Ashby boards are supported. Candidates can add their own links, which remain private and are never scraped. No job records, contacts, or employers are seeded.

Browser sessions use an HttpOnly `JSESSIONID` cookie (`SameSite=Lax`; `Secure` in prod). State-changing requests require an `X-CSRF-TOKEN` header; fetch the token from `GET /api/v1/auth/csrf`. Auth endpoints are rate limited by client address. See [docs/architecture/api.md](docs/architecture/api.md) for the full contract.

Resume objects use private local storage at `backend/var/resumes` in development. Configure a private S3-compatible bucket for production with `LUMIO_RESUME_STORAGE_PROVIDER=s3`, the bucket and region variables in `.env.example`, and backend IAM credentials. The app never returns public or presigned object URLs. Malware scanning is marked `NOT_CONFIGURED` until a scanner is connected.

`./mvnw verify` also runs the PostgreSQL integration test and the ArchUnit module-boundary tests. The integration test starts a `postgres:18` container with Testcontainers. Backend logs are one JSON object per line with request trace ids and PII redaction; see [docs/architecture/logging.md](docs/architecture/logging.md).

### Google sign-in

Google OpenID Connect sign-in is optional and identity-only: it uses the
`openid`, `email`, and `profile` scopes and does not grant access to Google APIs
for jobs or profile data. Create a Web application OAuth client in Google Cloud
Console, register the exact redirect URI, and set `LUMIO_GOOGLE_CLIENT_ID`,
`LUMIO_GOOGLE_CLIENT_SECRET`, `LUMIO_GOOGLE_REDIRECT_URI`,
`LUMIO_GOOGLE_ISSUER`, `LUMIO_GOOGLE_LINK_TOKEN_MINUTES`, and
`LUMIO_AUTH_BASE_URL` as shown in `.env.example`. Keep the client secret out of
source control. Console setup, validation, and account-linking rules are in
[docs/google-oidc.md](docs/google-oidc.md).

### LinkedIn sign-in

LinkedIn OpenID Connect sign-in is optional and identity-only, with the `openid`
and `email` scopes. Set `LUMIO_LINKEDIN_CLIENT_ID`,
`LUMIO_LINKEDIN_CLIENT_SECRET`, and `LUMIO_LINKEDIN_REDIRECT_URI`. Setup,
account rules, and where LinkedIn differs from Google are in
[docs/linkedin-oidc.md](docs/linkedin-oidc.md).

## Frontend

```bash
cd frontend
npm ci
npm test
npm run dev
```

The app serves a responsive marketing page at `http://localhost:3000`, a
development workspace at `/dashboard`, `/jobs` (Apply Jobs; full search at `/jobs/search`), `/resume`, `/applications`,
`/outreach`, `/settings`, and `/admin`, and real identity forms at
`/register`, `/login`, `/forgot-password`, and `/reset-password`. The resume page has private upload, replace, download, and delete flows. No sample candidate data is loaded. See
[docs/architecture/frontend.md](docs/architecture/frontend.md) for the route map,
design tokens, auth client behavior, and placeholder policy.

The repository includes multi-stage Dockerfiles, CI verification, and beta
deployment gates in [docs/deployment.md](docs/deployment.md). From `backend/`,
Spring optionally imports the ignored root `.env` file. Keep Gemini review flags
false until the relevant data and privacy reviews are complete.

## Versions

Recorded in [docs/dependencies.md](docs/dependencies.md).
