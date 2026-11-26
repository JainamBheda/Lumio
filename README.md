# Lumio

Privacy-conscious job discovery and application workspace for Indian students and fresh graduates.

This repository now includes a working email/password identity foundation. Other product modules remain package placeholders only.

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
- Process health: `GET /actuator/health`
- Identity: register, login, logout, session details, verification, and password reset under `/api/v1/auth`

Browser sessions use an HttpOnly `JSESSIONID` cookie (`SameSite=Lax`; `Secure` in prod). State-changing requests require an `X-CSRF-TOKEN` header; fetch the token from `GET /api/v1/auth/csrf`. Auth endpoints are rate limited by client address. See [docs/architecture/api.md](docs/architecture/api.md) for the full contract.

`./mvnw verify` also runs the PostgreSQL integration test and the ArchUnit module-boundary tests. The integration test starts a `postgres:18` container with Testcontainers. Backend logs are one JSON object per line with request trace ids and PII redaction; see [docs/architecture/logging.md](docs/architecture/logging.md).

## Frontend

```bash
cd frontend
npm ci
npm test
npm run dev
```

The app serves a responsive marketing page at `http://localhost:3000`, a
development-only workspace shell at `/dashboard`, `/jobs`, `/resume`,
`/applications`, `/outreach`, and `/settings`, and real identity forms at
`/register`, `/login`, `/forgot-password`, `/reset-password`, and
`/verify-email`. No product data is loaded. See
[docs/architecture/frontend.md](docs/architecture/frontend.md) for the route map,
design tokens, auth client behavior, and placeholder policy.

## Versions

Recorded in [docs/dependencies.md](docs/dependencies.md).
