# Architecture overview

Lumio is a modular monolith.

- The backend is one Spring Boot process. Modules are Java packages, not separate services.
- The frontend is one Next.js application.
- PostgreSQL is the source of truth. Flyway owns schema changes.
- HTTP APIs live under `/api/v1` and are described with OpenAPI.
- Logs are structured JSON with per-request trace ids and PII redaction.
- ArchUnit tests enforce module boundaries in CI.

Product behavior is not implemented. Package placeholders reserve the module boundaries:

`auth`, `profile`, `resume`, `company`, `jobs`, `matching`, `contacts`, `outreach`, `applications`, `reminders`, `ai`, `admin`, `common`.

## Runtime

```text
browser -> frontend (Next.js :3000)
browser -> backend  (Spring Boot :8080) -> PostgreSQL (:5432)
```

The frontend does not call the API yet.
