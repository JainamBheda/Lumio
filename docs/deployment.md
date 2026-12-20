# Deployment and production readiness

To let a few people try Pentalamp on free or cheap hosting first, see [test-hosting.md](test-hosting.md).

## Build artifacts

The backend image is built from `backend/Dockerfile`; the frontend image is built
from `frontend/Dockerfile`. The frontend uses Next.js standalone output. Pass the
public API origin as the `NEXT_PUBLIC_API_BASE_URL` build argument. Use HTTPS
origins and configure the backend CORS allowlist to match the deployed frontend.

Run `./mvnw verify` in the backend and `npm ci && npm test && npm run lint &&
npm run build` in the frontend before publishing images. GitHub Actions runs
these checks for each push and pull request. The backend verification includes
PostgreSQL Testcontainers migrations and integration checks.

## Runtime configuration

Provide database credentials, OAuth credentials, mail transport, private resume
storage credentials, and the frontend origin through the deployment platform's
secret manager. Do not put secrets in image build arguments or repository
files. Apply Flyway migrations as part of the backend startup process; Hibernate
remains in validate mode. Configure database backups and test a restore before
opening beta access.

Keep `LUMIO_AI_ENABLED=false` until Gemini data terms and privacy review are
complete. When reviewed, set both review flags, a monthly quota, and the actual
provider model token rates. The provider key remains server-side. AI requests
still require explicit candidate consent each time. The global flag is a
kill-switch. Without configured rates, estimated AI cost is recorded as zero;
token counts are still recorded.

Set `LUMIO_ADMIN_EMAILS` to a short, controlled list of administrator email
addresses. Admin APIs are denied when the setting is empty. Review source terms
before enabling a public board and retain its provenance and freshness metadata.

## Launch gates still requiring product or operations decisions

- Review the privacy notice, terms, data retention schedule, source rights, and
  AI provider terms with the responsible owner.
- Choose a hosting and managed PostgreSQL provider, configure TLS, backups,
  alerting, and restore procedures.
- Configure mail and OAuth credentials, validate callback URLs, and complete a
  registration-to-application smoke test in the deployed environment.
- Review dependency advisories and the admin email allowlist before each beta
  release.

The repository provides container builds and CI. It does not deploy or create
cloud resources automatically.
