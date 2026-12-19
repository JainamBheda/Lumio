# Architecture overview

Lumio is a modular monolith.

- The backend is one Spring Boot process. Modules are Java packages, not separate services.
- The frontend is one Next.js application.
- PostgreSQL is the source of truth. Flyway owns schema changes.
- HTTP APIs live under `/api/v1` and are described with OpenAPI.
- Logs are structured JSON with per-request trace ids and PII redaction.
- ArchUnit tests enforce module boundaries in CI.

Email/password identity and optional Google and LinkedIn OpenID Connect sign-in are implemented in the `auth` module. Candidate profiles, private resumes, source-backed job discovery, deterministic matching with precomputed Apply Jobs matches, credits, application tracking, in-app reminders (in `applications/reminders`), published-only contact search with recipient opt-out, administration, outreach drafting, and sending the emails a candidate approves from their own Gmail (send-only) are also implemented. Modules are listed in [modules.md](modules.md):

`auth`, `profile`, `credits`, `resume`, `company`, `jobs`, `matching`, `contacts`, `outreach`, `gmail`, `applications`, `reminders`, `ai`, `admin`, `common`.

Google OIDC is identity-only and handled by Spring Security in the `auth` module: an authorization-code flow with `openid`, `email`, and `profile` scopes. See [docs/google-oidc.md](../google-oidc.md) for console setup and account rules. LinkedIn OIDC uses the same module with `openid` and `email` only; see [docs/linkedin-oidc.md](../linkedin-oidc.md).

## Runtime

```text
browser -> frontend (Next.js :3000)
browser -> backend  (Spring Boot :8080) -> PostgreSQL (:5432)
                                      -> SMTP (Mailpit :1025 locally)
```

The frontend calls the auth API with browser credentials and CSRF headers. Auth links carry one-time tokens by email only; raw tokens are never logged or returned in API responses.
