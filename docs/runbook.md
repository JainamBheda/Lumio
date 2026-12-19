# Runbook

Single-host deployment for a prototype or small beta. It has not been deployed to a real host.

## Deploy

1. Point two names under one domain (for example `app.` and `api.`) at the server. Ports 80 and 443 must be open.
2. Copy `.env.production.example` to `.env.production` and fill it in. SMTP and Google values are required; the API will not start with them empty.
3. In Google Cloud Console add `https://API_HOST/login/oauth2/code/google` as an authorized redirect URI.
4. Start it:

```bash
docker compose --env-file .env.production -f deploy/docker-compose.prod.yml up -d --build
```

Flyway applies migrations when the API starts. Hibernate only validates.

Secrets here live in a file on the host. For anything beyond a prototype, use the host's secret manager.

## Release

1. Check CI is green, including the end-to-end job.
2. Take a backup.
3. Tag the commit, then run the deploy command from that tag.
4. Check `https://API_HOST/api/v1/health`, sign in, search jobs, open one.
5. Run `scripts/load-smoke.mjs` against staging with a test account.

## Rollback

Migrations only move forward. If a release added no migration, redeploy the previous tag. If it did, restore the pre-release backup into a new database, point `POSTGRES_DB` at it, and redeploy the previous tag. Anything written after the backup is lost.

## Backup and restore

```bash
scripts/backup.sh lumio-prod-postgres-1 /srv/backups
scripts/restore.sh lumio-prod-postgres-1 /srv/backups/<file>.dump lumio_restored
```

Resume files are in the `resume_files` volume (or the S3 bucket) and are not in the database dump. Back them up too, for example:

```bash
docker run --rm -v lumio-prod_resume_files:/data -v /srv/backups:/out alpine tar czf /out/resumes.tgz -C /data .
```

Schedule backups daily, copy them off the host, encrypt them, and repeat the restore drill every month. Backups contain personal data: delete them on a fixed schedule so that account deletion eventually reaches them.

**Last drill:** 2026-12-04, local throwaway database: dump restored into a new database with matching row counts for users, jobs, applications, drafts and migrations. Resume file restore has not been drilled.

## Monitoring

- Probe `/api/v1/health` from outside.
- Logs are JSON on stdout, one object per line, with `traceId`. Alert on `"level":"ERROR"`.
- Admin page: source health, reports, product event counts, AI usage.
- No error tracking service is connected.

## S3 resume storage

Block all public access, enable default encryption, give the API's credentials only `s3:PutObject`, `s3:GetObject` and `s3:DeleteObject` on `arn:aws:s3:::BUCKET/resume/*`, and add no CORS rule: browsers never contact the bucket.

## AI

AI drafting needs `LUMIO_AI_ENABLED=true`, a provider (`groq` or `gemini`), its key, and that provider's two review flags. Setting a review flag records that you read the provider's current data terms and privacy terms and accept that candidate facts will be sent there. Set `LUMIO_AI_*_COST_PER_MILLION` for the budget cap to work; at zero only the call limits apply.

## End-to-end tests

Start PostgreSQL and Mailpit, the API, and the frontend, then:

```bash
cd frontend
npx playwright install chromium
npx playwright test e2e/extension.spec.ts   # the browser extension alone; needs no stack
npm run e2e          # E2E_BASE_URL and E2E_MAILPIT_URL override the defaults
```

Sign-up is limited to 3 requests an hour per address. Start the test API with `LUMIO_AUTH_REQUEST_RATE_LIMIT=50` to run the journey repeatedly.

## Release checklist

- [ ] Privacy notice and terms written and reviewed (none exist yet)
- [ ] Legal review of India's DPDP obligations
- [ ] Each job source reviewed and approved (`docs/job-sources.md`)
- [ ] Data retention periods approved, including backups
- [ ] Backup restore drilled on the real host, including resume files
- [ ] External uptime and error alerting connected
- [ ] Google sign-in checked against the real OAuth client
- [ ] Malware scanning decision for uploads
- [ ] Dependency audit reviewed
- [ ] Incident contacts below filled in

## Incident contacts

| Role | Name | Contact |
| --- | --- | --- |
| Owner and first responder | _to be filled in_ | |
| Backup responder | _to be filled in_ | |
| Hosting provider support | _to be filled in_ | |

If personal data may have been exposed: stop the affected route or service, preserve logs, rotate secrets, record the timeline, and get legal advice on notification duties.
