# API

Base path: `/api/v1`. OpenAPI: `/api/v1/openapi`. Swagger UI: `/api/v1/docs`.

## Foundation route

| Method | Path | Response |
| --- | --- | --- |
| GET | `/api/v1/health` | `{ "status": "up", "service": "lumio-backend", "version": "v1" }` |

Process probes stay on Spring Boot Actuator at `GET /actuator/health`. Details are never exposed. Every response carries `X-Request-Id`; the same value appears in logs and in the error response as `traceId`.

## Authentication

All routes are under `/api/v1/auth`. Request bodies are JSON. Password reset responses are identical for unknown and existing addresses. Registration is not: it reports an existing address so the user can sign in.

| Method | Path | Request | Success |
| --- | --- | --- | --- |
| GET | `/csrf` | — | `{ "token": "..." }`; also sets readable `XSRF-TOKEN` cookie |
| POST | `/register` | `{ "email", "password" }` | `201` `{ "status": "authenticated" }`; sets `JSESSIONID`. `409` `EMAIL_ALREADY_EXISTS` for a registered address |
| POST | `/login` | `{ "email", "password" }` | `200` `{ "status": "authenticated" }`; sets `JSESSIONID` |
| POST | `/logout` | — | `204` |
| GET | `/me` | — | `200` `{ "authenticated": true, "email": "..." }` or `401` |
| POST | `/password-reset/request` | `{ "email" }` | `202` `{ "message": "If an account exists, password reset instructions have been sent." }` |
| POST | `/password-reset/confirm` | `{ "token", "password" }` | `200` `{ "status": "password-updated" }` |

There is no email verification step. Ownership of an address is recorded only by a password reset or Google sign-in, and admin routes require it in addition to the `LUMIO_ADMIN_EMAILS` allowlist. A password reset also retires outstanding tokens and ends the account's existing sessions (tracked in process, like the sessions themselves).

Passwords must be 12–128 characters and include at least one letter and one digit. Emails are normalized to lowercase and trimmed. Invalid credentials return `401` with code `UNAUTHORIZED` and detail `The email or password is incorrect.` Invalid or expired tokens return `400` with code `TOKEN_INVALID` and detail `The link is invalid or has expired.`

### Session, CSRF, and rate limits

- Sessions are server-side `HttpSession` objects. `JSESSIONID` is `HttpOnly`, `SameSite=Lax`, and `Secure` in the `prod` profile.
- CSRF uses `CookieCsrfTokenRepository.withHttpOnlyFalse()` with Spring Security's XOR masking. `GET /api/v1/auth/csrf` returns the masked token for the `X-CSRF-TOKEN` header while the raw token stays in the readable `XSRF-TOKEN` cookie. Missing or mismatched tokens return `403` with code `FORBIDDEN`.
- Process-local fixed-window limits apply per client address: 5 login attempts / 15 min, 3 registration or reset requests / 60 min, and 10 token confirmations / 60 min. Exceeding a limit returns `429` with code `RATE_LIMITED` and a `Retry-After` header. Multi-instance deployments should replace the in-memory limiter with a shared store.
- Password reset tokens live 60 minutes by default. They are 256-bit random values stored only as SHA-256 digests, consumed once under a database lock, and never logged.

### Google OpenID Connect

OAuth endpoints are served by Spring Security outside `/api/v1`. Browser
sign-in starts at `GET /oauth2/authorization/google`; Google returns to
`GET /login/oauth2/code/google`, which must match `LUMIO_GOOGLE_REDIRECT_URI`
and the URI authorized in Google Cloud Console. Scopes are limited to `openid`,
`email`, and `profile`.

| Method | Path | Request | Success |
| --- | --- | --- | --- |
| GET | `/oauth2/authorization/google` | — | `302` to Google; starts the authorization-code flow |
| GET | `/login/oauth2/code/google` | Google callback | `302` to `LUMIO_AUTH_BASE_URL`; establishes `JSESSIONID` |
| POST | `/api/v1/auth/google/link/start` | `{ "password" }` | `202` with a fixed message; requires an authenticated session and the current password |

Successful and rejected attempts redirect under `LUMIO_AUTH_BASE_URL` to
`/dashboard` (success), `/login?oidc=link-required`, `/login?oidc=failed`, or the
linking equivalents under `/settings` (`linked`, `link-required`, `failed`).
While the Google credentials are placeholders, the start URL redirects to
`/login?oidc=unavailable` (or `/settings?oidc=unavailable`) instead of to Google.
The link token stays in the server-side `HttpSession`; it is never returned in
a response or URL. Only its SHA-256 digest is stored in `oidc_link_requests`,
with a default 10-minute expiry and one-time consumption. Issuer, audience,
signature, expiry, state, and nonce are checked before an account is created or
linked. Console setup and account rules are in
[docs/google-oidc.md](../google-oidc.md).

### LinkedIn OpenID Connect

The same flow with the `openid` and `email` scopes, at
`GET /oauth2/authorization/linkedin`, `GET /login/oauth2/code/linkedin` and
`POST /api/v1/auth/linkedin/link/start`. Its redirects carry `provider=linkedin`
next to `oidc`, for example `/login?oidc=link-required&provider=linkedin`; a
redirect without `provider` is about Google. LinkedIn supports neither nonce nor
PKCE, a registered email is never linked without the password, and an account made
with LinkedIn has no proven address. See [docs/linkedin-oidc.md](../linkedin-oidc.md).

## Candidate profile

| Method | Path | Request | Success |
| --- | --- | --- | --- |
| GET | `/api/v1/profile/me` | — | Current account's profile and completeness |
| PUT | `/api/v1/profile/me` | JSON profile fields and `savedStep` | Saved profile and completeness |

The authenticated session determines the owner. Profile writes are CSRF protected. Optional institution and location can be left `null`; no sensitive demographic details are requested.

### Matching profile

| Method | Path | Request | Success |
| --- | --- | --- | --- |
| GET | `/api/v1/profile/me/match-profile` | — | Target titles, skills with months used, experience, seniority, locations, work modes and achievements |
| PUT | `/api/v1/profile/me/match-profile` | `{ targetTitles, skills, experienceMonths, seniority, locations, workModes, hiddenAchievements, addedAchievements }` | The saved matching profile |

Values are derived from candidate-confirmed resume facts on every read; only the candidate's changes are stored (`candidate_profiles.match_overrides`). `experience.months` excludes internships (`internshipMonths`) and is `null` when the dated roles don't allow a total. A `null` `experienceMonths` or `seniority`, or one equal to the derived value, keeps the derived value. `seniority` is `STUDENT`, `ENTRY`, `JUNIOR`, `MID` or `SENIOR`; `workModes` are `ONSITE`, `HYBRID`, `REMOTE`; `hiddenAchievements` are 12-character ids from the GET response. Target titles and work modes are the same fields as the onboarding profile. Matching reads this profile, so a save changes job scores immediately.

## Credits

| Method | Path | Request | Success |
| --- | --- | --- | --- |
| GET | `/api/v1/credits/me` | — | `{ plan, balance, held, available, recent }`; the first read grants the free plan's credits once |
| POST | `/api/v1/admin/credits/grants` | `{ email, amount (1–1000), reason, reference }` | The account's balance; repeating a `reference` for the same account changes nothing |

`held` credits are reserved for drafts still being written; `available = balance − held`. Work that needs a credit fails with `402 INSUFFICIENT_CREDITS` when none is available. See [job-outreach.md](../job-outreach.md#credits).

## Apply Jobs

| Method | Path | Request | Success |
| --- | --- | --- | --- |
| GET | `/api/v1/matches` | Query: `tab` (`MATCHES`, `SAVED`, `HIDDEN`), `role`, `location`, `workMode`, `posted` (1, 7, 30), `level` (`INTERN`…`SENIOR`, `FRESHER`, `ANY`; left out, Matches shows students and freshers only fresher-friendly listings), `sort` (`BEST`, `RECENT`), `cursor`, `limit` (1–50, default 20) | `{ items, nextCursor, counts: { matches, saved, hidden }, status: { hasSkills, hasTargetTitles, scoreVersion, defaultLevel, aboveLevel, unknownTitles } }` |
| POST | `/api/v1/matches/refresh` | — | `{ outcome, matches }`: `FULL`, `INCREMENTAL` or `CURRENT` |
| PUT, DELETE | `/api/v1/matches/{jobId}/hidden` | — | `204`; hiding a saved listing unsaves it |
| POST | `/api/v1/matches/saved` | `{ jobIds }` (1–50) | `{ saved }`, the number newly saved; hidden ones are unhidden |
| GET, PUT | `/api/v1/profile/me/checklist` | PUT `{ dismissed }` | `{ resumeConfirmed, dismissed }` |

Each item has the listing (title, company, location, work mode, type, level, posted, status, source links,
`lastVerifiedAt`), `saved`, `hidden`, `score`, `label` (`STRONG`, `GOOD`, `FAIR` or `null`), `eligibility`,
`signals` (`title`, `experience`, `skills`, each with `fit` and a `detail` sentence), `matchedSkills`,
`missingSkills` and `explanation`. Matches are precomputed and include only labelled listings; Saved and Hidden are
scored when read and ignore `sort`. A cursor of the wrong kind (a best-match cursor on a newest-first list, or the reverse) is refused with `400`. Counts honour the
filters. See [job-outreach.md](../job-outreach.md#apply-jobs-phase-2).

## Resume files

| Method | Path | Request | Success |
| --- | --- | --- | --- |
| GET | `/api/v1/resume/me` | — | Current account's resume metadata, or `404` when absent |
| POST | `/api/v1/resume/me` | `multipart/form-data` field `file` | `201` metadata for the first resume |
| PUT | `/api/v1/resume/me` | `multipart/form-data` field `file` | `200` metadata after replacement |
| GET | `/api/v1/resume/me/download` | — | Authenticated attachment stream; `private, no-store`, `nosniff` |
| DELETE | `/api/v1/resume/me` | — | `204`; object deletion is retried from a durable cleanup queue |

The server derives the owner from the authenticated session and accepts only a parsed, unencrypted PDF or a bounded, structurally validated DOCX. A user has one active file; replacement does not switch metadata until the new object is stored. Uploads are limited per account (`LUMIO_RESUME_UPLOAD_LIMIT` within `LUMIO_RESUME_UPLOAD_WINDOW`). Errors use `INVALID_RESUME_FILE`, `FILE_TOO_LARGE`, `RATE_LIMITED`, `RESUME_ALREADY_EXISTS`, `RESUME_NOT_FOUND`, or `RESUME_STORAGE_UNAVAILABLE` as applicable.

The metadata response contains the sanitized original filename, type, size, timestamps, storage provider, availability, and malware-scan status. Resume bytes never appear in API error responses or logs. Storage keys and public or presigned URLs are never returned. `NOT_CONFIGURED` explicitly means malware scanning is not active; it is not a clean scan result.

`GET /api/v1/resume/me/readiness` returns a weighted completeness checklist based only on candidate-confirmed resume facts. Its percentage is an internal completeness heuristic, not an ATS score or hiring prediction.

## Jobs, applications, and outreach

- `GET /api/v1/jobs` returns `{ items, total, page, size, truncated }`. Filters: `query` (full text, title and company), `location`, `employmentType`, `workMode`, `source`, `postedWithinDays`, `experienceMax`, `graduationYear`, `eligibility`. `sort` is `NEWEST` (default), `VERIFIED`, `TITLE` or `BEST_MATCH`; `size` is 1 to 50. Listings that state no experience or batch requirement are kept by those filters. Eligibility filtering and best match are computed per candidate over at most 20,000 listings, with `truncated` set beyond that. `GET /api/v1/jobs/saved` includes closed listings. `GET /api/v1/jobs/{id}` returns the listing and provenance. `GET /api/v1/jobs/saved`, `PUT /api/v1/jobs/{id}/saved`, and `DELETE /api/v1/jobs/{id}/saved` manage private saved jobs.
- `GET /api/v1/jobs/{id}` returns `{ job, description, compensation, company, hasContact }`; `hasContact` says whether the employer has a published address the reader may write to (null inside an application).
- `POST /api/v1/jobs/imports` stores a candidate-entered public URL and listing details without fetching the page. The record is visible only to its owner. `GET /api/v1/jobs/{id}/analysis` returns versioned, evidence-backed deterministic extraction.
- Job cards report three things separately. `eligibility` (`ELIGIBLE`, `POTENTIALLY_ELIGIBLE`, `NOT_ELIGIBLE`, `INSUFFICIENT_DATA`) comes from `eligibilityChecks` on graduation year, experience, degree and required skills, each `PASS`, `FAIL` or `UNKNOWN` with a reason and listing evidence; a skill missing from a resume is `UNKNOWN`, not `FAIL`. `preferenceChecks` (employment type, work mode, location) never affect eligibility. `compatibilityScore` is `null` when there is too little to compare, and comes with `scoreBreakdown`, `missingData`, `skillEvidence`, `matchLabel`, `signals` and `scoreVersion` (`match-v4`). Weights are set by `lumio.matching.weights.*` and labels by `lumio.matching.labels.*`.
- Job analysis (`job-analysis-v6`) separates `requiredSkills`, `preferredSkills` and `mentionedSkills`, and is cached in process by listing content and schema version.
- `GET /api/v1/resume/me/readiness?jobId=` returns a `readiness-v1` report over confirmed resume facts: six weighted dimensions with positives, deductions and evidence. `PUT .../dismissals/{key}` hides a recommendation without changing the score; `DELETE .../dismissals` restores them. `POST /api/v1/resume/me/extraction/reopen` lets a confirmed review be corrected.
- Applications include `allowedStages` and `canUndo`; `POST /api/v1/applications/{id}/undo` records a new event that reverses the latest change.
- `GET /api/v1/reminders/notifications` lists due in-app notices, `POST .../{id}/read` dismisses one, and `GET`/`PUT /api/v1/reminders/preferences` turns them off or on. A candidate may hold 100 open reminders and create 30 an hour. Nothing is emailed.
- `GET /api/v1/auth/me` includes `admin`.
- Outreach: `GET /api/v1/outreach/options` says whether AI is available, which provider would receive data and how many AI drafts remain. `POST /api/v1/outreach/drafts` takes `{ jobId, draftType, useAi, consent }` with types `EMAIL`, `COVER_LETTER`, `REFERRAL_REQUEST`, `LINKEDIN_NOTE`, `FOLLOW_UP`; without AI, or when AI fails or returns unsupported claims, a template is returned with a `notice`. A `REFERRAL_REQUEST` uses the candidate's confirmed results too, keeps `[Name]` for the candidate to fill in and includes the listing's address. `POST .../drafts/{id}/regenerate` creates the next version.
- Outreach in batches: `POST /api/v1/outreach/prepare` with `{ jobIds (1–50) }` returns `202` with no body and starts the address search for the first 20 while a style is chosen. `POST /api/v1/outreach/batches` with `{ jobIds (1–20), style, useAi, consent }` returns `202` with `{ batchId, queued: [{ jobId, draftId }], skipped: [{ jobId, reason }] }` (`ALREADY_DRAFTED`, `NO_CREDITS`, `UNAVAILABLE`), or `409` until the resume is confirmed. Drafts carry `style`, `status`, `group` (`IN_PROGRESS`, `READY`, `NEEDS_YOU`, `CLOSED`), `recipient` (`email`, `name`, `role`, `source`, `sourceUrl`, `confidence`), a read-only `footer` with the opt-out link, `errorCode`, `freeRewritesLeft`, `readyAt` and `sentAt`. `PUT .../drafts/{id}/recipient` with `{ email, name }` (`400` for an unusable address, `409` for a suppressed one), `POST .../drafts/{id}/rewrite` with `{ style, useAi, consent }` (`402` once the free rewrites are used and no credit is left), `POST .../retry`, `.../sent`, `.../close`; `GET`/`PUT /api/v1/outreach/style`. `GET /api/v1/outreach/stream` is `text/event-stream` with `draft`, `delta` and `queue` events. See [job-outreach.md](../job-outreach.md#drafting-phase-4).
- Application answers: `GET /api/v1/application-answers` returns the saved answers, what the confirmed CV offers for the empty ones, and answers to other questions. `PUT` saves the usual answers (an empty one is cleared). `POST /api/v1/application-answers/saved` keeps the answer to one question, replacing the one kept for it; `400` for personal, health, identity-document and consent questions, `409` at 100 answers. `DELETE /api/v1/application-answers/saved/{id}` removes one. See [autofill.md](../autofill.md).
- Job alerts: `GET /api/v1/job-alerts` and `PUT /api/v1/job-alerts {frequency: OFF|DAILY|WEEKLY}` (`409` until the account's address is proven or while alerts are off for the server). One-click stop (RFC 8058, public, no CSRF token, token-gated): `POST /api/v1/job-alerts/one-click?t=` (`200`, or `400` for a bad token); `GET` redirects (`303`) to the page with the button. See [job-alerts.md](../job-alerts.md).
- CV for one job: `GET /api/v1/resume/me/tailored?jobId=` returns the confirmed CV ordered for a listing with what changed and what is missing; `GET /api/v1/resume/me/tailored/file?jobId=&format=PDF|DOCX` returns the file, `409` before details are confirmed or when the PDF font lacks a letter. Nothing is stored. See [tailored-cv.md](../tailored-cv.md).
- Resume page: `PUT /api/v1/resume/me/extraction/confirmed` corrects confirmed details in one step (`409` before the first confirmation), `GET /api/v1/resume/me/extraction/suggestions` lists wording fixes without changing anything, and `GET /api/v1/resume/me/designed/file?format=&layout=&accent=` returns the confirmed CV in a design (`409` before confirmation). See [resume-extraction.md](../resume-extraction.md#the-resume-page).
- Browser extension: `GET`, `POST` and `DELETE /api/v1/extension-key` (session and CSRF token as usual) report, create and end the account's key; `POST` returns it once and ends the one before, `409` while `LUMIO_EXTENSION_ENABLED` is off. `/api/v1/extension/**` is signed in by `Authorization: Bearer plx_...` only, has no session, cookie or CSRF token, and accepts cross-origin calls from browser extensions, not web pages: `GET /me`, `POST /form` (your answers with their sources, work countries, saved answers, CV name and the known listing for `pageUrl`), `GET /cv` (the file, as base64; with `?jobId=`, the confirmed CV ordered for that listing), `POST /answers` (keep one), `POST /applied` (record an application the candidate says they sent; an unknown listing is added privately). The key opens nothing else. See [autofill.md](../autofill.md).
- Gmail (send-only): `GET /api/v1/gmail` returns `{ available, connected, reconnect, address, connectedAt }`. `POST /api/v1/gmail/connect` returns `{ url }` for Google's consent page (`409 GMAIL_UNAVAILABLE` when sending is switched off). Google returns to `GET /api/v1/gmail/callback` (public; checks the state and PKCE verifier kept in the session), which redirects to `/settings?gmail=<result>#inbox` with `connected`, `denied`, `missing-scope`, `extra-scope`, `expired`, `unavailable` or `failed`. `DELETE /api/v1/gmail` disconnects and revokes the grant at Google. See [gmail-sending.md](../gmail-sending.md).
- Sending: `GET /api/v1/outreach/sends` returns the queue `{ gmail (OFF, NOT_CONNECTED, RECONNECT, CONNECTED), fromAddress, queued, sentToday, dailyLimit, paused, pauseCode, pauseText, nextAt, cv: { filename, tooLarge } }`. `POST /api/v1/outreach/sends` with `{ draftIds (1–100) }` returns `202` with `{ queued, skipped: [{ draftId, reason }], queue }` (`NOT_READY`, `OPTED_OUT`, `BOUNCED`, `RECIPIENT_LIMIT`, `CV_MISSING`, `CV_TOO_LARGE`), or `409 GMAIL_UNAVAILABLE` / `GMAIL_NOT_CONNECTED`. `POST .../sends/resume` restarts a paused queue. `POST .../drafts/{id}/cancel-send` takes a waiting email out of the queue (`409` once it is going out). `POST .../drafts/{id}/bounced` records a bounce on a sent email. Drafts gain `sentVia` (`GMAIL`, `MANUAL`) and `bouncedAt`, status `SENDING` (group `IN_PROGRESS`) and group `SENT`; `.../sent` (mark sent by hand) needs a `READY` draft, and a `SENDING` draft can't be deleted.
- The CV and follow-ups: `PUT /api/v1/outreach/drafts/{id}/cv` with `{ attach }` sets whether the CV goes with an unsent email (`attachCv`; `cvFilename` once sent). `POST /api/v1/outreach/drafts/{id}/follow-up` returns `201` with the next follow-up to a sent email, ready to check, or `409` before `followUpFrom` or when none may be written. `PUT /api/v1/outreach/drafts/{id}/reply` with `{ replied }` records that the employer answered. Drafts carry `followUpTo`, `followUpNumber`, `followUpsSent`, `followUpFrom` and `repliedAt`. Sending an application email, or marking it sent, tracks the job as applied.
- One-click unsubscribe (RFC 8058, public, no CSRF token, token-gated): `POST /api/v1/opt-out/one-click?t=` suppresses the address (`200`, or `400` for a bad token); `GET` redirects (`303`) to the opt-out page.
- Contacts: `GET /api/v1/contacts?company=` shows records with confidence of at least 0.6 verified within a year. `POST /api/v1/contacts/{id}/reports`; operators use `/api/v1/contacts/admin` and `/admin/reports`. Removal deletes the record and adds the address to the suppression list. A suppressed address can't be recorded again (`409`).
- Contact search (admin only): `GET /api/v1/contacts/admin/jobs?company=` lists public listings, `POST /api/v1/contacts/admin/discover` with `{ jobId }` runs the published-only search and returns each step, the suggestion and other addresses with badges, flags and confidence. `GET /api/v1/contacts/admin/stats?days=30` gives hit rates per step. `PUT /api/v1/contacts/admin/companies/{id}/domain` with `{ domain }` sets the employer's domain; `DELETE` clears it. See [job-outreach.md](../job-outreach.md).
- Opt-out (public, no account; CSRF token still required on POST; rate limited per IP): `GET /api/v1/opt-out?t=` returns `{ valid, suppressed }`. `POST /api/v1/opt-out` with `{ token, deleteData }` returns `{ suppressed, deleted }`, or `400 TOKEN_INVALID`. `POST /api/v1/opt-out/request` with `{ email }` always returns `202` and emails a link when the address may receive one (3 per address per day).
- `POST /api/v1/jobs/{id}/reports` reports a listing; operators resolve under `/api/v1/admin/job-reports`.
- `GET /api/v1/account/export` and `POST /api/v1/account/delete` with `{ confirmation }` (password, or email for Google-only accounts).
- `GET` and `POST /api/v1/applications` list and create candidate-owned records. `PUT` and `DELETE /api/v1/applications/{id}` update an allowed stage or remove a record. Stage changes are retained in application history.
- `/api/v1/reminders` supports candidate-owned in-app reminder creation, listing, snoozing, completion, and deletion. Email notifications are not sent.
- `POST /api/v1/feedback` accepts a candidate-owned match rating. `GET /api/v1/metrics/me` returns only the signed-in candidate's workspace totals.
- `GET /api/v1/admin/job-sources/needs-review` lists public listings held back as possible duplicates; `POST .../needs-review/{jobId}/approve` shows one to candidates. Candidate-submitted listings never take part in provider deduplication.
- Source management under `/api/v1/admin/job-sources`: `GET` (health), `POST` (create), `PUT /{id}`, `POST /import-registry`, `POST /{id}/verify` (one fetch, nothing stored), `POST /{id}/review` (`APPROVED` needs a note of at least 20 characters), `POST /{id}/sync`, `POST /{id}/enable`, `POST /{id}/disable`, `GET /{id}/audit`. Only approved, enabled sources are ingested. See [job-sources.md](../job-sources.md).
- Board search: `GET /api/v1/admin/job-sources/board-search` returns `{ runs, recent, outcomes, limits, schedule }` (`recent` boards carry `softwareListings` and `fresherSoftwareListings`; `schedule` is `{ everyDays, providers }` for the search that starts by itself); `POST` with `{ providers: [...], revalidate }` queues a run (`202`, `409` while one waits or runs, `400` for a provider that isn't a board platform). Sources it adds are pending unless their provider is approved as a whole.
- `GET /api/v1/admin/outreach/operations?days=30` (1 to 365) returns `{ days, since, contacts, drafting, ai, credits }` for the Outreach operations panel. Counts and codes only.
- `GET /api/v1/companies/{companyId}/logo` (signed in) serves the employer's cached icon with an `ETag` (`304` on `If-None-Match`), `Cache-Control: private, max-age=86400`, `nosniff` and a sandboxing CSP; `404` when there is none. Job cards and match cards carry `companyId` and `companyLogo`; the job detail carries `company` (`website`, `hqLocation`, `hqCountry`, `employees`, `employeesAsOf`, `wikidataId`) or null.
- `/api/v1/admin/job-sources` and `/api/v1/admin/metrics` require `LUMIO_ADMIN_EMAILS`. Source operations never include candidate-submitted listings.
- `LUMIO_JOB_SOURCES` configures semicolon-separated `PROVIDER|board-id|company-name|terms-reviewed` entries for `GREENHOUSE`, `LEVER`, or `ASHBY`. Entries sync only when the last field is `true`; no companies or jobs are preloaded.

## Standard error response

All handled failures return `application/problem+json` (RFC 9457) with the same fields:

```json
{
  "type": "https://lumio.app/errors/validation-failed",
  "title": "Validation failed",
  "status": 400,
  "detail": "Request validation failed.",
  "instance": "/api/v1/profile",
  "code": "VALIDATION_FAILED",
  "traceId": "0f8fad5b-d9cb-469f-a165-70867728950e",
  "violations": [
    { "field": "email", "code": "Email", "message": "Invalid value." }
  ]
}
```

- `code` is stable and machine-readable. Values live in `common.error.ErrorCodes`.
- `detail` is a fixed client-safe sentence. Exception messages, rejected values, stack traces, and secrets are never echoed.
- `violations` is present only for validation failures. `field` is a property or parameter name; `code` is a constraint name; `message` is fixed.
- Unhandled exceptions return status 500, code `UNEXPECTED_ERROR`, and detail `The request could not be completed.` The server log records the exception type only.

Handled cases: request body validation, method-parameter validation, constraint violations, malformed JSON, type mismatch, unsupported method, and missing resources. Modules signal expected failures by throwing `common.error.ApiException` with a status, code, title, and fixed client-safe detail.

## Request validation conventions

- Validate every inbound request on the server. Never trust the frontend or a client.
- Use Jakarta Bean Validation annotations on request DTOs: `@NotBlank` for required text, `@Email` for addresses, `@Size` for bounded text, `@NotNull` for required values.
- Annotate controller parameters with `@Valid` (or `@Validated` for path/query parameters) and keep DTOs in the owning module's `api` package.
- Keep messages fixed and generic. Do not put rejected values in annotation messages; the shared handler does not echo them anyway.
- Apply product rules (ownership, eligibility, stage transitions) in the module's `domain`, not only in annotations.
- Private data endpoints must enforce ownership in the service and repository query.

## OpenAPI

The shared `OpenApiConfig` defines module tags and a reusable `ApiError` schema. Controllers use `@Tag`, `@Operation`, and `@ApiResponse` to describe routes. Product routes stay under `/api/v1`.
