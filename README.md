# Lumio

Privacy-conscious job discovery and application workspace for Indian students and fresh graduates.

This repository is the monorepo foundation. Product modules are package placeholders only.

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

PostgreSQL 18 listens on port 5432. Database, user, and password default to `lumio`. Override them with a root `.env` file. Copy `.env.example` and change the password before sharing a machine.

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

`./mvnw verify` also runs the PostgreSQL integration test and the ArchUnit module-boundary tests. The integration test starts a `postgres:18` container with Testcontainers. Backend logs are one JSON object per line with request trace ids and PII redaction; see [docs/architecture/logging.md](docs/architecture/logging.md).

## Frontend

```bash
cd frontend
npm ci
npm test
npm run dev
```

The app serves a responsive marketing page at `http://localhost:3000` and a
development-only workspace shell at `/dashboard`, `/jobs`, `/resume`,
`/applications`, `/outreach`, and `/settings`. No product data is loaded. See
[docs/architecture/frontend.md](docs/architecture/frontend.md) for the route map,
design tokens, and placeholder policy.

## Versions

Recorded in [docs/dependencies.md](docs/dependencies.md).
