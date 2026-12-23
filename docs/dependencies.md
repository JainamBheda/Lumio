# Dependencies

Recorded 25 November 2026. Versions below are what this foundation builds with.

## Backend

| Dependency | Version | Why |
| --- | --- | --- |
| Java | 21 | Required runtime. Spring Boot 4 supports 17 through 27. |
| Maven Wrapper | 3.10.1 (wrapper script 3.3.4) | Reproducible builds without a system Maven install. |
| Spring Boot | 4.2.0 | Current stable release (19 November 2026). Spring Boot 3.5 open-source support ended 30 June 2026, and 4.0 support ends 31 December 2026. |
| springdoc-openapi | 3.2.1 | Built for Spring Boot 4.2. Serves OpenAPI and Swagger UI. |
| JSON starter | 4.2.0 (managed) | `spring-boot-starter-json`; Boot 4.2 uses Jackson 3 (`tools.jackson`) for the structured log encoder. |
| ArchUnit | 1.5.1 | Test-only. Enforces module boundaries and dependency direction. |
| PostgreSQL JDBC | 42.7.14 (managed) | Driver only. |
| Flyway | 12.11.0 (managed) | `spring-boot-starter-flyway` plus `flyway-database-postgresql`. |
| JUnit Jupiter | 6.1.3 (managed) | Test engine used by Surefire and Failsafe. |
| Testcontainers | 2.0.5 (managed) | Integration test only. Testcontainers 2.x module names are `testcontainers-junit-jupiter` and `testcontainers-postgresql`. Image `postgres:18`. |
| Apache PDFBox | 3.0.8 | Parses uploaded PDFs and rejects malformed, encrypted, or empty documents. |
| AWS SDK for Java 2.x | 2.59.10 BOM | S3 client and URL connection HTTP client for private object storage; credentials use the SDK default provider chain. |

Spring Boot 4.2 splits the web starter. This project uses `spring-boot-starter-webmvc`, which is what Spring Initializr emits for a servlet API.

## Frontend

| Dependency | Version | Why |
| --- | --- | --- |
| Node.js | 26 LTS (26.13.1) | Active LTS. Next.js 16 requires Node 20.9 or newer. |
| Next.js | 16.4.6 | Current stable release (9 November 2026), from `create-next-app@16.4.6`. |
| React | 19.3.0 | Installed by `create-next-app` for Next.js 16.4.6. |
| pdfjs-dist | 6.5.438 | Added 23 December 2026 (Apache-2.0). Draws the resume preview in the browser; loaded only on `/resume` once there is a PDF. The `legacy` build is used for older phones and browsers. |
| Tailwind CSS | 4.3.3 | Pinned by `create-next-app` 16.4.6. |
| TypeScript | 5.9.3 | Official template version, pinned in `frontend/package-lock.json`. |
| ESLint | 9.39.5 | Official template with `eslint-config-next` 16.4.6. npm warns that ESLint 9 is outside its current support window; it stays because that is the version the Next.js template installs. |

Exact frontend versions are pinned in `frontend/package-lock.json`.

## Infrastructure

| Dependency | Version | Why |
| --- | --- | --- |
| PostgreSQL image | `postgres:18` | Current stable major. The official image stores data under `/var/lib/postgresql`, and Compose mounts the volume there. |
| GitHub Actions | `actions/checkout@v4`, `actions/setup-java@v4`, `actions/setup-node@v4` | Current major versions for CI. |
| Scrapy (crawler worker) | 2.20.0 | Added 17 December 2026 for the careers-site crawl in `crawler/lumio_crawler/site_crawl.py`. Pinned exactly: `StrictRobotsTxt` overrides two private methods of Scrapy's robots.txt middleware, so re-check them before upgrading. |
